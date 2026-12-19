package com.hisaabkitaab.lock

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private class FakeBackend : LockBackend {
    val state = MutableStateFlow(LockSettings())
    val shown = MutableStateFlow(false)
    var privateAccounts = 0

    override val settings: Flow<LockSettings> get() = state
    override suspend fun current() = state.value
    override suspend fun setPinHash(hash: String, firstTime: Boolean) {
        state.value = state.value.copy(pinHash = hash, lockOnOpen = if (firstTime) true else state.value.lockOnOpen)
    }
    override suspend fun removePinIfNoPrivate(): Boolean {
        if (privateAccounts > 0) return false
        state.value = state.value.copy(pinHash = null)
        return true
    }
    override suspend fun setLockOnOpen(value: Boolean) { state.value = state.value.copy(lockOnOpen = value) }
    override suspend fun setDelay(value: LockDelay) { state.value = state.value.copy(delay = value) }
    override val privateShown: Flow<Boolean> get() = shown.map { it }
    override suspend fun showPrivate() { shown.value = true }
    override suspend fun hidePrivate() { shown.value = false }
    override suspend fun privateAccountCount() = privateAccounts
}

@OptIn(ExperimentalCoroutinesApi::class)
class LockControllerTest {
    private val backend = FakeBackend()
    private val prefs = MemoryDeviceLockPrefs()
    private var up = 1_000_000L
    private var wall = Instant.parse("2026-12-19T10:00:00Z")

    private fun TestScope.controller() = LockController(
        backend = backend,
        prefs = prefs,
        scope = backgroundScope,
        clock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId?) = this
            override fun instant() = wall
        },
        uptime = { up },
        hashing = Dispatchers.Unconfined,
    )

    private fun test(block: suspend TestScope.(LockController) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val c = controller()
        block(c)
    }

    @Test fun withoutAPinNothingLocks() = test { c ->
        assertNull(c.appLocked.value) // unknown until started: nothing shows before the lock decides
        c.start()
        assertEquals(false, c.appLocked.value)
        c.onBackground(); up += 3_600_000; c.onForeground()
        assertEquals(false, c.appLocked.value)
    }

    @Test fun aFirstPinTurnsTheLockOnAndTheAppOpensLocked() = test { c ->
        c.start()
        c.setPin("4821")
        assertTrue(backend.state.value.locksApp)
        val again = controller()
        again.start()
        assertEquals(true, again.appLocked.value)
        assertEquals(PinCheck.Wrong(0), again.unlockApp("1111"))
        assertEquals(true, again.appLocked.value)
        assertEquals(PinCheck.Right, again.unlockApp("4821"))
        assertEquals(false, again.appLocked.value)
    }

    @Test fun anInvalidPinIsRefused() = test { c ->
        c.start()
        val e = runCatching { c.setPin("12") }.exceptionOrNull()
        assertTrue(e is LockException)
        assertFalse(backend.state.value.hasPin)
    }

    @Test fun locksAgainOnlyAfterTheDelay() = test { c ->
        c.start(); c.setPin("4821"); c.unlockApp("4821")
        c.onBackground(); up += 59_000; c.onForeground()
        assertEquals(false, c.appLocked.value)
        c.onBackground(); up += 60_000; c.onForeground()
        assertEquals(true, c.appLocked.value)
    }

    @Test fun rightAwayLocksAsTheAppLeaves() = test { c ->
        c.start(); c.setPin("4821"); c.setDelay(LockDelay.IMMEDIATELY); c.unlockApp("4821")
        c.onBackground()
        assertEquals(true, c.appLocked.value)
    }

    @Test fun aPickerTheAppOpenedDoesNotLockIt() = test { c ->
        c.start(); c.setPin("4821"); c.setDelay(LockDelay.IMMEDIATELY); c.unlockApp("4821")
        c.expectReturn(); c.onBackground(); up += 120_000; c.onForeground()
        assertEquals(false, c.appLocked.value)
        // The grace is for that one trip only.
        c.onBackground()
        assertEquals(true, c.appLocked.value)
    }

    @Test fun privateAccountsNeedTheirOwnShowStepAndHideWhenTheAppLocks() = test { c ->
        c.start(); c.setPin("4821")
        c.unlockApp("4821")
        assertFalse(backend.shown.value) // unlocking the app does not show them (Anubhab, 19 Dec 2026)
        assertEquals(PinCheck.Wrong(0), c.showPrivate("0000"))
        assertFalse(backend.shown.value)
        assertEquals(PinCheck.Right, c.showPrivate("4821"))
        assertTrue(backend.shown.value)
        c.onBackground(); up += 60_000; c.onForeground()
        assertFalse(backend.shown.value)
    }

    @Test fun privateAccountsHideAfterTheDelayEvenWithTheAppLockOff() = test { c ->
        c.start(); c.setPin("4821"); c.setLockOnOpen(false)
        c.showPrivate("4821")
        c.onBackground(); up += 60_000; c.onForeground()
        assertEquals(false, c.appLocked.value)
        assertFalse(backend.shown.value)
    }

    @Test fun wrongTriesMakeYouWaitAndARightPinClearsIt() = test { c ->
        c.start(); c.setPin("4821")
        repeat(4) { assertEquals(PinCheck.Wrong(0), c.checkPin("0000")) }
        assertEquals(PinCheck.Wrong(30), c.checkPin("0000"))
        assertEquals(PinCheck.Wait(30), c.checkPin("4821")) // not even checked while waiting
        wall = wall.plusSeconds(30)
        assertEquals(PinCheck.Wrong(60), c.checkPin("0000"))
        wall = wall.plusSeconds(60)
        assertEquals(PinCheck.Right, c.checkPin("4821"))
        assertEquals(0, prefs.failures)
        assertEquals(PinCheck.Wrong(0), c.checkPin("0000"))
    }

    @Test fun fingerprintUnlocksOnlyWhenTurnedOn() = test { c ->
        c.start(); c.setPin("4821")
        val again = controller(); again.start()
        again.unlockAppByFingerprint()
        assertEquals(true, again.appLocked.value)
        again.setFingerprint(true)
        again.unlockAppByFingerprint()
        assertEquals(false, again.appLocked.value)
        again.showPrivateByFingerprint()
        assertTrue(backend.shown.value)
    }

    @Test fun thePinCannotGoWhileAnAccountIsPrivate() = test { c ->
        c.start(); c.setPin("4821"); c.setFingerprint(true)
        backend.privateAccounts = 2
        val e = runCatching { c.removePin() }.exceptionOrNull()
        assertTrue(e is LockException)
        assertTrue(e!!.message!!.startsWith("Make your 2 private accounts normal first"))
        assertTrue(backend.state.value.hasPin)
        backend.privateAccounts = 0
        c.removePin()
        assertFalse(backend.state.value.hasPin)
        assertFalse(c.fingerprint.value)
        assertEquals(false, c.appLocked.value)
    }

    @Test fun replacedDataForgetsFingerprintAndWrongTries() = test { c ->
        c.start(); c.setPin("4821"); c.setFingerprint(true)
        repeat(5) { c.checkPin("0000") }
        c.onDataReplaced()
        assertFalse(c.fingerprint.value)
        assertEquals(0, prefs.failures)
        assertEquals(0L, c.waitSeconds())
        assertEquals(false, c.appLocked.value)
    }
}
