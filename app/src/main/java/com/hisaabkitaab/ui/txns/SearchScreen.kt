package com.hisaabkitaab.ui.txns

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.txns.TxnData
import com.hisaabkitaab.txns.TxnFilter
import com.hisaabkitaab.txns.matchingNames
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.icons.HkIcons
import kotlinx.coroutines.delay

/**
 * Search everywhere: words are looked for in titles, notes, categories, accounts, people, tags
 * and amounts, and accounts, categories, people and tags whose names match are offered as
 * one-tap filters. The same filters as the Transactions tab narrow it further.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    data: TxnData?,
    calendar: CalendarPrefs,
    onBack: () -> Unit,
    onOpenTxn: (Long) -> Unit,
) {
    var filterText by rememberSaveable { mutableStateOf("") }
    val filter = TxnFilter.decode(filterText)
    var typed by rememberSaveable { mutableStateOf(filter.text) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // Search a moment after typing stops, not on every letter.
    LaunchedEffect(typed) {
        if (typed != filter.text) {
            delay(250)
            filterText = filter.copy(text = typed).encode()
        }
    }
    val choices = rememberChoices(data)
    val names = remember(choices, typed) { matchingNames(choices, typed) }
    val tags = remember(choices, typed) {
        val t = typed.trim().lowercase()
        if (t.isEmpty()) emptyList() else choices.pickableTags().filter { it.name.lowercase().contains(t) }.take(6)
    }

    TxnBrowser(
        data = data,
        filter = filter,
        onFilterChange = { filterText = it.encode(); typed = it.text },
        calendar = calendar,
        onOpenTxn = onOpenTxn,
        showList = filter.text.isNotBlank() || !filter.isEmpty,
        topBar = {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(HkIcons.Back, contentDescription = "Back") }
                TextField(
                    value = typed,
                    onValueChange = { typed = it },
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    placeholder = { Text("Search everything") },
                    singleLine = true,
                    leadingIcon = { Icon(HkIcons.Search, contentDescription = null) },
                    trailingIcon = if (typed.isNotEmpty()) {
                        { IconButton(onClick = { typed = "" }) { Icon(HkIcons.Close, contentDescription = "Clear search") } }
                    } else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    shape = MaterialTheme.shapes.medium,
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
            }
        },
        above = {
            if (names.isNotEmpty() || tags.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Show everything for",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { heading() },
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        names.forEach { b ->
                            val (icon, word) = when (b.kind) {
                                ChoiceKind.ACCOUNT -> HkIcons.Card to "account"
                                ChoiceKind.PERSON -> HkIcons.Person to "person"
                                else -> HkIcons.Shopping to "category"
                            }
                            AssistChip(
                                onClick = {
                                    val next = when (b.kind) {
                                        ChoiceKind.ACCOUNT -> filter.copy(accounts = filter.accounts + b.id)
                                        ChoiceKind.PERSON -> filter.copy(people = filter.people + b.id)
                                        else -> filter.copy(categories = filter.categories + b.id)
                                    }.copy(text = "")
                                    filterText = next.encode(); typed = ""
                                },
                                label = { Text(choices.label(b.id)) },
                                leadingIcon = { Icon(icon, contentDescription = word, modifier = Modifier.size(18.dp)) },
                            )
                        }
                        tags.forEach { t ->
                            AssistChip(
                                onClick = { val next = filter.copy(tags = filter.tags + t.id, text = ""); filterText = next.encode(); typed = "" },
                                label = { Text(t.name) },
                                leadingIcon = { Icon(HkIcons.Tag, contentDescription = "tag", modifier = Modifier.size(18.dp)) },
                            )
                        }
                    }
                }
            }
            if (filter.text.isBlank() && filter.isEmpty && typed.isBlank()) {
                EmptyState(
                    icon = HkIcons.Search,
                    title = "Find any transaction",
                    body = "Type a word or an amount. Titles, notes, categories, accounts, people and tags are all searched. Put words in quotes to keep them together.",
                )
            }
        },
        whenEmpty = {},
    )
}

