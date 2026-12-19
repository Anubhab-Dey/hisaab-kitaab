package com.hisaabkitaab.lock

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import kotlin.coroutines.CoroutineContext

/** The answer to a typed PIN. */
sealed interface PinCheck {
    data object Right : PinCheck
    /** Wrong; [waitSeconds] above zero means no more tries until then. */
    data class Wrong(val waitSeconds: Long) : PinCheck
    /** Too many wrong tries; try again in [seconds]. The PIN was not checked. */
    data class Wait(val seconds: Long) : PinCheck
    data object NoPin : PinCheck
}

/** A lock change that cannot be made, with a message for the screen. */
class LockException(message: String) : Exception(message)

/**
 * The app lock (decision 0012). Two separate things, both behind the same PIN or fingerprint:
 *
 * - The app lock: with a PIN and "lock when the app opens" on, the app asks for the PIN when it
 *   starts and when it comes back after the chosen delay. [appLocked] says whether it is locked
 *   (null until the settings are read at start, so nothing shows before the lock decides).
 * - Private accounts: hidden everywhere until [showPrivate] (PIN or fingerprint again, even right
 *   after unlocking the app; Anubhab chose this on 19 Dec 2026). They hide again with [hidePrivate],
 *   whenever the app locks, after the delay away, and each time the database opens.
 *
 * The app tells it when it goes to the background and comes back ([onBackground], [onForeground])
 * and when it opens a picker or the camera itself ([expectReturn]). Times away are measured with
 * [uptime], which the user cannot change. Wrong PINs are slowed down by [Throttle], counted in
 * [DeviceLockPrefs] with the wall [clock] so a restart does not reset them.
 */
class LockController(
    private val backend: LockBackend,
    private val prefs: DeviceLockPrefs,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.systemUTC(),
    private val uptime: () -> Long,
    private val hashing: CoroutineContext = Dispatchers.Default,
) {
    private val _appLocked = MutableStateFlow<Boolean?>(null)
    val appLocked: StateFlow<Boolean?> = _appLocked.asStateFlow()

    private val _fingerprint = MutableStateFlow(prefs.fingerprint)
    /** Whether fingerprint unlock is on, on this phone. */
    val fingerprint: StateFlow<Boolean> = _fingerprint.asStateFlow()

    val settings: Flow<LockSettings> get() = backend.settings
    val privateShown: Flow<Boolean> get() = backend.privateShown

    /** The latest settings, kept for the background and foreground calls, which cannot wait. */
    @Volatile private var known = LockSettings()
    private var awaySince: Long? = null
    private var tripSince: Long? = null

    /** Reads the settings and locks if the app should open locked. Call once at start. */
    suspend fun start() {
        known = backend.current()
        _appLocked.value = known.locksApp
        scope.launch { backend.settings.collect { known = it } }
    }

    // --- Coming and going ---------------------------------------------------------------------

    /** The app itself is about to open a picker or the camera, and will come back. */
    fun expectReturn() {
        tripSince = uptime()
    }

    fun onBackground() {
        val now = uptime()
        awaySince = now
        val ownTrip = tripSince != null
        // "Right away" locks as the app leaves, so the screen behind never shows on return.
        if (!ownTrip && known.delay == LockDelay.IMMEDIATELY) lockNow()
    }

    fun onForeground() {
        val since = awaySince ?: return
        awaySince = null
        val ownTrip = tripSince != null
        tripSince = null
        if (LockTiming.isDue(uptime() - since, known.delay, ownTrip)) lockNow()
    }

    /** Locks the app (if its lock is on) and hides private accounts. */
    fun lockNow() {
        if (known.locksApp) _appLocked.value = true
        scope.launch { backend.hidePrivate() }
    }

    // --- Unlocking ----------------------------------------------------------------------------

    /** Checks [pin], counting wrong tries. Does not unlock anything by itself. */
    suspend fun checkPin(pin: String): PinCheck {
        val now = clock.millis()
        val wait = Throttle.remaining(prefs.waitUntilMillis, now)
        if (wait > 0) return PinCheck.Wait(wait)
        val hash = backend.current().pinHash ?: return PinCheck.NoPin
        val right = withContext(hashing) { PinHash.matches(pin, hash) }
        return if (right) {
            prefs.failures = 0
            prefs.waitUntilMillis = 0
            PinCheck.Right
        } else {
            val failures = prefs.failures + 1
            prefs.failures = failures
            val seconds = Throttle.waitAfter(failures)
            if (seconds > 0) prefs.waitUntilMillis = now + seconds * 1000
            PinCheck.Wrong(seconds)
        }
    }

    /** Seconds still to wait before another PIN can be tried. */
    fun waitSeconds(): Long = Throttle.remaining(prefs.waitUntilMillis, clock.millis())

    suspend fun unlockApp(pin: String): PinCheck = checkPin(pin).also { if (it == PinCheck.Right) _appLocked.value = false }

    /** The phone confirmed the fingerprint. */
    fun unlockAppByFingerprint() {
        if (prefs.fingerprint) _appLocked.value = false
    }

    suspend fun showPrivate(pin: String): PinCheck = checkPin(pin).also { if (it == PinCheck.Right) backend.showPrivate() }

    suspend fun showPrivateByFingerprint() {
        if (prefs.fingerprint) backend.showPrivate()
    }

    suspend fun hidePrivate() = backend.hidePrivate()

    // --- Settings -----------------------------------------------------------------------------

    /** Sets a new PIN (first one, or a change after [checkPin]). Throws [LockException] if it is not a valid PIN. */
    suspend fun setPin(pin: String) {
        PinRules.problem(pin)?.let { throw LockException(it) }
        val firstTime = !backend.current().hasPin
        val hash = withContext(hashing) { PinHash.create(pin) }
        backend.setPinHash(hash, firstTime)
        prefs.failures = 0
        prefs.waitUntilMillis = 0
        known = backend.current()
    }

    /** Removes the PIN, and with it the lock and fingerprint. Refused while any account is private. */
    suspend fun removePin() {
        if (!backend.removePinIfNoPrivate()) {
            val n = backend.privateAccountCount()
            throw LockException(
                "Make your $n private ${if (n == 1) "account" else "accounts"} normal first, or nothing could show ${if (n == 1) "it" else "them"} again",
            )
        }
        setFingerprint(false)
        _appLocked.value = false
        known = backend.current()
    }

    suspend fun setLockOnOpen(value: Boolean) {
        backend.setLockOnOpen(value)
        known = backend.current()
    }

    suspend fun setDelay(value: LockDelay) {
        backend.setDelay(value)
        known = backend.current()
    }

    /** Turn on only after the phone confirmed a fingerprint, so it is known to work. */
    fun setFingerprint(on: Boolean) {
        prefs.fingerprint = on
        _fingerprint.value = on
    }

    /**
     * A restore, an undo of one, or delete everything replaced all data. Its PIN (if any) comes
     * from the new data; fingerprint and wrong-try counts belonged to the old, so they go. The
     * person doing it is already inside the app, so it stays unlocked.
     */
    suspend fun onDataReplaced() {
        prefs.clear()
        _fingerprint.value = false
        known = backend.current()
        _appLocked.value = false
    }
}
