package com.hisaabkitaab.ui.manage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import com.hisaabkitaab.entry.EntryChoices
import com.hisaabkitaab.manage.AccountForm
import com.hisaabkitaab.manage.AccountItem
import com.hisaabkitaab.manage.AccountKind
import com.hisaabkitaab.manage.AccountPage
import com.hisaabkitaab.manage.AccountsOverview
import com.hisaabkitaab.manage.ManageData
import com.hisaabkitaab.money.Calculator
import com.hisaabkitaab.ui.components.AmountDisplay
import com.hisaabkitaab.ui.components.AmountText
import com.hisaabkitaab.ui.components.BucketTile
import com.hisaabkitaab.ui.components.CalculatorKeypad
import com.hisaabkitaab.ui.components.DateChip
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.components.MenuRow
import com.hisaabkitaab.ui.components.SectionHeader
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.components.dateLabel
import com.hisaabkitaab.ui.components.rowAmountStyle
import com.hisaabkitaab.ui.entry.ConfirmDialog
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.lock.LocalLock
import com.hisaabkitaab.ui.lock.PrivateToggleButton
import com.hisaabkitaab.ui.lock.ShowPrivateSheet
import com.hisaabkitaab.ui.nav.Route
import com.hisaabkitaab.ui.theme.LocalAmountFormat
import com.hisaabkitaab.ui.txns.LocalMessenger
import com.hisaabkitaab.ui.txns.friendlyError
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun AccountTile(item: AccountItem, size: androidx.compose.ui.unit.Dp = 40.dp) =
    BucketTile(icon = item.kind.icon, colour = null, seed = item.id, size = size)

/** More › Accounts: every account by type with its balance, the net worth, and archived ones apart. */
@Composable
fun AccountsScreen(data: ManageData?, onBack: () -> Unit, onOpen: (Route) -> Unit) {
    val flow = remember(data) { data?.accounts() ?: flowOf(AccountsOverview(emptyList(), emptyList())) }
    val overview by flow.collectAsState(initial = null)
    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar("Accounts", onBack, actions = {
            PrivateToggleButton()
            if (data != null) IconButton(onClick = { onOpen(Route.AccountEdit(null)) }) { Icon(HkIcons.Add, contentDescription = "Add account") }
        })
        val o = overview ?: return@Column
        if (o.isEmpty) {
            EmptyState(
                icon = HkIcons.Card,
                title = "No accounts yet",
                body = "Add your bank accounts, cash, cards and wallets, with what each held before you started. Accounts you add while recording a transaction show up here too.",
            )
            if (data != null) {
                Button(onClick = { onOpen(Route.AccountEdit(null)) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Add an account") }
            }
            return@Column
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = LIST_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (o.groups.isNotEmpty()) HeroAmount("Net worth", o.netWorth)
            o.groups.forEach { g ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader(g.kind.plural, trailing = {
                        if (g.items.size > 1) AmountText(g.total, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    })
                    HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        g.items.forEach { AccountRow(it) { onOpen(Route.Account(it.id)) } }
                    }
                }
            }
            ArchivedSection(o.archived.size) {
                HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    o.archived.forEach { AccountRow(it) { onOpen(Route.Account(it.id)) } }
                }
            }
            TextButton(onClick = { onOpen(Route.AccountEdit(null)) }) {
                Icon(HkIcons.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Add an account")
            }
        }
    }
}

@Composable
private fun AccountRow(item: AccountItem, onClick: () -> Unit) {
    ListRow(
        title = item.name,
        subtitle = item.subtitle,
        leading = { AccountTile(item) },
        trailing = { AmountText(item.balance, style = rowAmountStyle()) },
        onClick = onClick,
    )
}

