package com.hisaabkitaab.app

import com.hisaabkitaab.app.DailyUpkeep.Companion.DAY_MILLIS
import com.hisaabkitaab.app.DailyUpkeep.Companion.isDue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyUpkeepRuleTest {
    private val now = 1_800_000_000_000L

    @Test fun dueWhenNeverRun() = assertTrue(isDue(null, now))

    @Test fun notDueWithinADay() {
        assertFalse(isDue(now, now))
        assertFalse(isDue(now - DAY_MILLIS + 1, now))
    }

    @Test fun dueAfterADay() = assertTrue(isDue(now - DAY_MILLIS, now))

    @Test fun dueWhenTheClockWentBack() = assertTrue(isDue(now + 1, now))
}
