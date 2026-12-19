package com.hisaabkitaab.ui.manage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.entry.EntryChoices
import com.hisaabkitaab.manage.ManageData
import com.hisaabkitaab.manage.PeopleOverview
import com.hisaabkitaab.manage.PersonForm
import com.hisaabkitaab.manage.PersonItem
import com.hisaabkitaab.manage.Standing
import com.hisaabkitaab.ui.components.AmountText
import com.hisaabkitaab.ui.components.AmountTone
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.components.MenuRow
import com.hisaabkitaab.ui.components.OptionPickerSheet
import com.hisaabkitaab.ui.components.PersonAvatar
import com.hisaabkitaab.ui.components.PickerOption
import com.hisaabkitaab.ui.components.SectionHeader
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.components.TabTopBar
import com.hisaabkitaab.ui.components.dateLabel
import com.hisaabkitaab.ui.components.rowAmountStyle
import com.hisaabkitaab.ui.entry.ConfirmDialog
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.nav.Route
import com.hisaabkitaab.ui.theme.LocalAmountFormat
import com.hisaabkitaab.ui.txns.LocalMessenger
import com.hisaabkitaab.ui.txns.friendlyError
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Room left under a tab's content for the floating Add button. */
private val FAB_CLEARANCE = 88.dp

fun toneOf(standing: Standing): AmountTone = when (standing) {
    Standing.OWES_YOU -> AmountTone.OWED_TO_YOU
    Standing.YOU_OWE -> AmountTone.YOU_OWE
    Standing.SETTLED -> AmountTone.NEUTRAL
}

/** What TalkBack hears after the amount, since the colour alone carries the meaning. */
private fun spokenStanding(standing: Standing): String? = when (standing) {
    Standing.OWES_YOU -> "owes you"
    Standing.YOU_OWE -> "you owe"
    Standing.SETTLED -> null
}

/**
 * The People tab: everyone with what is between you, those with something still open first.
 * Owed to you is mint, what you owe is amber, settled is plain. No reminders, no nudges.
 */
@Composable
fun PeopleScreen(data: ManageData? = null, onOpen: (Route) -> Unit = {}) {
    val flow = remember(data) { data?.people() ?: flowOf(PeopleOverview(emptyList(), emptyList())) }
    val overview by flow.collectAsState(initial = null)
    Column(Modifier.fillMaxSize()) {
        TabTopBar("People", actions = {
            if (data != null) IconButton(onClick = { onOpen(Route.PersonEdit(null)) }) { Icon(HkIcons.Add, contentDescription = "Add person") }
        })
        val o = overview ?: return@Column
        if (o.isEmpty) {
            EmptyState(
                icon = HkIcons.People,
                title = "No one here yet",
                body = "Add someone to a transaction, like a friend you shared a bill with, and they show up here with what is between you.",
            )
            return@Column
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = FAB_CLEARANCE),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (o.owedToYou != 0L || o.youOwe != 0L) {
                HkCard(container = MaterialTheme.colorScheme.primaryContainer, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Owed to you", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            AmountText(o.owedToYou, style = MaterialTheme.typography.titleLarge, tone = AmountTone.OWED_TO_YOU)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("You owe", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            AmountText(o.youOwe, style = MaterialTheme.typography.titleLarge, tone = AmountTone.YOU_OWE)
                        }
                    }
                }
            }
            if (o.people.isNotEmpty()) {
                HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    o.people.forEach { PersonRow(it) { onOpen(Route.Person(it.id)) } }
                }
            }
            ArchivedSection(o.archived.size) {
                HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    o.archived.forEach { PersonRow(it) { onOpen(Route.Person(it.id)) } }
                }
            }
        }
    }
}

@Composable
private fun PersonRow(item: PersonItem, onClick: () -> Unit) {
    ListRow(
        title = item.name,
        subtitle = item.rowLine,
        leading = { PersonAvatar(item.name, item.id) },
        trailing = {
            if (item.balance != 0L) {
                AmountText(
                    kotlin.math.abs(item.balance), style = rowAmountStyle(), tone = toneOf(item.standing),
                    spokenSuffix = spokenStanding(item.standing),
                )
            }
        },
        onClick = onClick,
    )
}

