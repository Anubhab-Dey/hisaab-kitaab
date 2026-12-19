package com.hisaabkitaab.ui.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.entry.BucketChoice
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.entry.EntryChoices
import com.hisaabkitaab.entry.TxnSummary
import com.hisaabkitaab.ui.components.AmountDisplay
import com.hisaabkitaab.ui.components.AmountText
import com.hisaabkitaab.ui.components.BucketTile
import com.hisaabkitaab.ui.components.CalculatorKeypad
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.components.PersonAvatar
import com.hisaabkitaab.ui.components.SectionHeader
import com.hisaabkitaab.ui.components.dateLabel
import com.hisaabkitaab.ui.components.rowAmountStyle
import com.hisaabkitaab.ui.icons.HkIcons
import java.time.LocalDate
import java.util.Locale

/** The tile for a bucket: a round letter for a person, a tinted icon for anything else. */
@Composable
fun BucketLeading(choice: BucketChoice?, size: Dp = 40.dp) {
    when {
        choice == null -> BucketTile(icon = "tag", colour = null, seed = 0, size = size)
        choice.kind == ChoiceKind.PERSON -> PersonAvatar(choice.name, choice.id, size = size)
        choice.kind == ChoiceKind.ACCOUNT -> BucketTile(icon = choice.accountType?.code, colour = choice.colour, seed = choice.id, size = size)
        else -> BucketTile(icon = choice.icon, colour = choice.colour, seed = choice.id, size = size)
    }
}

/** "category", "person"... as said in "Add “Chai” as a new category". */
fun kindNoun(kind: ChoiceKind): String = when (kind) {
    ChoiceKind.ACCOUNT -> "account"
    ChoiceKind.PERSON -> "person"
    ChoiceKind.SPENDING -> "category"
    ChoiceKind.INCOME -> "income category"
}

private fun kindHeading(kind: ChoiceKind): String = when (kind) {
    ChoiceKind.ACCOUNT -> "Your accounts"
    ChoiceKind.PERSON -> "People"
    ChoiceKind.SPENDING -> "Categories"
    ChoiceKind.INCOME -> "Income categories"
}

private fun matches(text: String, query: String): Boolean {
    val words = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
    val t = text.lowercase(Locale.ROOT)
    return words.all { it in t }
}

/**
 * Picks one account, category or person. Typing filters the list; a name that does not exist
 * yet can be added on the spot, so the first entry never needs a trip to settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BucketPickerSheet(
    title: String,
    choices: EntryChoices,
    kinds: Set<ChoiceKind>,
    selected: Long?,
    onPick: (Long) -> Unit,
    onCreate: (name: String, kind: ChoiceKind) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember(choices, kinds) { choices.pickable(kinds) }
    val shown = remember(all, query) { all.filter { matches(choices.label(it.id), query) } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(HkIcons.Search, contentDescription = null) },
                label = { Text(if (all.isEmpty()) "Name" else "Search or add") },
            )
            LazyColumn(Modifier.fillMaxWidth().selectableGroup().testTag("picker")) {
                val name = query.trim()
                if (name.isNotEmpty()) {
                    for (kind in ChoiceKind.entries.filter { it in kinds }) {
                        if (choices.findByName(name, setOf(kind)) == null) {
                            item(key = "new-$kind") {
                                ListRow(
                                    title = "Add “$name” as a new ${kindNoun(kind)}",
                                    leading = { Icon(HkIcons.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp)) },
                                    onClick = { onCreate(name, kind) },
                                )
                            }
                        }
                    }
                }
                var lastKind: ChoiceKind? = null
                for (c in shown) {
                    if (kinds.size > 1 && c.kind != lastKind) {
                        val k = c.kind
                        item(key = "h-$k") { SectionHeader(kindHeading(k), Modifier.padding(top = 8.dp, bottom = 2.dp)) }
                        lastKind = k
                    }
                    item(key = c.id) {
                        val isSelected = c.id == selected
                        ListRow(
                            title = choices.label(c.id),
                            leading = { BucketLeading(c) },
                            modifier = Modifier.selectable(isSelected, role = Role.RadioButton) { onPick(c.id) },
                            trailing = if (isSelected) {
                                { Icon(HkIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) }
                            } else null,
                        )
                    }
                }
                if (all.isEmpty() && name.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            "Nothing here yet. Type a name above to add the first one.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                } else if (shown.isEmpty() && name.isNotEmpty() && kinds.all { choices.findByName(name, setOf(it)) != null }) {
                    item(key = "none") { Text("Nothing matches “$name”.", modifier = Modifier.padding(vertical = 16.dp)) }
                }
            }
        }
    }
}

/** The account types offered when an account is added from a picker. The rest come with thread 7's account screen. */
val QUICK_ACCOUNT_TYPES = listOf(
    AccountType.BANK to "Bank",
    AccountType.CASH to "Cash",
    AccountType.CARD to "Card",
    AccountType.WALLET to "Wallet",
)