/** One account: its balance, opening balance, last check, history with the balance after each, and its actions. */
@Composable
fun AccountScreen(
    id: Long,
    data: ManageData?,
    onBack: () -> Unit,
    onOpen: (Route) -> Unit,
    today: LocalDate = LocalDate.now(),
) {
    var limit by rememberSaveable { mutableIntStateOf(HISTORY_PAGE) }
    val flow = remember(data, id, limit) { data?.account(id, limit) ?: flowOf(null) }
    val page by flow.collectAsState(initial = null)
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(page) { if (page != null) loaded = true }
    var checking by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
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
                messenger.show(friendlyError(e, EntryChoices.EMPTY), null)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(p?.item?.name ?: "Account", onBack, actions = {
            if (p != null) IconButton(onClick = { onOpen(Route.AccountEdit(id)) }) { Icon(HkIcons.Edit, contentDescription = "Edit account") }
        })
        if (p == null) {
            if (loaded || data == null) EmptyState(HkIcons.Card, "This account is gone", "It was deleted, it is private and hidden now, or the data was restored from a backup.")
            return@Column
        }
        val item = p.item
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = LIST_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (item.balance < 0) {
                HeroAmount("You owe on this", -item.balance, leading = { AccountTile(item, 48.dp) })
            } else {
                HeroAmount("Balance", item.balance, leading = { AccountTile(item, 48.dp) })
            }
            val facts = listOfNotNull(
                item.subtitle,
                p.opening?.let { "Opening balance ${LocalAmountFormat.current.format(it.amount)} on ${dateLabel(it.onDate, today)}" },
                p.lastCheck?.let { "Last checked ${dateLabel(it.onDate, today)}" },
                item.note,
                if (item.archived) "Archived: kept in history and totals, but not offered when adding" else null,
            )
            Text(facts.joinToString("\n"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ActionRow {
                if (!item.archived) ActionButton("Check balance", Modifier.weight(1f), primary = true) { checking = true }
                ActionButton("All transactions", Modifier.weight(1f)) { onOpen(Route.TxnsOf(false, id)) }
            }
            HistoryCard(
                title = "History",
                rows = p.history,
                hasMore = p.hasMore,
                today = today,
                onOpenTxn = { onOpen(Route.TxnDetail(it)) },
                onMore = { limit += HISTORY_PAGE },
                empty = "Nothing has gone in or out yet.",
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader("Organise")
                HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    MenuRow(HkIcons.Edit, "Edit details", "Name, type, opening balance") { onOpen(Route.AccountEdit(id)) }
                    if (item.archived) {
                        MenuRow(HkIcons.Restore, "Bring back", "Offer it again when adding") {
                            run("${item.name} is back") { it.unarchive(id) }
                        }
                    } else {
                        MenuRow(HkIcons.Archive, "Archive", "Hide it when adding; history and totals stay") {
                            run("Archived ${item.name}", undo = { data?.unarchive(id) }) { it.archive(id) }
                        }
                    }
                    if (p.canDelete) {
                        MenuRow(HkIcons.Bin, "Delete", "Never used, so it can go for good") { confirmDelete = true }
                    }
                }
            }
        }
    }
    if (checking && p != null) {
        ReconcileSheet(p, data, today, onDismiss = { checking = false })
    }
    if (confirmDelete && p != null) {
        ConfirmDialog(
            title = "Delete ${p.item.name}?",
            body = "Nothing has ever used this account, so it is removed for good.",
            confirm = "Delete",
            onConfirm = { confirmDelete = false; run("Deleted ${p.item.name}", after = onBack) { it.deleteUnused(id) } },
            onDismiss = { confirmDelete = false },
        )
    }
}

