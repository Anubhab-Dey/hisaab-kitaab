package com.hisaabkitaab.ui

import com.hisaabkitaab.backup.BackupCounts
import com.hisaabkitaab.ui.care.backupTime
import com.hisaabkitaab.ui.care.countsLine
import com.hisaabkitaab.ui.screens.ordinal
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** Words the settings and backup screens build from numbers. */
class ScreenWordsTest {
    @Test fun ordinals() {
        assertEquals(
            listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "23rd", "25th", "31st"),
            listOf(1, 2, 3, 4, 11, 12, 13, 21, 22, 23, 25, 31).map(::ordinal),
        )
    }

    @Test fun countsReadNaturally() {
        assertEquals("1 transaction, 2 accounts, 1 person, 0 receipts", countsLine(BackupCounts(1, 2, 1, 0)))
        assertEquals("120 transactions, 1 account, 3 people, 1 receipt", countsLine(BackupCounts(120, 1, 3, 1)))
    }

    @Test fun backupTimeIsInThePhonesZone() {
        val at = Instant.parse("2026-12-19T05:00:00Z").toEpochMilli()
        assertEquals("19 Dec 2026, 10:30 AM", backupTime(at, ZoneId.of("Asia/Kolkata")))
    }
}
