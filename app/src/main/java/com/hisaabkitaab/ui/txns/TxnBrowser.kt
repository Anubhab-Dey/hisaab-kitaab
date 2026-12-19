package com.hisaabkitaab.ui.txns

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.entry.EntryChoices
import com.hisaabkitaab.entry.EntryMessages
import com.hisaabkitaab.ledger.BulkChange
import com.hisaabkitaab.ledger.LedgerException
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.txns.DayGroup
import com.hisaabkitaab.txns.TxnData
import com.hisaabkitaab.txns.TxnFilter
import com.hisaabkitaab.txns.TxnListItem
import com.hisaabkitaab.txns.TxnPage
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.components.OptionPickerSheet
import com.hisaabkitaab.ui.components.PickerOption
import com.hisaabkitaab.ui.icons.HkIcons
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Rows read at a time; scrolling to the end reads the next lot. */
const val TXN_PAGE = 200

/** Room left under a list for the floating Add button. */
val LIST_FAB_CLEARANCE = 88.dp

/** Reads accounts, categories, people and tags; again whenever [refresh] changes. */
@Composable
fun rememberChoices(data: TxnData?, refresh: Any? = null): EntryChoices {
    val choices by produceState(EntryChoices.EMPTY, data, refresh) {
        value = try { data?.choices() ?: EntryChoices.EMPTY } catch (_: Exception) { value }
    }
    return choices
}

/** Words for a refusal from the ledger, naming things instead of ids. */
fun friendlyError(e: Exception, choices: EntryChoices): String =
    if (e is LedgerException) e.problems.map { EntryMessages.friendly(it, choices) }.distinct().joinToString("\n")
    else e.message ?: "Something went wrong. Nothing was changed"