/**
 * Checks the app's balance against what the account really holds on a day. If they differ, the
 * ledger adds an adjustment for the difference (never counted as spending or income).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReconcileSheet(page: AccountPage, data: ManageData?, today: LocalDate, onDismiss: () -> Unit) {
    val item = page.item
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val messenger = LocalMessenger.current
    val money = LocalAmountFormat.current
    var date by rememberSaveable { mutableStateOf(today) }
    var text by rememberSaveable { mutableStateOf("") }
    var owed by rememberSaveable { mutableStateOf(item.balance < 0 || item.kind.usuallyOwed) }
    var appBalance by remember { mutableStateOf<Long?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(date, data) {
        appBalance = try { data?.balanceAsOf(item.id, date) } catch (_: Exception) { null }
    }
    val typed = if (text.isEmpty()) null else Calculator.preview(text)?.let { if (owed) -it else it }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Check the balance", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(
                "Type what ${item.name} really had at the end of the day, from your bank app or statement. If it differs, an adjustment makes up the difference. It does not count as spending.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("On", style = MaterialTheme.typography.bodyMedium)
                DateChip(date, onDateChange = { date = it }, today = today)
            }
            appBalance?.let { Text("The app says ${money.format(it)}", style = MaterialTheme.typography.bodyLarge) }
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !owed, onClick = { owed = false }, label = { Text("It has") })
                FilterChip(selected = owed, onClick = { owed = true }, label = { Text("I owe on it") })
            }
            AmountDisplay(text)
            CalculatorKeypad(text, onTextChange = { text = it; problem = null })
            val app = appBalance
            if (typed != null && app != null) {
                val diff = typed - app
                Text(
                    if (diff == 0L) "It matches. Nothing to adjust." else "An adjustment of ${money.copy(plusSign = true).format(diff)} will be added.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            ProblemText(problem)
            Button(
                onClick = {
                    val real = typed ?: run { problem = "Type the real balance first"; return@Button }
                    val d = data ?: return@Button
                    scope.launch {
                        try {
                            val r = d.reconcile(item.id, date, real)
                            messenger.show(
                                if (r.difference == 0L) "Balance checked. It matches" else "Balance checked. Adjusted by ${money.copy(plusSign = true).format(r.difference)}",
                                null,
                            )
                            onDismiss()
                        } catch (e: Exception) {
                            problem = friendlyError(e, EntryChoices.EMPTY)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Save check") }
        }
    }
}

private val accountFormSaver = Saver<AccountForm?, String>(save = { it?.encode() ?: "" }, restore = { AccountForm.decode(it) })

/** Adds an account ([id] null) or changes one: name, type, last four digits, note, net worth, opening balance. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountEditScreen(id: Long?, data: ManageData?, onBack: () -> Unit, today: LocalDate = LocalDate.now()) {
    var form by rememberSaveable(stateSaver = accountFormSaver) { mutableStateOf(if (id == null) AccountForm.forNew(today) else null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val messenger = LocalMessenger.current
    LaunchedEffect(id, data) {
        if (form != null || id == null || data == null) return@LaunchedEffect
        val page = data.account(id, 1).first()
        form = page?.let { AccountForm.of(it.item, it.opening, today) }
        if (page == null) problem = "This account is gone"
    }

    fun save() {
        val f = form ?: return
        val first = f.problems().firstOrNull()
        if (first != null) { problem = first.message; return }
        val d = data ?: run { problem = "Saving is not available here"; return }
        saving = true
        scope.launch {
            try {
                d.saveAccount(f.toSave()!!)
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
        SubScreenTopBar(if (id == null) "New account" else "Edit account", onBack, actions = {
            TextButton(onClick = { save() }, enabled = !saving && form != null) { Text("Save") }
        })
        val f = form ?: return@Column
        fun set(next: AccountForm) { form = next; problem = null }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = LIST_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ProblemText(problem)
            OutlinedTextField(
                value = f.name, onValueChange = { set(f.copy(name = it)) }, label = { Text("Name") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader("Type")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.selectableGroup()) {
                    AccountKind.entries.forEach { k ->
                        FilterChip(selected = f.type == k.type, onClick = { set(f.withType(k.type)) }, label = { Text(k.label) })
                    }
                }
            }
            if (f.kind.hasLast4) {
                OutlinedTextField(
                    value = f.last4, onValueChange = { t -> set(f.copy(last4 = t.filter(Char::isDigit).take(4))) },
                    label = { Text("Last four digits (optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = f.note, onValueChange = { set(f.copy(note = it)) }, label = { Text("Note (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )
            HkCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                ListRow(
                    title = "Count in net worth",
                    subtitle = "Turn off for money that is not really yours to spend, like a deposit kept for someone",
                    trailing = { Switch(checked = f.inNetWorth, onCheckedChange = null) },
                    onClick = { set(f.copy(inNetWorth = !f.inNetWorth)) },
                )
                PrivateRow(f.isPrivate, onChange = { set(f.copy(isPrivate = it)) }, onProblem = { problem = it })
            }
            OpeningBalanceCard(
                title = "Opening balance",
                explain = "What it held before you started using the app. Leave it as None to start from zero.",
                ways = "It has this" to "I owe this",
                input = f.opening,
                onChange = { set(f.copy(opening = it)) },
                today = today,
            )
            Button(onClick = { save() }, enabled = !saving, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(if (id == null) "Add account" else "Save changes")
            }
        }
    }
}

/**
 * "Private": hidden from Home, lists, search and totals until private accounts are shown. Needs a
 * PIN. Turning it on while private accounts are hidden first asks for the PIN or fingerprint and
 * shows them, so the account does not vanish the moment it is saved (and making an account
 * private can never be a way round the PIN). Decision 0012.
 */
@Composable
private fun PrivateRow(isPrivate: Boolean, onChange: (Boolean) -> Unit, onProblem: (String) -> Unit) {
    val lock = LocalLock.current ?: return
    val settings by lock.settings.collectAsState(initial = null)
    val shown by lock.privateShown.collectAsState(initial = false)
    var asking by remember { mutableStateOf(false) }
    ListRow(
        title = "Private",
        subtitle = if (settings?.hasPin == true) "Hidden from Home, lists and totals until you show private accounts"
        else "Set a PIN in More › App lock first",
        trailing = { Switch(checked = isPrivate, onCheckedChange = null) },
        onClick = {
            when {
                isPrivate -> onChange(false)
                settings?.hasPin != true -> onProblem("Set a PIN in More › App lock before making an account private")
                shown -> onChange(true)
                else -> asking = true
            }
        },
    )
    if (asking) {
        ShowPrivateSheet(onDone = { asking = false; onChange(true) }, onDismiss = { asking = false })
    }
}
