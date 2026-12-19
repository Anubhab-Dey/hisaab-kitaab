package com.hisaabkitaab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.semantics
import com.hisaabkitaab.money.AmountFormat
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.NumberStyle
import com.hisaabkitaab.money.PeriodKind
import com.hisaabkitaab.money.Periods
import com.hisaabkitaab.settings.AppSettings
import com.hisaabkitaab.ui.components.OptionPickerSheet
import com.hisaabkitaab.ui.components.PickerOption
import com.hisaabkitaab.ui.components.SectionHeader
import com.hisaabkitaab.ui.theme.HkTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.settings.ThemeChoice
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.nav.LaterFeature

private data class ThemeOption(val choice: ThemeChoice, val title: String, val subtitle: String)

private val themeOptions = listOf(
    ThemeOption(ThemeChoice.DARK, "Dark", "The default. Calm in any light."),
    ThemeOption(ThemeChoice.LIGHT, "Light", "Dark text on a pale ground."),
    ThemeOption(ThemeChoice.FOLLOW_PHONE, "Follow the phone", "Dark or light, as the phone's own setting is."),
)

/** Dark, light or follow the phone. Saved in the database, so a backup keeps it. */
@Composable
fun AppearanceScreen(theme: ThemeChoice, onThemeChange: (ThemeChoice) -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar("Appearance", onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), modifier = Modifier.selectableGroup()) {
                themeOptions.forEach { option ->
                    val selected = option.choice == theme
                    ListRow(
                        title = option.title,
                        subtitle = option.subtitle,
                        modifier = Modifier.selectable(selected, role = Role.RadioButton) { onThemeChange(option.choice) },
                        leading = {
                            Icon(
                                when (option.choice) {
                                    ThemeChoice.DARK -> HkIcons.Moon
                                    ThemeChoice.LIGHT -> HkIcons.Sun
                                    ThemeChoice.FOLLOW_PHONE -> HkIcons.Phone
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        },
                        trailing = { RadioButton(selected = selected, onClick = null) },
                    )
                }
            }
        }
    }
}

/** Where a row leads to a part that a later build adds. */
@Composable
fun LaterScreen(feature: LaterFeature, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(feature.title, onBack)
        EmptyState(
            icon = HkIcons.Info,
            title = "Arrives in an upcoming build",
            body = "This part is planned for phase 1 and is being built in order. Nothing here yet.",
        )
    }
}

private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

private fun dayName(day: DayOfWeek): String = day.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
private fun monthName(month: Month): String = month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

/** 1st, 2nd, 3rd, 4th... 11th, 12th, 13th... 21st, 22nd, 23rd... 31st. */
fun ordinal(n: Int): String {
    val suffix = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
    return "$n$suffix"
}

private enum class CalendarPick { WEEK, MONTH, YEAR }

/**
 * Your calendar and number style: how amounts are grouped, which day weeks start on, which day
 * "a month" starts on (for people paid on the 25th), and which month the year starts in. Saved
 * in the database, so a backup keeps them. A preview shows today's week, month and year.
 */
@Composable
fun CalendarSettingsScreen(
    settings: AppSettings,
    onNumberStyleChange: (NumberStyle) -> Unit,
    onCalendarChange: (CalendarPrefs) -> Unit,
    onBack: () -> Unit,
    today: LocalDate = LocalDate.now(),
) {
    var picking by rememberSaveable { mutableStateOf<CalendarPick?>(null) }
    val cal = settings.calendar
    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar("Your calendar and number style", onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader("How numbers look")
                HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), modifier = Modifier.selectableGroup()) {
                    NumberStyle.entries.forEach { style ->
                        val selected = style == settings.numberStyle
                        val full = AmountFormat(style = style).format(1_23_45_678_00L)
                        val short = AmountFormat(style = style, compact = true).format(1_50_000_00L)
                        ListRow(
                            title = if (style == NumberStyle.INDIAN) "Indian" else "International",
                            subtitle = "$full · $short",
                            modifier = Modifier.selectable(selected, role = Role.RadioButton) { onNumberStyleChange(style) },
                            trailing = { RadioButton(selected = selected, onClick = null) },
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader("Your calendar")
                HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    ListRow(
                        title = "Week starts on",
                        subtitle = dayName(cal.weekStart),
                        trailing = { Icon(HkIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        onClick = { picking = CalendarPick.WEEK },
                    )
                    ListRow(
                        title = "Month starts on the",
                        subtitle = ordinal(cal.monthStartDay) + if (cal.monthStartDay == 1) "" else " (for a salary on that day)",
                        trailing = { Icon(HkIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        onClick = { picking = CalendarPick.MONTH },
                    )
                    ListRow(
                        title = "Year starts in",
                        subtitle = monthName(cal.yearStartMonth) + if (cal.yearStartMonth == Month.APRIL) " (Indian financial year)" else "",
                        trailing = { Icon(HkIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        onClick = { picking = CalendarPick.YEAR },
                    )
                }
            }
            CalendarPreview(cal, today)
        }
    }
    when (picking) {
        CalendarPick.WEEK -> OptionPickerSheet(
            title = "Week starts on",
            options = DayOfWeek.entries.map { PickerOption(it, dayName(it)) },
            selected = cal.weekStart,
            onPick = { onCalendarChange(cal.copy(weekStart = it)); picking = null },
            onDismiss = { picking = null },
        )
        CalendarPick.MONTH -> OptionPickerSheet(
            title = "Month starts on the",
            options = (1..31).map { d ->
                PickerOption(d, ordinal(d), subtitle = if (d > 28) "Short months start on their last day" else null)
            },
            selected = cal.monthStartDay,
            onPick = { onCalendarChange(cal.copy(monthStartDay = it)); picking = null },
            onDismiss = { picking = null },
        )
        CalendarPick.YEAR -> OptionPickerSheet(
            title = "Year starts in",
            options = Month.entries.map { PickerOption(it, monthName(it), subtitle = if (it == Month.APRIL) "Indian financial year" else null) },
            selected = cal.yearStartMonth,
            onPick = { onCalendarChange(cal.copy(yearStartMonth = it)); picking = null },
            onDismiss = { picking = null },
        )
        null -> Unit
    }
}

/** Today's week, month and year under the chosen settings, so the effect is plain to see. */
@Composable
private fun CalendarPreview(cal: CalendarPrefs, today: LocalDate) {
    val week = Periods.containing(today, PeriodKind.WEEK, cal)
    val month = Periods.containing(today, PeriodKind.MONTH, cal)
    val year = Periods.containing(today, PeriodKind.YEAR, cal)
    HkCard(container = MaterialTheme.colorScheme.primaryContainer, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
        Text("With these, today falls in", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PreviewLine("This week", "${week.start.format(dayMonth)} to ${week.end.format(dayMonth)}")
            PreviewLine(
                "This month",
                "${monthName(month.start.month)}: ${month.start.format(dayMonth)} to ${month.end.format(dayMonth)}",
            )
            PreviewLine("This year", "${Periods.yearLabel(year)}: ${year.start.format(dayMonthYear)} to ${year.end.format(dayMonthYear)}")
        }
    }
}

@Composable
private fun PreviewLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.width(96.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = HkTheme.colors.heroText, modifier = Modifier.weight(1f))
    }
}