/**
 * The list behind the Transactions tab and search: filter chips, rows grouped by day with what
 * was spent each day, more rows as you scroll, and choosing several (long press) to change
 * them together or move them to the bin. Every change offers Undo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TxnBrowser(
    data: TxnData?,
    filter: TxnFilter,
    onFilterChange: (TxnFilter) -> Unit,
    calendar: CalendarPrefs,
    onOpenTxn: (Long) -> Unit,
    topBar: @Composable () -> Unit,
    whenEmpty: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    above: @Composable () -> Unit = {},
    showList: Boolean = true,
    today: LocalDate = LocalDate.now(),
) {
    val messenger = LocalMessenger.current
    val scope = rememberCoroutineScope()
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var choicesTick by remember { mutableIntStateOf(0) }
    val choices = rememberChoices(data, choicesTick)
    var limit by rememberSaveable(filter) { mutableIntStateOf(TXN_PAGE) }
    val flow = remember(data, filter, calendar, today, limit, showList) {
        if (data == null || !showList) flowOf(TxnPage(emptyList(), false)) else data.list(filter, calendar, today, limit)
    }
    var shown by remember { mutableStateOf<TxnPage?>(null) }
    val page by flow.collectAsState(initial = null)
    page?.let { shown = it }

    var chosen by rememberSaveable { mutableStateOf(listOf<Long>()) }
    val selecting = chosen.isNotEmpty()
    BackHandler(enabled = selecting) { chosen = emptyList() }
    val items = shown?.items.orEmpty()
    // Drop chosen rows that left the list (binned elsewhere, filtered out).
    LaunchedEffect(items) {
        if (shown != null) chosen = chosen.filter { id -> items.any { it.id == id } }
    }
    // A filter naming something that no longer exists (merged, or data restored) drops it.
    LaunchedEffect(choices) {
        if (choices.buckets.isEmpty() && choices.tags.isEmpty()) return@LaunchedEffect
        val ids = choices.buckets.groupBy({ it.kind }, { it.id })
        val kept = filter.keepOnly(
            ids[ChoiceKind.ACCOUNT].orEmpty().toSet(),
            (ids[ChoiceKind.SPENDING].orEmpty() + ids[ChoiceKind.INCOME].orEmpty()).toSet(),
            ids[ChoiceKind.PERSON].orEmpty().toSet(),
            choices.tags.map { it.id }.toSet(),
        )
        if (kept != filter) onFilterChange(kept)
    }

    fun run(done: (List<Long>) -> String, undo: (suspend (List<Long>) -> Unit)?, action: suspend () -> List<Long>) {
        if (data == null) return
        scope.launch {
            try {
                val changed = action()
                chosen = emptyList()
                messenger.show(done(changed), if (undo != null && changed.isNotEmpty()) { { undo(changed) } } else null)
            } catch (e: Exception) {
                messenger.show(friendlyError(e, choices), null)
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        if (selecting) {
            SelectionBar(
                count = chosen.size,
                allChosen = items.isNotEmpty() && chosen.size >= items.size,
                onClose = { chosen = emptyList() },
                onAll = { chosen = items.map { it.id } },
            )
            BulkActions(
                chosen = chosen,
                items = items,
                choices = choices,
                onBulk = { label, change ->
                    val ids = chosen
                    run({ n -> if (n.isEmpty()) "Nothing needed changing" else "$label: ${countWords(n.size)}" }, { data?.undoLast(it) }) {
                        data!!.bulkEdit(ids, change)
                    }
                },
                onBin = {
                    val ids = chosen
                    run({ n -> "Moved ${countWords(n.size)} to the bin" }, { data?.restore(it) }) {
                        data!!.moveToBin(ids); ids
                    }
                },
            )
        } else {
            topBar()
            FilterChipsRow(filter, choices, onFilterChange, onOpenSheet = { choicesTick++; sheetOpen = true })
        }
        above()
        val current = shown
        when {
            !showList -> Unit
            current == null -> Row(Modifier.fillMaxWidth().padding(32.dp), horizontalArrangement = Arrangement.Center) {
                CircularProgressIndicator(Modifier.size(32.dp))
            }
            current.items.isEmpty() && filter.isEmpty && filter.text.isBlank() -> whenEmpty()
            current.items.isEmpty() -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                EmptyState(
                    icon = HkIcons.Search,
                    title = "Nothing matches",
                    body = "No transaction fits these filters. Try fewer, or another word.",
                )
                if (!filter.isEmpty) {
                    OutlinedButton(onClick = { onFilterChange(TxnFilter(text = filter.text)) }) { Text("Clear filters") }
                }
            }
            else -> TxnGroups(
                items = current.items,
                hasMore = current.hasMore,
                today = today,
                chosen = chosen.toSet(),
                onLoadMore = { limit += TXN_PAGE },
                onClick = { item ->
                    if (selecting) chosen = if (item.id in chosen) chosen - item.id else chosen + item.id
                    else onOpenTxn(item.id)
                },
                onLongClick = { item -> if (item.id !in chosen) chosen = chosen + item.id },
            )
        }
    }

    if (sheetOpen) {
        FilterSheet(filter, choices, calendar, onFilterChange, onDismiss = { sheetOpen = false })
    }
}

/** "1 transaction", "3 transactions". */
fun countWords(n: Int) = if (n == 1) "1 transaction" else "$n transactions"