/** One person: where things stand, record a repayment, the money between you, and their actions. */
@Composable
fun PersonScreen(
    id: Long,
    data: ManageData?,
    onBack: () -> Unit,
    onOpen: (Route) -> Unit,
    onPayBack: (Long) -> Unit,
    today: LocalDate = LocalDate.now(),
) {
    var limit by rememberSaveable { mutableIntStateOf(HISTORY_PAGE) }
    val flow = remember(data, id, limit) { data?.person(id, limit) ?: flowOf(null) }
    val page by flow.collectAsState(initial = null)
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(page) { if (page != null) loaded = true }
    var merging by rememberSaveable { mutableStateOf(false) }
    var mergeInto by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var people by remember { mutableStateOf(EntryChoices.EMPTY) }
    val messenger = LocalMessenger.current
    val scope = rememberCoroutineScope()
    val p = page

    fun run(done: String, undo: (suspend () -> Unit)? = null, after: () -> Unit = {}, action: suspend (ManageData) -> Unit) {
        val d = data ?: return
        scope.launch {
            try {
                action(d)
                messenger.show(done, undo)
                after()
            } catch (e: Exception) {
                messenger.show(friendlyError(e, people), null)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(p?.item?.name ?: "Person", onBack, actions = {
            if (p != null) IconButton(onClick = { onOpen(Route.PersonEdit(id)) }) { Icon(HkIcons.Edit, contentDescription = "Edit person") }
        })
        if (p == null) {
            if (loaded || data == null) EmptyState(HkIcons.People, "This person is gone", "They were deleted, or the data was restored from a backup.")
            return@Column
        }
        val item = p.item
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = LIST_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            HeroAmount(
                item.headline,
                kotlin.math.abs(item.balance),
                tone = toneOf(item.standing),
                spokenSuffix = spokenStanding(item.standing),
                leading = { PersonAvatar(item.name, item.id, size = 56.dp) },
            )
            val facts = listOfNotNull(
                p.opening?.let {
                    val amount = LocalAmountFormat.current.format(kotlin.math.abs(it.amount))
                    val way = if (it.amount > 0) "owed you" else "you owed"
                    "Before the app: $amount $way, on ${dateLabel(it.onDate, today)}"
                },
                item.note,
                if (item.archived) "Archived: kept in history, but not offered when adding" else null,
            )
            if (facts.isNotEmpty()) {
                Text(facts.joinToString("\n"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ActionRow {
                if (!item.archived) ActionButton("Record repayment", Modifier.weight(1f), primary = true) { onPayBack(id) }
                ActionButton("Everything with ${item.name}", Modifier.weight(1f)) { onOpen(Route.TxnsOf(false, id)) }
            }
            HistoryCard(
                title = "Money between you",
                rows = p.history,
                hasMore = p.hasMore,
                today = today,
                onOpenTxn = { onOpen(Route.TxnDetail(it)) },
                onMore = { limit += HISTORY_PAGE },
                empty = "Nothing owed either way yet. A share you pay for them, or money they lend you, shows up here.",
            )
            Text(
                "A plus means ${item.name} owes you more after it; a minus means less. The figure under each is where things stood then.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader("Organise")
                HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    MenuRow(HkIcons.Edit, "Edit details", "Name, note, what was owed before the app") { onOpen(Route.PersonEdit(id)) }
                    if (!item.archived) {
                        MenuRow(HkIcons.Merge, "Merge into someone else", "When the same person was added twice") {
                            scope.launch { people = data?.choices() ?: EntryChoices.EMPTY; merging = true }
                        }
                        MenuRow(HkIcons.Archive, "Archive", "Hide them when adding; history stays") {
                            run("Archived ${item.name}", undo = { data?.unarchive(id) }) { it.archive(id) }
                        }
                    } else {
                        MenuRow(HkIcons.Restore, "Bring back", "Offer them again when adding") { run("${item.name} is back") { it.unarchive(id) } }
                    }
                    if (p.canDelete) MenuRow(HkIcons.Bin, "Delete", "Never used, so they can go for good") { confirmDelete = true }
                }
            }
        }
    }
    if (merging && p != null) {
        val options = people.people().filter { it.id != id }.map { PickerOption(it.id, it.name, leading = { PersonAvatar(it.name, it.id) }) }
        OptionPickerSheet(
            title = "Merge ${p.item.name} into",
            options = options,
            selected = null,
            onPick = { mergeInto = it; merging = false },
            onDismiss = { merging = false },
        )
    }
    val into = mergeInto
    if (into != null && p != null) {
        val intoName = people[into]?.name ?: "them"
        ConfirmDialog(
            title = "Merge into $intoName?",
            body = "Everything with ${p.item.name} moves to $intoName, and ${p.item.name} is archived. You can undo this right after.",
            confirm = "Merge",
            onConfirm = {
                mergeInto = null
                scope.launch {
                    val d = data ?: return@launch
                    try {
                        val log = d.merge(id, into)
                        messenger.show("Merged into $intoName") { d.undoMerge(log) }
                        onBack()
                    } catch (e: Exception) {
                        messenger.show(friendlyError(e, people), null)
                    }
                }
            },
            onDismiss = { mergeInto = null },
        )
    }
    if (confirmDelete && p != null) {
        ConfirmDialog(
            title = "Delete ${p.item.name}?",
            body = "Nothing has ever used this person, so they are removed for good.",
            confirm = "Delete",
            onConfirm = { confirmDelete = false; run("Deleted ${p.item.name}", after = onBack) { it.deleteUnused(id) } },
            onDismiss = { confirmDelete = false },
        )
    }
}

private val personFormSaver = Saver<PersonForm?, String>(save = { it?.encode() ?: "" }, restore = { PersonForm.decode(it) })

/** Adds a person ([id] null) or changes one: name, note, and what was owed before the app. */
@Composable
fun PersonEditScreen(id: Long?, data: ManageData?, onBack: () -> Unit, today: LocalDate = LocalDate.now()) {
    var form by rememberSaveable(stateSaver = personFormSaver) { mutableStateOf(if (id == null) PersonForm.forNew(today) else null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val messenger = LocalMessenger.current
    LaunchedEffect(id, data) {
        if (form != null || id == null || data == null) return@LaunchedEffect
        val page = data.person(id, 1).first()
        form = page?.let { PersonForm.of(it.item, it.opening, today) }
        if (page == null) problem = "This person is gone"
    }

    fun save() {
        val f = form ?: return
        val first = f.problems().firstOrNull()
        if (first != null) { problem = first.message; return }
        val d = data ?: run { problem = "Saving is not available here"; return }
        saving = true
        scope.launch {
            try {
                d.savePerson(f.toSave()!!)
                messenger.show(if (f.id == null) "Added ${f.name.trim()}" else "Changes saved", null)
                onBack()
            } catch (e: Exception) {
                problem = friendlyError(e, EntryChoices.EMPTY)
            } finally {
                saving = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(if (id == null) "New person" else "Edit person", onBack, actions = {
            TextButton(onClick = { save() }, enabled = !saving && form != null) { Text("Save") }
        })
        val f = form ?: return@Column
        fun set(next: PersonForm) { form = next; problem = null }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = LIST_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ProblemText(problem)
            OutlinedTextField(f.name, { set(f.copy(name = it)) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(f.note, { set(f.copy(note = it)) }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
            OpeningBalanceCard(
                title = "Before the app",
                explain = "Anything already owed between you when you started. Leave it as None if nothing was.",
                ways = "They owe me" to "I owe them",
                input = f.opening,
                onChange = { set(f.copy(opening = it)) },
                today = today,
            )
            Button(onClick = { save() }, enabled = !saving, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).align(Alignment.CenterHorizontally)) {
                Text(if (id == null) "Add person" else "Save changes")
            }
        }
    }
}
