package com.hisaabkitaab.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

class PeriodsTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    @Test fun weekStartsOnTheChosenDay() {
        // 19 Dec 2026 is a Saturday.
        val monday = Periods.containing(d(2026, 12, 19), PeriodKind.WEEK)
        assertEquals(d(2026, 12, 14), monday.start)
        assertEquals(d(2026, 12, 20), monday.end)
        val sunday = Periods.containing(d(2026, 12, 19), PeriodKind.WEEK, CalendarPrefs(weekStart = DayOfWeek.SUNDAY))
        assertEquals(d(2026, 12, 13), sunday.start)
        val saturday = Periods.containing(d(2026, 12, 19), PeriodKind.WEEK, CalendarPrefs(weekStart = DayOfWeek.SATURDAY))
        assertEquals(d(2026, 12, 19), saturday.start)
        assertEquals(7L, saturday.days)
    }

    @Test fun calendarMonthByDefault() {
        val p = Periods.containing(d(2028, 2, 10), PeriodKind.MONTH)
        assertEquals(d(2028, 2, 1), p.start)
        assertEquals(d(2028, 2, 29), p.end) // leap year
    }

    @Test fun monthStartingOnThe25th() {
        val prefs = CalendarPrefs(monthStartDay = 25)
        val beforePayday = Periods.containing(d(2026, 12, 14), PeriodKind.MONTH, prefs)
        assertEquals(d(2026, 11, 25), beforePayday.start)
        assertEquals(d(2026, 12, 24), beforePayday.end)
        val onPayday = Periods.containing(d(2026, 12, 25), PeriodKind.MONTH, prefs)
        assertEquals(d(2026, 12, 25), onPayday.start)
        assertEquals(d(2027, 1, 24), onPayday.end)
        // Across a year end, and January's period crosses into February.
        assertEquals(d(2027, 1, 25), Periods.next(onPayday, prefs).start)
    }

    @Test fun monthStartDayPastTheEndOfShortMonths() {
        val prefs = CalendarPrefs(monthStartDay = 31)
        val feb = Periods.monthPeriod(YearMonth.of(2027, 2), prefs)
        assertEquals(d(2027, 2, 28), feb.start)
        assertEquals(d(2027, 3, 30), feb.end)
        val jan = Periods.monthPeriod(YearMonth.of(2027, 1), prefs)
        assertEquals(d(2027, 1, 31), jan.start)
        assertEquals(d(2027, 2, 27), jan.end)
        assertEquals(feb, Periods.containing(d(2027, 3, 15), PeriodKind.MONTH, prefs))
    }

    @Test fun periodsTileWithNoGapsOrOverlaps() {
        for (startDay in listOf(1, 15, 25, 28, 29, 30, 31)) {
            val prefs = CalendarPrefs(monthStartDay = startDay)
            var p = Periods.containing(d(2023, 1, 1), PeriodKind.MONTH, prefs)
            repeat(72) {
                val n = Periods.next(p, prefs)
                assertEquals("start day $startDay after $p", p.end.plusDays(1), n.start)
                assertEquals(p, Periods.previous(n, prefs))
                p = n
            }
        }
        var day = d(2024, 1, 1)
        val prefs = CalendarPrefs(monthStartDay = 30, weekStart = DayOfWeek.WEDNESDAY)
        while (day.year < 2026) {
            for (kind in PeriodKind.entries) assertTrue(day in Periods.containing(day, kind, prefs))
            day = day.plusDays(1)
        }
    }

    @Test fun indianFinancialYear() {
        val fy = Periods.containing(d(2027, 3, 31), PeriodKind.YEAR)
        assertEquals(d(2026, 4, 1), fy.start)
        assertEquals(d(2027, 3, 31), fy.end)
        assertEquals("FY 2026-27", Periods.yearLabel(fy))
        assertEquals(d(2027, 4, 1), Periods.containing(d(2027, 4, 1), PeriodKind.YEAR).start)
        // Month start day does not move the year.
        assertEquals(d(2026, 4, 1), Periods.containing(d(2026, 4, 2), PeriodKind.YEAR, CalendarPrefs(monthStartDay = 25)).start)
        val calendar = Periods.containing(d(2026, 6, 1), PeriodKind.YEAR, CalendarPrefs(yearStartMonth = Month.JANUARY))
        assertEquals(d(2026, 1, 1), calendar.start)
        assertEquals("2026", Periods.yearLabel(calendar))
        assertEquals("FY 2099-00", Periods.yearLabel(Periods.containing(d(2099, 5, 1), PeriodKind.YEAR)))
    }
}