/** Asks what kind of account a new account is. Bank is chosen to start with. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewAccountDialog(name: String, onCreate: (AccountType) -> Unit, onDismiss: () -> Unit) {
    var type by rememberSaveable { mutableStateOf(AccountType.BANK) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New account “$name”") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("What kind of account is it?")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.selectableGroup()) {
                    QUICK_ACCOUNT_TYPES.forEach { (t, label) ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(label) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(type) }) { Text("Add account") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** One choice in a [MultiPickerSheet]. */
data class MultiItem(val id: Long, val title: String, val leading: (@Composable () -> Unit)? = null)

/** Picks any number of tags or people, with "add new" for a name that is not there yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiPickerSheet(
    title: String,
    noun: String,
    items: List<MultiItem>,
    selected: Set<Long>,
    onToggle: (Long) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(items, query) { items.filter { matches(it.title, query) } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
                Button(onClick = onDismiss) { Text("Done") }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(HkIcons.Search, contentDescription = null) },
                label = { Text("Search or add") },
            )
            LazyColumn(Modifier.fillMaxWidth().testTag("multi-picker")) {
                val name = query.trim()
                if (name.isNotEmpty() && items.none { it.title.equals(name, ignoreCase = true) }) {
                    item(key = "new") {
                        ListRow(
                            title = "Add “$name” as a new $noun",
                            leading = { Icon(HkIcons.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp)) },
                            onClick = { onCreate(name); query = "" },
                        )
                    }
                }
                items(shown, key = { it.id }) { item ->
                    val on = item.id in selected
                    ListRow(
                        title = item.title,
                        leading = item.leading,
                        modifier = Modifier.toggleable(on, role = Role.Checkbox) { onToggle(item.id) },
                        trailing = { Checkbox(checked = on, onCheckedChange = null) },
                    )
                }
                if (items.isEmpty() && name.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            "None yet. Type a name above to add one.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Picks a past transaction (to copy it, or as the purchase a refund belongs to). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TxnPickerSheet(
    title: String,
    items: List<TxnSummary>?,
    emptyText: String,
    onPick: (TxnSummary) -> Unit,
    onDismiss: () -> Unit,
    today: LocalDate = LocalDate.now(),
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(items, query) {
        items.orEmpty().filter { matches("${it.headline} ${it.what} ${it.via} ${it.size / 100}", query) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(HkIcons.Search, contentDescription = null) },
                label = { Text("Search") },
            )
            LazyColumn(Modifier.fillMaxWidth().testTag("txn-picker")) {
                items(shown, key = { it.id }) { t ->
                    ListRow(
                        title = t.headline,
                        subtitle = listOf(dateLabel(t.date, today), t.via).filter { it.isNotEmpty() }.joinToString(" · "),
                        trailing = { AmountText(t.size, style = rowAmountStyle()) },
                        onClick = { onPick(t) },
                    )
                }
                if (items != null && shown.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            if (query.isBlank()) emptyText else "Nothing matches “$query”.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Types one part's amount with the calculator. "Share what's left" clears it, so the part
 * takes its share of the rest.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PartAmountSheet(
    title: String,
    initial: String,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var text by rememberSaveable { mutableStateOf(initial) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 12.dp).testTag("part-amount"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            AmountDisplay(text)
            CalculatorKeypad(text, onTextChange = { text = it })
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { onDone("") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Share what's left") }
                Button(onClick = { onDone(text) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Done") }
            }
        }
    }
}

/** Asks for a name (a template's). */
@Composable
fun NameDialog(
    title: String,
    label: String,
    confirm: String,
    initial: String = "",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(label) })
        },
        confirmButton = { TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Asks before something is deleted for good. */
@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A trailing amount in a part row: typed amounts plain, shared ones marked as a share. */
@Composable
fun PartAmountLabel(typed: Boolean, amount: Long?) {
    if (amount == null) {
        Text("Amount", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyLarge)
    } else if (typed) {
        AmountText(amount, style = rowAmountStyle())
    } else {
        Column(horizontalAlignment = Alignment.End) {
            AmountText(amount, style = rowAmountStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("share", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
