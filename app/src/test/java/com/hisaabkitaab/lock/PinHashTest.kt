package com.hisaabkitaab.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHashTest {
    @Test fun theRightPinMatchesAndAWrongOneDoesNot() {
        val stored = PinHash.create("4821", rounds = 1_000)
        assertTrue(PinHash.matches("4821", stored))
        assertFalse(PinHash.matches("4822", stored))
        assertFalse(PinHash.matches("48210", stored))
        assertFalse(PinHash.matches("", stored))
    }

    @Test fun thePinItselfIsNeverStored() {
        val stored = PinHash.create("4821", rounds = 1_000)
        assertFalse(stored.contains("4821"))
        assertTrue(stored.startsWith("pbkdf2-sha256:1000:"))
    }

    @Test fun eachHashHasItsOwnSalt() {
        assertNotEquals(PinHash.create("4821", rounds = 1_000), PinHash.create("4821", rounds = 1_000))
    }

    @Test fun theDefaultRoundsAreSlow() {
        assertTrue(PinHash.create("4821").split(':')[1].toInt() >= 200_000)
    }

    @Test fun unreadableStoredTextNeverMatches() {
        listOf("", "nonsense", "pbkdf2-sha256:1000:!!:!!", "md5:1:AA:AA", "pbkdf2-sha256:0:AAAA:AAAA").forEach {
            assertFalse(it, PinHash.matches("4821", it))
        }
    }

    @Test fun pinRules() {
        assertNull(PinRules.problem("1234"))
        assertNull(PinRules.problem("12345678"))
        assertEquals("Use at least 4 digits", PinRules.problem("123"))
        assertEquals("Use at most 8 digits", PinRules.problem("123456789"))
        assertEquals("A PIN is digits only", PinRules.problem("12a4"))
    }
}

class ThrottleTest {
    @Test fun fourFreeTriesThenWaitsThatDoubleUpToFifteenMinutes() {
        assertEquals(listOf(0L, 0L, 0L, 0L, 30L, 60L, 120L, 240L, 480L, 900L, 900L), (1..11).map(Throttle::waitAfter))
        assertEquals(900L, Throttle.waitAfter(1_000))
    }

    @Test fun remainingRoundsUpAndEnds() {
        assertEquals(30L, Throttle.remaining(untilMillis = 30_000, nowMillis = 0))
        assertEquals(1L, Throttle.remaining(untilMillis = 30_000, nowMillis = 29_500))
        assertEquals(0L, Throttle.remaining(untilMillis = 30_000, nowMillis = 30_000))
        assertEquals(0L, Throttle.remaining(untilMillis = 0, nowMillis = 5))
    }

    /** A wait far in the future means the clock went back; it never locks you out for longer than the longest wait. */
    @Test fun aClockMovedBackCannotStretchTheWait() {
        assertEquals(900L, Throttle.remaining(untilMillis = 10_000_000_000, nowMillis = 0))
    }
}

class LockCodecTest {
    @Test fun defaultsWhenNothingIsStored() {
        assertEquals(LockSettings(pinHash = null, lockOnOpen = true, delay = LockDelay.MINUTE_1), LockCodec.decode(emptyMap()))
        assertFalse(LockCodec.decode(emptyMap()).locksApp)
    }

    @Test fun readsWhatItWrites() {
        val rows = mapOf(LockCodec.Keys.PIN to "pbkdf2-sha256:1:AA:AA", LockCodec.onOpen(false), LockCodec.delay(LockDelay.MINUTES_5))
        val s = LockCodec.decode(rows)
        assertEquals(LockSettings("pbkdf2-sha256:1:AA:AA", lockOnOpen = false, delay = LockDelay.MINUTES_5), s)
        assertTrue(s.hasPin)
        assertFalse(s.locksApp)
    }

    @Test fun storedWordsAreFixed() {
        assertEquals(LockCodec.Keys.ON_OPEN to "on", LockCodec.onOpen(true))
        assertEquals(listOf("immediately", "30s", "1m", "5m", "15m"), LockDelay.entries.map { it.code })
    }

    /** Each delay's sentence is written out whole; "Right away" once read "Right away away". */
    @Test fun eachDelayReadsAsOneSentence() {
        assertEquals(
            listOf(
                "As soon as you leave the app.",
                "After 30 seconds away.",
                "After 1 minute away.",
                "After 5 minutes away.",
                "After 15 minutes away.",
            ),
            LockDelay.entries.map { it.summary },
        )
        LockDelay.entries.forEach { d ->
            val words = d.summary.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
            assertTrue("${d.summary} repeats a word", words.zipWithNext().none { (a, b) -> a == b })
        }
    }

    @Test fun anEmptyPinIsNoPinAndUnknownValuesReadAsDefaults() {
        val s = LockCodec.decode(mapOf(LockCodec.Keys.PIN to "", LockCodec.Keys.ON_OPEN to "maybe", LockCodec.Keys.DELAY to "2h"))
        assertEquals(LockSettings(), s)
    }
}

class LockTimingTest {
    @Test fun locksOnceTheDelayHasPassed() {
        assertFalse(LockTiming.isDue(59_999, LockDelay.MINUTE_1, ownTrip = false))
        assertTrue(LockTiming.isDue(60_000, LockDelay.MINUTE_1, ownTrip = false))
        assertTrue(LockTiming.isDue(0, LockDelay.IMMEDIATELY, ownTrip = false))
    }

    /** Back from the camera or a file picker the app opened: no lock for ten minutes, or the delay if longer. */
    @Test fun aTripTheAppStartedGetsGrace() {
        assertFalse(LockTiming.isDue(9 * 60_000, LockDelay.IMMEDIATELY, ownTrip = true))
        assertTrue(LockTiming.isDue(10 * 60_000, LockDelay.IMMEDIATELY, ownTrip = true))
        assertFalse(LockTiming.isDue(14 * 60_000, LockDelay.MINUTES_15, ownTrip = true))
    }
}
