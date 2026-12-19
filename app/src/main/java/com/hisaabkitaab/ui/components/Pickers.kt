package com.hisaabkitaab.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.ui.icons.HkIcons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One choice in an [OptionPickerSheet]. */
data class PickerOption<T>(
    val value: T,
    val title: String,
    val subtitle: String? = null,
    val leading: (@Composable () -> Unit)? = null,
)

/** Picker lists longer than this get a search box at the top. */
const val PICKER_SEARCH_FROM = 8

/** Options whose title contains every word of [query], ignoring case. Pure, for tests too. */
fun <T> filterOptions(options: List<PickerOption<T>>, query: String): List<PickerOption<T>> {
    val words = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return options
    return options.filter { o -> val t = o.title.lowercase(Locale.ROOT); words.all { it in t } }
}

/**
 * A bottom sheet to pick one thing (an account, a category, a person, a setting value). Long
 * lists get a search box. The current choice shows a tick, and TalkBack hears "selected".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> OptionPickerSheet(
    title: String,
    options: List<PickerOption<T>>,
    selected: T?,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = options.size > PICKER_SEARCH_FROM)
    var query by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            if (options.size > PICKER_SEARCH_FROM) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = { Icon(HkIcons.Search, contentDescription = null) },
                    label = { Text("Search") },
                )
            }
            val shown = remember(options, query) { filterOptions(options, query) }
            LazyColumn(Modifier.fillMaxWidth().selectableGroup()) {
                items(shown) { option ->
                    val isSelected = option.value == selected
                    ListRow(
                        title = option.title,
                        subtitle = option.subtitle,
                        leading = option.leading,
                        modifier = Modifier.selectable(isSelected, role = Role.RadioButton) { onPick(option.value) },
                        trailing = if (isSelected) {
                            { Icon(HkIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) }
                        } else null,
                    )
                }
            }
            if (shown.isEmpty()) {
                Text(
                    "Nothing matches \"$query\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
        }
    }
}

private val chipDate = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** "Today", "Yesterday", or "14 Dec 2026". */
fun dateLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> chipDate.format(date)
}

/** A chip showing a date; tapping it opens the calendar to change it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateChip(
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
) {
    var open by rememberSaveable { mutableStateOf(false) }
    AssistChip(
        onClick = { open = true },
        label = { Text(dateLabel(date, today)) },
        leadingIcon = { Icon(HkIcons.Calendar, contentDescription = null, modifier = Modifier.size(18.dp)) },
        modifier = modifier,
    )
    if (open) {
        // The picker works in UTC midnight millis; converting through UTC keeps the same day.
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        onDateChange(java.time.Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    open = false
                }) { Text("Done") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        ) {
            DatePicker(state = state)
        }
    }
}

private val chipTime = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

/** "9:05 am", or "Add time" when there is none. */
fun timeLabel(time: LocalTime?): String =
    time?.let { chipTime.format(it).replace("AM", "am").replace("PM", "pm") } ?: "Add time"

/**
 * A chip for the time of day, which is optional: "Add time" until one is picked. Tapping opens
 * the clock; "No time" clears it again. Untimed entries list before timed ones on their day.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeChip(
    time: LocalTime?,
    onTimeChange: (LocalTime?) -> Unit,
    modifier: Modifier = Modifier,
    now: () -> LocalTime = { LocalTime.now() },
) {
    var open by rememberSaveable { mutableStateOf(false) }
    AssistChip(
        onClick = { open = true },
        label = { Text(timeLabel(time)) },
        leadingIcon = { Icon(HkIcons.Clock, contentDescription = null, modifier = Modifier.size(18.dp)) },
        modifier = modifier,
    )
    if (open) {
        val start = time ?: now()
        val state = rememberTimePickerState(initialHour = start.hour, initialMinute = start.minute, is24Hour = false)
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Time") },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = { onTimeChange(LocalTime.of(state.hour, state.minute)); open = false }) { Text("Done") }
            },
            dismissButton = {
                if (time != null) {
                    TextButton(onClick = { onTimeChange(null); open = false }) { Text("No time") }
                } else {
                    TextButton(onClick = { open = false }) { Text("Cancel") }
                }
            },
        )
    }
}
