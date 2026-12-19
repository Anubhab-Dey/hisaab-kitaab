package com.hisaabkitaab.money

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * The user's calendar: which day a week starts on, which day of the month a "month" starts on
 * (for people paid on the 25th), and which month the year starts in (April for the Indian
 * financial year). Thread 8 stores these in the settings table; the maths lives here.
 */
data class CalendarPrefs(
    val weekStart: DayOfWeek = DayOfWeek.MONDAY,
    /** 1 to 31. A start day past the end of a short month starts on that month's last day. */
    val monthStartDay: Int = 1,
    val yearStartMonth: Month = Month.APRIL,
) {
    init {
        require(monthStartDay in 1..31) { "Month start day must be 1 to 31, not $monthStartDay" }
    }
}

enum class PeriodKind { DAY, WEEK, MONTH, YEAR }

/** A run of calendar days, both ends included. */
data class Period(val kind: PeriodKind, val start: LocalDate, val end: LocalDate) {
    init {
        require(!end.isBefore(start)) { "A period cannot end before it starts" }
    }

    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)

    val days: Long get() = ChronoUnit.DAYS.between(start, end) + 1
}

/**
 * Period maths. Every function is pure: same inputs, same answer, no clock.
 *
 * - Week: starts on [CalendarPrefs.weekStart].
 * - Month: the "December" month with start day 25 runs 25 Dec to 24 Jan. A day before the 25th
 *   belongs to the previous month's period. Start day 31 in February starts on the 28th (29th).
 * - Year: starts on the 1st of [CalendarPrefs.yearStartMonth]; April gives the Indian financial
 *   year, 1 Apr to 31 Mar. The month start day does not move the year.
 */
object Periods {

    fun containing(date: LocalDate, kind: PeriodKind, prefs: CalendarPrefs = CalendarPrefs()): Period =
        when (kind) {
            PeriodKind.DAY -> Period(kind, date, date)
            PeriodKind.WEEK -> {
                val back = (date.dayOfWeek.value - prefs.weekStart.value + 7) % 7
                val start = date.minusDays(back.toLong())
                Period(kind, start, start.plusDays(6))
            }
            PeriodKind.MONTH -> {
                val ym = YearMonth.from(date)
                val label = if (date.isBefore(monthStart(ym, prefs.monthStartDay))) ym.minusMonths(1) else ym
                monthPeriod(label, prefs)
            }
            PeriodKind.YEAR -> {
                val startYear = if (date.monthValue >= prefs.yearStartMonth.value) date.year else date.year - 1
                val start = LocalDate.of(startYear, prefs.yearStartMonth, 1)
                Period(kind, start, start.plusYears(1).minusDays(1))
            }
        }

    /** The month period named by [month]: it starts in that calendar month. */
    fun monthPeriod(month: YearMonth, prefs: CalendarPrefs = CalendarPrefs()): Period =
        Period(
            PeriodKind.MONTH,
            monthStart(month, prefs.monthStartDay),
            monthStart(month.plusMonths(1), prefs.monthStartDay).minusDays(1),
        )

    fun next(period: Period, prefs: CalendarPrefs = CalendarPrefs()): Period =
        containing(period.end.plusDays(1), period.kind, prefs)

    fun previous(period: Period, prefs: CalendarPrefs = CalendarPrefs()): Period =
        containing(period.start.minusDays(1), period.kind, prefs)

    /** "FY 2026-27" for the year period starting in 2026; "2026" when the year starts in January. */
    fun yearLabel(period: Period): String {
        require(period.kind == PeriodKind.YEAR) { "Not a year period" }
        return if (period.start.month == Month.JANUARY) {
            period.start.year.toString()
        } else {
            "FY ${period.start.year}-${(period.end.year % 100).toString().padStart(2, '0')}"
        }
    }

    private fun monthStart(month: YearMonth, startDay: Int): LocalDate =
        month.atDay(minOf(startDay, month.lengthOfMonth()))
}
