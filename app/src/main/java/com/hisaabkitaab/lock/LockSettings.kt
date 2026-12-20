package com.hisaabkitaab.lock

import com.hisaabkitaab.data.db.Coded
import com.hisaabkitaab.data.db.codeOf

/**
 * How long the app may be away before it locks again and private accounts hide. Stored by [code].
 *
 * [label] names the choice in a picker; [summary] is the whole sentence shown once it is chosen.
 * Each is written out in full here: never build one from the other by adding words around a label,
 * because the labels are not all the same shape ("Right away" + " away" read "Right away away").
 */
enum class LockDelay(override val code: String, val seconds: Long, val label: String, val summary: String) : Coded {
    IMMEDIATELY("immediately", 0, "Right away", "As soon as you leave the app."),
    SECONDS_30("30s", 30, "After 30 seconds", "After 30 seconds away."),
    MINUTE_1("1m", 60, "After 1 minute", "After 1 minute away."),
    MINUTES_5("5m", 5 * 60, "After 5 minutes", "After 5 minutes away."),
    MINUTES_15("15m", 15 * 60, "After 15 minutes", "After 15 minutes away."),
    ;

    val millis: Long get() = seconds * 1000
}

/**
 * The app lock's settings. Stored in the `setting` table, so they travel in every backup and a
 * restore brings the PIN back (decision 0012). Fingerprint is not here: Android cannot copy
 * fingerprint keys to another phone, so it is kept on the phone only ([DeviceLockPrefs]).
 */
data class LockSettings(
    /** The PIN's salted hash ([PinHash]); null when no PIN is set. */
    val pinHash: String? = null,
    /** Ask for the PIN when the app opens or comes back after [delay]. */
    val lockOnOpen: Boolean = true,
    val delay: LockDelay = LockDelay.MINUTE_1,
) {
    val hasPin: Boolean get() = pinHash != null

    /** Whether opening the app asks for the PIN. */
    val locksApp: Boolean get() = hasPin && lockOnOpen
}

/** [LockSettings] to and from `setting` rows. Fixed lower-case words, like [com.hisaabkitaab.settings.SettingsCodec]. */
object LockCodec {
    object Keys {
        const val PIN = "lock_pin"
        const val ON_OPEN = "lock_on_open"
        const val DELAY = "lock_delay"
    }

    fun decode(rows: Map<String, String>): LockSettings {
        val d = LockSettings()
        return LockSettings(
            pinHash = rows[Keys.PIN]?.takeIf { it.isNotBlank() },
            lockOnOpen = when (rows[Keys.ON_OPEN]?.trim()) {
                "on" -> true
                "off" -> false
                else -> d.lockOnOpen
            },
            delay = rows[Keys.DELAY]?.let { codeOf<LockDelay>(it.trim()) } ?: d.delay,
        )
    }

    fun onOpen(value: Boolean): Pair<String, String> = Keys.ON_OPEN to if (value) "on" else "off"
    fun delay(value: LockDelay): Pair<String, String> = Keys.DELAY to value.code
}

/**
 * When the app should lock again. Times are from the phone's uptime clock, which the user cannot
 * move, so changing the time in settings cannot keep the app open.
 */
object LockTiming {
    /**
     * Coming back from a file picker or the camera that the app itself opened (to attach a
     * receipt or choose a backup file) does not lock within this long, even with "Right away".
     */
    const val TRIP_GRACE_MILLIS = 10 * 60 * 1000L

    fun isDue(awayMillis: Long, delay: LockDelay, ownTrip: Boolean): Boolean =
        awayMillis >= if (ownTrip) maxOf(delay.millis, TRIP_GRACE_MILLIS) else delay.millis
}
