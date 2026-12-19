package com.hisaabkitaab.ui.manage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.manage.HistoryRow
import com.hisaabkitaab.manage.OpeningInput
import com.hisaabkitaab.money.AmountSpeech
import com.hisaabkitaab.money.Calculator
import com.hisaabkitaab.ui.components.AmountDisplay
import com.hisaabkitaab.ui.components.AmountText
import com.hisaabkitaab.ui.components.AmountTone
import com.hisaabkitaab.ui.components.CalculatorKeypad
import com.hisaabkitaab.ui.components.DateChip
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.theme.LocalAmountFormat
import com.hisaabkitaab.ui.components.SectionHeader
import com.hisaabkitaab.ui.components.rowAmountStyle
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.theme.HkTheme
import com.hisaabkitaab.ui.txns.RowTileView
import com.hisaabkitaab.ui.txns.dayHeader
import java.time.LocalDate

/** Room under a list for the bottom edge of the phone. */
internal val LIST_BOTTOM = 32.dp

/** How many history rows a page shows before "Show more". */
internal const val HISTORY_PAGE = 100

/** A refusal or a form problem, in amber (never red), read out by TalkBack as it appears. */
@Composable
fun ProblemText(text: String?, modifier: Modifier = Modifier) {
    if (text == null) return
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = HkTheme.colors.youOwe,
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive },
    )
}

/** Types one amount with the calculator: a balance, a real balance to check against. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmountSheet(title: String, initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit, note: String? = null) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var text by rememberSaveable { mutableStateOf(initial) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 12.dp).testTag("amount-sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            if (note != null) {
                Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AmountDisplay(text)
            CalculatorKeypad(text, onTextChange = { text = it })
            Button(
                onClick = { onDone(text) },
                enabled = text.isEmpty() || Calculator.preview(text) != null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Done") }
        }
    }
}

/**
 * The opening balance on an account or person form: which way it goes, how much (on the
 * calculator), and the day it was true. [ways] names the two directions, the plain one first
 * ("I have it", "I owe it").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OpeningBalanceCard(
    title: String,
    explain: String,
    ways: Pair<String, String>,
    input: OpeningInput,
    onChange: (OpeningInput) -> Unit,
    today: LocalDate,
) {
    var typing by rememberSaveable { mutableStateOf(false) }
    // The calculator sheet replaces the keyboard: put the keyboard away so it can't cover the keys.
    val focus = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionHeader(title)
        HkCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(explain, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !input.owed, onClick = { onChange(input.copy(owed = false)) }, label = { Text(ways.first) })
                    FilterChip(selected = input.owed, onClick = { onChange(input.copy(owed = true)) }, label = { Text(ways.second) })
                }
                val paise = Calculator.preview(input.text)
                val spoken = if (input.text.isBlank()) "Opening amount, none" else "Opening amount, " + (paise?.let(AmountSpeech::spoken) ?: input.text)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { focus.clearFocus(); typing = true }
                        .semantics(mergeDescendants = true) { contentDescription = spoken },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Amount", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (input.text.isBlank()) {
                        Text("None", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                    } else {
                        Text(
                            paise?.let { LocalAmountFormat.current.format(it) } ?: input.text,
                            style = rowAmountStyle(),
                        )
                    }
                }
                FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("As of", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.align(Alignment.CenterVertically))
                    DateChip(input.date, onDateChange = { onChange(input.copy(date = it)) }, today = today)
                }
            }
        }
    }
    if (typing) {
        AmountSheet(
            title = title,
            initial = input.text,
            onDone = { onChange(input.copy(text = it)); typing = false },
            onDismiss = { typing = false },
        )
    }
}

/**
 * One row of an account's or person's history: the transaction, the day, what it did here
 * ([HistoryRow.change], signed), and the balance after it.
 */
@Composable
fun HistoryRowView(row: HistoryRow, today: LocalDate, onClick: () -> Unit, changeTone: (Long) -> AmountTone = { AmountTone.NEUTRAL }) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RowTileView(row.item.tile)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(row.item.summary.headline, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
            val detail = listOf(dayHeader(row.item.date, today), row.item.detailLine).filter { it.isNotEmpty() }.joinToString(" · ")
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            AmountText(row.change, style = rowAmountStyle(), plusSign = true, tone = changeTone(row.change))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("then", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AmountText(
                    row.balanceAfter,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    spokenSuffix = "balance after",
                )
            }
        }
    }
}

/** A history list in a card, newest first, with "Show more" when there is more. */
@Composable
fun HistoryCard(
    title: String,
    rows: List<HistoryRow>,
    hasMore: Boolean,
    today: LocalDate,
    onOpenTxn: (Long) -> Unit,
    onMore: () -> Unit,
    empty: String,
    changeTone: (Long) -> AmountTone = { AmountTone.NEUTRAL },
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionHeader(title)
        HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            if (rows.isEmpty()) {
                Text(
                    empty,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 14.dp, horizontal = 4.dp),
                )
            }
            rows.forEach { r -> HistoryRowView(r, today, onClick = { onOpenTxn(r.item.id) }, changeTone = changeTone) }
            if (hasMore) {
                TextButton(onClick = onMore, modifier = Modifier.fillMaxWidth()) { Text("Show more") }
            }
        }
    }
}

/** A big figure at the top of a page: a line saying what it is, then the amount. */
@Composable
fun HeroAmount(label: String, paise: Long, tone: AmountTone = AmountTone.NEUTRAL, spokenSuffix: String? = null, leading: (@Composable () -> Unit)? = null) {
    HkCard(container = MaterialTheme.colorScheme.primaryContainer, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            leading?.invoke()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                AmountText(
                    paise,
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    tone = tone,
                    color = if (tone == AmountTone.NEUTRAL) HkTheme.colors.heroText else androidx.compose.ui.graphics.Color.Unspecified,
                    spokenSuffix = spokenSuffix,
                )
            }
        }
    }
}

/** A row of plain buttons under a page's hero card. */
@Composable
fun ActionRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
fun ActionButton(text: String, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    if (primary) {
        Button(onClick = onClick, modifier = modifier.heightIn(min = 48.dp)) { Text(text) }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = 48.dp)) { Text(text) }
    }
}

/** A collapsed "Archived (3)" section that opens to show what was hidden. */
@Composable
fun ArchivedSection(count: Int, content: @Composable () -> Unit) {
    if (count == 0) return
    var open by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = { open = !open }) {
            Icon(HkIcons.Archive, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(if (open) "Hide archived ($count)" else "Show archived ($count)")
        }
        if (open) content()
    }
}
