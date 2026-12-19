package com.hisaabkitaab.settings

import com.hisaabkitaab.data.db.codeOf
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.NumberStyle
import java.time.DayOfWeek
import java.time.Month

/**
 * Turns `setting` rows into [AppSettings] and back. Pure, so it is tested on the JVM.
 *
 * Every value is a fixed lower-case word or a plain number, never a Kotlin name, so renaming code
 * can never change what a stored row means. A missing, unknown or out-of-range value reads as
 * the default, and keys this version does not know are left alone (a newer app may have added
 * them, and a restore must not lose them).
 */
object SettingsCodec {
    object Keys {
        const val THEME = "theme"
        const val NUMBER_STYLE = "number_style"
        const val WEEK_START = "week_start"
        const val MONTH_START_DAY = "month_start_day"
        const val YEAR_START_MONTH = "year_start_month"
    }

    fun decode(rows: Map<String, String>): AppSettings {
        val defaults = AppSettings()
        val calendar = defaults.calendar
        return AppSettings(
            theme = rows[Keys.THEME]?.let { codeOf<ThemeChoice>(it) } ?: defaults.theme,
            numberStyle = rows[Keys.NUMBER_STYLE]?.let { codeOf<NumberStyle>(it) } ?: defaults.numberStyle,
            calendar = CalendarPrefs(
                weekStart = rows[Keys.WEEK_START]?.let(::dayOf) ?: calendar.weekStart,
                monthStartDay = rows[Keys.MONTH_START_DAY]?.trim()?.toIntOrNull()?.takeIf { it in 1..31 }
                    ?: calendar.monthStartDay,
                yearStartMonth = rows[Keys.YEAR_START_MONTH]?.let(::monthOf) ?: calendar.yearStartMonth,
            ),
        )
    }

    fun theme(value: ThemeChoice): Pair<String, String> = Keys.THEME to value.code
    fun numberStyle(value: NumberStyle): Pair<String, String> = Keys.NUMBER_STYLE to value.code

    fun calendar(value: CalendarPrefs): List<Pair<String, String>> = listOf(
        Keys.WEEK_START to value.weekStart.name.lowercase(),
        Keys.MONTH_START_DAY to value.monthStartDay.toString(),
        Keys.YEAR_START_MONTH to value.yearStartMonth.name.lowercase(),
    )

    /** Every row for [settings]: what a fresh write of all of them stores. */
    fun encode(settings: AppSettings): Map<String, String> =
        (listOf(theme(settings.theme), numberStyle(settings.numberStyle)) + calendar(settings.calendar)).toMap()

    private fun dayOf(text: String): DayOfWeek? = DayOfWeek.entries.firstOrNull { it.name.equals(text.trim(), true) }
    private fun monthOf(text: String): Month? = Month.entries.firstOrNull { it.name.equals(text.trim(), true) }
}
