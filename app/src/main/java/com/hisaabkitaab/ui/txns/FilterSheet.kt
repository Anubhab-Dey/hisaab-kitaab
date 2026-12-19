package com.hisaabkitaab.ui.txns

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.data.Money
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.entry.EntryChoices
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.txns.KindFilter
import com.hisaabkitaab.txns.PeriodFilter
import com.hisaabkitaab.txns.TxnFilter
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.theme.LocalAmountFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SHORT_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** Words for the period chip: "This month", or "1 Jan 2026 – 31 Jan 2026" for picked dates. */
fun periodLabel(f: TxnFilter): String = when (f.period) {
    PeriodFilter.CUSTOM -> when {
        f.from != null && f.to != null -> "${SHORT_DATE.format(f.from)} – ${SHORT_DATE.format(f.to)}"
        f.from != null -> "From ${SHORT_DATE.format(f.from)}"
        f.to != null -> "Until ${SHORT_DATE.format(f.to)}"
        else -> "Any date"
    }
    else -> f.period.label
}

/** One chip per set filter value, each removable on its own. Pure, so tests can read it. */
data class ActiveChip(val label: String, val without: TxnFilter)

fun activeChips(f: TxnFilter, choices: EntryChoices, money: (Long) -> String): List<ActiveChip> {
    val out = mutableListOf<ActiveChip>()
    if (f.period != PeriodFilter.ALL) out += ActiveChip(periodLabel(f), f.copy(period = PeriodFilter.ALL, from = null, to = null))
    f.kinds.sortedBy { it.ordinal }.forEach { out += ActiveChip(it.label, f.copy(kinds = f.kinds - it)) }
    f.accounts.forEach { out += ActiveChip(choices.label(it), f.copy(accounts = f.accounts - it)) }
    f.categories.forEach { out += ActiveChip(choices.label(it), f.copy(categories = f.categories - it)) }
    f.people.forEach { out += ActiveChip("With ${choices.label(it)}", f.copy(people = f.people - it)) }
    f.tags.forEach { out += ActiveChip(choices.tag(it)?.name ?: "Tag", f.copy(tags = f.tags - it)) }
    if (f.minAmount != null || f.maxAmount != null) {
        val label = when {
            f.minAmount != null && f.maxAmount != null -> "${money(f.minAmount)} to ${money(f.maxAmount)}"
            f.minAmount != null -> "${money(f.minAmount)} or more"
            else -> "Up to ${money(f.maxAmount!!)}"
        }
        out += ActiveChip(label, f.copy(minAmount = null, maxAmount = null))
    }
    return out
}

/**
 * The row under the top bar: "This month" as a one-tap chip, then a removable chip for each
 * filter that is on, then "Filters" to open the full sheet.
 */