@Composable
fun TxnGroups(
    items: List<TxnListItem>,
    hasMore: Boolean,
    today: LocalDate,
    chosen: Set<Long>,
    onLoadMore: () -> Unit,
    onClick: (TxnListItem) -> Unit,
    onLongClick: ((TxnListItem) -> Unit)?,
    rowNote: (TxnListItem) -> String? = { null },
) {
    val groups = remember(items) { DayGroup.of(items) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = LIST_FAB_CLEARANCE),
    ) {
        groups.forEach { group ->
            item(key = "day-${group.date}") { DayHeader(group, today) }
            items(group.items, key = { it.id }) { item ->
                TxnRow(
                    item = item,
                    onClick = { onClick(item) },
                    selected = item.id in chosen,
                    selecting = chosen.isNotEmpty(),
                    onLongClick = onLongClick?.let { { it(item) } },
                    trailingNote = rowNote(item),
                )
            }
        }
        if (hasMore) {
            item(key = "more") {
                LaunchedEffect(items.size) { onLoadMore() }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(count: Int, allChosen: Boolean, onClose: () -> Unit, onAll: () -> Unit) {
    TopAppBar(
        navigationIcon = { IconButton(onClick = onClose) { Icon(HkIcons.Close, contentDescription = "Stop choosing") } },
        title = {
            Text(
                "$count chosen",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
            )
        },
        actions = { if (!allChosen) TextButton(onClick = onAll) { Text("Choose all") } },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

/** What can be done to the chosen transactions at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BulkActions(
    chosen: List<Long>,
    items: List<TxnListItem>,
    choices: EntryChoices,
    onBulk: (label: String, BulkChange) -> Unit,
    onBin: () -> Unit,
) {
    // Which step is open: date, from (category to change), to:<id>, tag+, tag-, with+, with-.
    var step by rememberSaveable { mutableStateOf<String?>(null) }
    val chosenItems = items.filter { it.id in chosen }
    val usedCategories = chosenItems.flatMap { it.bucketIds }.distinct()
        .filter { choices.kindOf(it) == ChoiceKind.SPENDING || choices.kindOf(it) == ChoiceKind.INCOME }

    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AssistChip(onClick = { step = "date" }, label = { Text("Date") }, leadingIcon = { Icon(HkIcons.Calendar, null, Modifier.size(18.dp)) })
        if (usedCategories.isNotEmpty()) {
            AssistChip(
                onClick = { step = if (usedCategories.size == 1) "to:${usedCategories.single()}" else "from" },
                label = { Text("Category") },
                leadingIcon = { Icon(HkIcons.Shopping, null, Modifier.size(18.dp)) },
            )
        }
        AssistChip(onClick = { step = "tag+" }, label = { Text("Add tag") }, leadingIcon = { Icon(HkIcons.Tag, null, Modifier.size(18.dp)) })
        AssistChip(onClick = { step = "tag-" }, label = { Text("Remove tag") })
        AssistChip(onClick = { step = "with+" }, label = { Text("With…") }, leadingIcon = { Icon(HkIcons.Person, null, Modifier.size(18.dp)) })
        AssistChip(onClick = { step = "with-" }, label = { Text("Not with…") })
        AssistChip(onClick = onBin, label = { Text("Move to bin") }, leadingIcon = { Icon(HkIcons.Bin, null, Modifier.size(18.dp)) })
    }

    val close = { step = null }
    val s = step
    when {
        s == "date" -> {
            val first = chosenItems.firstOrNull()?.date ?: LocalDate.now()
            val state = rememberDatePickerState(initialSelectedDateMillis = first.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
            DatePickerDialog(
                onDismissRequest = close,
                confirmButton = {
                    TextButton(onClick = {
                        state.selectedDateMillis?.let {
                            onBulk("Date changed", BulkChange(onDate = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()))
                        }
                        step = null
                    }) { Text("Move here") }
                },
                dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
            ) { DatePicker(state = state) }
        }
        s == "from" -> OptionPickerSheet(
            title = "Change which category?",
            options = usedCategories.map { PickerOption(it, choices.label(it)) },
            selected = null,
            onPick = { step = "to:$it" },
            onDismiss = close,
        )
        s != null && s.startsWith("to:") -> {
            val from = s.removePrefix("to:").toLong()
            val kind = choices.kindOf(from) ?: ChoiceKind.SPENDING
            OptionPickerSheet(
                title = "Change ${choices.label(from)} to",
                options = choices.pickable(setOf(kind)).filter { it.id != from }.map { PickerOption(it.id, choices.label(it.id)) },
                selected = null,
                onPick = { to -> step = null; onBulk("Category changed", BulkChange(replaceBuckets = mapOf(from to to))) },
                onDismiss = close,
            )
        }
        s == "tag+" || s == "tag-" -> OptionPickerSheet(
            title = if (s == "tag+") "Add which tag?" else "Remove which tag?",
            options = choices.pickableTags().map { PickerOption(it.id, it.name) },
            selected = null,
            onPick = { t ->
                step = null
                if (s == "tag+") onBulk("Tag added", BulkChange(addTagIds = setOf(t)))
                else onBulk("Tag removed", BulkChange(removeTagIds = setOf(t)))
            },
            onDismiss = close,
        )
        s == "with+" || s == "with-" -> OptionPickerSheet(
            title = if (s == "with+") "Who was it with?" else "Remove whom?",
            options = choices.people().map { PickerOption(it.id, it.name) },
            selected = null,
            onPick = { p ->
                step = null
                if (s == "with+") onBulk("Marked with", BulkChange(addPersonIds = setOf(p)))
                else onBulk("Unmarked", BulkChange(removePersonIds = setOf(p)))
            },
            onDismiss = close,
        )
    }
}
