package com.hisaabkitaab.settings

import com.hisaabkitaab.data.db.Coded
import com.hisaabkitaab.money.AmountFormat
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.NumberStyle

/** Light or dark. Stored by [code]. */
enum class ThemeChoice(override val code: String) : Coded {
    DARK("dark"),
    LIGHT("light"),
    FOLLOW_PHONE("follow_phone"),
}

/**
 * The user's settings that the whole app reads. Stored as rows of the `setting` table (so they
 * travel inside every backup) and read through [SettingsStore]. Defaults are what a new user
 * sees: dark, Indian digit grouping, weeks from Monday, months from the 1st, April financial year.
 */
data class AppSettings(
    val theme: ThemeChoice = ThemeChoice.DARK,
    val numberStyle: NumberStyle = NumberStyle.INDIAN,
    val calendar: CalendarPrefs = CalendarPrefs(),
) {
    /** How amounts are written everywhere, from [numberStyle]. */
    val amountFormat: AmountFormat get() = AmountFormat(style = numberStyle)
}