@Composable
fun FilterChipsRow(
    filter: TxnFilter,
    choices: EntryChoices,
    onChange: (TxnFilter) -> Unit,
    onOpenSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val money = LocalAmountFormat.current
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (filter.period == PeriodFilter.ALL || filter.period == PeriodFilter.THIS_MONTH) {
            val on = filter.period == PeriodFilter.THIS_MONTH
            FilterChip(
                selected = on,
                onClick = { onChange(filter.copy(period = if (on) PeriodFilter.ALL else PeriodFilter.THIS_MONTH, from = null, to = null)) },
                label = { Text("This month") },
                leadingIcon = if (on) { { Icon(HkIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp)) } } else null,
            )
        }
        activeChips(filter, choices, money::format)
            .filterNot { filter.period == PeriodFilter.THIS_MONTH && it.label == PeriodFilter.THIS_MONTH.label }
            .forEach { chip ->
                InputChip(
                    selected = true,
                    onClick = { onChange(chip.without) },
                    label = { Text(chip.label) },
                    trailingIcon = { Icon(HkIcons.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp)) },
                )
            }
        FilterChip(
            selected = false,
            onClick = onOpenSheet,
            label = { Text(if (filter.count > 0) "Filters (${filter.count})" else "Filters") },
            leadingIcon = { Icon(HkIcons.Filter, contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
    }
}

/**
 * Every filter in one sheet: when, what kind, accounts, categories, people, tags, amount. Changes
 * apply as they are tapped, so the list behind updates straight away; "Clear all" resets.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterSheet(
    filter: TxnFilter,
    choices: EntryChoices,
    calendar: CalendarPrefs,
    onChange: (TxnFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pickingDates by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Filters", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })

            Section("When")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PeriodFilter.entries.forEach { p ->
                    val on = filter.period == p
                    FilterChip(
                        selected = on,
                        onClick = {
                            if (p == PeriodFilter.CUSTOM) pickingDates = true
                            else onChange(filter.copy(period = p, from = null, to = null))
                        },
                        label = { Text(if (p == PeriodFilter.CUSTOM && on) periodLabel(filter) else p.label) },
                    )
                }
            }

            Section("Kind")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KindFilter.entries.forEach { k ->
                    val on = k in filter.kinds
                    FilterChip(
                        selected = on,
                        onClick = { onChange(filter.copy(kinds = if (on) filter.kinds - k else filter.kinds + k)) },
                        label = { Text(k.label) },
                    )
                }
            }

            BucketChips("Accounts", choices, setOf(ChoiceKind.ACCOUNT), filter.accounts) { onChange(filter.copy(accounts = it)) }
            BucketChips("Categories", choices, setOf(ChoiceKind.SPENDING, ChoiceKind.INCOME), filter.categories) {
                onChange(filter.copy(categories = it))
            }
            BucketChips("People", choices, setOf(ChoiceKind.PERSON), filter.people) { onChange(filter.copy(people = it)) }

            val tags = choices.tags.filter { it.archivedAt == null || it.id in filter.tags }.sortedBy { it.name.lowercase() }
            if (tags.isNotEmpty()) {
                Section("Tags")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tags.forEach { t ->
                        val on = t.id in filter.tags
                        FilterChip(
                            selected = on,
                            onClick = { onChange(filter.copy(tags = if (on) filter.tags - t.id else filter.tags + t.id)) },
                            label = { Text(t.name) },
                        )
                    }
                }
            }

            Section("Amount")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AmountField("At least", filter.minAmount, Modifier.weight(1f)) { onChange(filter.copy(minAmount = it)) }
                AmountField("At most", filter.maxAmount, Modifier.weight(1f)) { onChange(filter.copy(maxAmount = it)) }
            }

            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { onChange(TxnFilter(text = filter.text)) }, modifier = Modifier.weight(1f)) { Text("Clear all") }
                Button(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Done") }
            }
        }
    }
    if (pickingDates) {
        val (start, end) = filter.dates(LocalDate.now(), calendar)
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = start?.let(::utcMillis),
            initialSelectedEndDateMillis = end?.let(::utcMillis),
        )
        DatePickerDialog(
            onDismissRequest = { pickingDates = false },
            confirmButton = {
                TextButton(onClick = {
                    val from = state.selectedStartDateMillis?.let(::utcDate)
                    val to = state.selectedEndDateMillis?.let(::utcDate)
                    if (from != null || to != null) onChange(filter.copy(period = PeriodFilter.CUSTOM, from = from, to = to ?: from))
                    pickingDates = false
                }) { Text("Done") }
            },
            dismissButton = { TextButton(onClick = { pickingDates = false }) { Text("Cancel") } },
        ) {
            DateRangePicker(state = state, modifier = Modifier.weight(1f))
        }
    }
}

// The pickers work in UTC midnight millis; converting through UTC keeps the same day.
private fun utcMillis(d: LocalDate) = d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun utcDate(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp).semantics { heading() },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BucketChips(
    title: String,
    choices: EntryChoices,
    kinds: Set<ChoiceKind>,
    chosen: Set<Long>,
    onChange: (Set<Long>) -> Unit,
) {
    // Archived ones stay out, unless already chosen (so they can be taken off).
    val shown = choices.pickable(kinds) + chosen.mapNotNull { id -> choices[id]?.takeIf { it.archived && it.kind in kinds } }
    if (shown.isEmpty()) return
    Section(title)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { b ->
            val on = b.id in chosen
            FilterChip(
                selected = on,
                onClick = { onChange(if (on) chosen - b.id else chosen + b.id) },
                label = { Text(choices.label(b.id)) },
            )
        }
    }
}

/** A rupee amount box; empty means no limit. Applies when what is typed reads as an amount. */
@Composable
private fun AmountField(label: String, value: Long?, modifier: Modifier, onChange: (Long?) -> Unit) {
    var text by rememberSaveable(value == null) { mutableStateOf(value?.let { java.math.BigDecimal.valueOf(it, 2).stripTrailingZeros().toPlainString() } ?: "") }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t
            if (t.isBlank()) onChange(null)
            else runCatching { Money.parseInr(t) }.getOrNull()?.takeIf { it >= 0 }?.let(onChange)
        },
        label = { Text(label) },
        prefix = { Text("₹") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}
