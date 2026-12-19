package com.hisaabkitaab.settings

import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.NumberStyle
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.Month

class SettingsCodecTest {
    @Test fun noRowsMeansDefaults() {
        val s = SettingsCodec.decode(emptyMap())
        assertEquals(ThemeChoice.DARK, s.theme)
        assertEquals(NumberStyle.INDIAN, s.numberStyle)
        assertEquals(CalendarPrefs(DayOfWeek.MONDAY, 1, Month.APRIL), s.calendar)
    }

    @Test fun roundTrip() {
        val s = AppSettings(
            theme = ThemeChoice.FOLLOW_PHONE,
            numberStyle = NumberStyle.INTERNATIONAL,
            calendar = CalendarPrefs(DayOfWeek.SUNDAY, 25, Month.JANUARY),
        )
        assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)))
    }

    /** These words are stored in users' databases and backups: they must never change. */
    @Test fun storedWordsAreFixed() {
        assertEquals(
            mapOf(
                "theme" to "light",
                "number_style" to "international",
                "week_start" to "sunday",
                "month_start_day" to "25",
                "year_start_month" to "january",
            ),
            SettingsCodec.encode(
                AppSettings(ThemeChoice.LIGHT, NumberStyle.INTERNATIONAL, CalendarPrefs(DayOfWeek.SUNDAY, 25, Month.JANUARY)),
            ),
        )
        assertEquals(listOf("dark", "light", "follow_phone"), ThemeChoice.entries.map { it.code })
    }

    @Test fun badValuesFallBackOneByOne() {
        val s = SettingsCodec.decode(
            mapOf(
                "theme" to "purple",
                "number_style" to "international",
                "week_start" to "funday",
                "month_start_day" to "32",
                "year_start_month" to "JANUARY",
                "some_future_key" to "anything",
            ),
        )
        assertEquals(ThemeChoice.DARK, s.theme)
        assertEquals(NumberStyle.INTERNATIONAL, s.numberStyle)
        assertEquals(DayOfWeek.MONDAY, s.calendar.weekStart)
        assertEquals(1, s.calendar.monthStartDay)
        assertEquals(Month.JANUARY, s.calendar.yearStartMonth)
        assertEquals(1, SettingsCodec.decode(mapOf("month_start_day" to "0")).calendar.monthStartDay)
        assertEquals(1, SettingsCodec.decode(mapOf("month_start_day" to "x")).calendar.monthStartDay)
    }

    @Test fun amountFormatFollowsNumberStyle() {
        assertEquals("₹12,34,567.00", AppSettings().amountFormat.format(1_234_567_00))
        assertEquals("₹1,234,567.00", AppSettings(numberStyle = NumberStyle.INTERNATIONAL).amountFormat.format(1_234_567_00))
    }
}
