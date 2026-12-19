package com.hisaabkitaab.ui.txns

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.Ledger
import com.hisaabkitaab.txns.DetailPart
import com.hisaabkitaab.txns.HistoryWords
import com.hisaabkitaab.txns.TxnData
import com.hisaabkitaab.txns.TxnDetail
import com.hisaabkitaab.txns.kindLabel
import com.hisaabkitaab.ui.components.AmountText
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.components.SectionHeader
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.components.rowAmountStyle
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.theme.HkTheme
import com.hisaabkitaab.ui.theme.LocalAmountFormat
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val LONG_DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)
private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)

/** What the detail screen can ask the shell to open. */
data class DetailActions(
    val onEdit: (Long) -> Unit = {},
    val onCopy: (Long) -> Unit = {},
    val onRefund: (Long) -> Unit = {},
    val onOpenTxn: (Long) -> Unit = {},
)

/** When a binned transaction goes for good. */
fun binEnds(deletedAt: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
    Instant.ofEpochMilli(deletedAt + Ledger.BIN_DAYS * 86_400_000L).atZone(zone).toLocalDate()

/**
 * One transaction: what it was, where the money came from and went, its tags, people, note,
 * receipts and refunds, and its edit history. Edit, copy, refund, undo and bin from here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TxnDetailScreen(
    txnId: Long,
    data: TxnData?,
    onBack: () -> Unit,
    actions: DetailActions,
) {
    val messenger = LocalMessenger.current
    val scope = rememberCoroutineScope()
    val flow = remember(data, txnId) { data?.detail(txnId) ?: flowOf(null) }
    val loaded by flow.collectAsState(initial = Unit)
    val detail = loaded as? TxnDetail
    val choices = rememberChoices(data)
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val money = LocalAmountFormat.current

    fun act(done: String, undo: (suspend () -> Unit)?, block: suspend (TxnData) -> Unit) {
        val d = data ?: return
        scope.launch {
            try {
                block(d)
                messenger.show(done, undo)
            } catch (e: Exception) {
                messenger.show(friendlyError(e, choices), null)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(
            title = detail?.let { kindLabel(it.kind) } ?: "Transaction",
            onBack = onBack,
        )
        if (loaded == Unit) return@Column
        if (detail == null) {
            EmptyState(HkIcons.Info, "This transaction is gone", "It was deleted for good, or the data was replaced by a restore.")
            return@Column
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            HkCard(container = MaterialTheme.colorScheme.primaryContainer, contentPadding = PaddingValues(20.dp)) {
                Text(
                    detail.headline,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.semantics { heading() },
                )
                AmountText(
                    detail.size,
                    style = MaterialTheme.typography.headlineMedium,
                    color = HkTheme.colors.heroText,
                    plusSign = detail.kind == TxnKind.INCOME || detail.kind == TxnKind.REFUND,
                    modifier = Modifier.padding(top = 6.dp),
                )
                val whenText = LONG_DATE.format(detail.date) + (detail.atTime?.let { " at " + TIME.format(it) } ?: "")
                Text(whenText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }

            if (detail.inBin) {
                HkCard(contentPadding = PaddingValues(16.dp)) {
                    Text("In the bin", style = MaterialTheme.typography.titleMedium, color = HkTheme.colors.youOwe)
                    Text(
                        "It does not count anywhere. It goes for good on ${LONG_DATE.format(binEnds(detail.deletedAt!!))} unless you bring it back.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { act("Brought back", { data?.moveToBin(listOf(txnId)) }) { it.restore(listOf(txnId)) } }) {
                            Text("Bring back")
                        }
                        OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete for good") }
                    }
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (detail.canEdit) {
                        ActionButton(HkIcons.Edit, "Edit", primary = true) { actions.onEdit(txnId) }
                        ActionButton(HkIcons.Copy, "Copy") { actions.onCopy(txnId) }
                    }
                    if (detail.kind == TxnKind.SPEND) {
                        ActionButton(HkIcons.Restore, "Record a refund") { actions.onRefund(txnId) }
                    }
                    if (detail.canUndo) {
                        ActionButton(HkIcons.Undo, "Undo last change") { act("Last change undone", null) { it.undoLast(listOf(txnId)) } }
                    }
                    ActionButton(HkIcons.Bin, "Move to bin") {
                        act("Moved to the bin", { data?.restore(listOf(txnId)) }) { it.moveToBin(listOf(txnId)) }
                    }
                }
                if (!detail.canEdit) {
                    Text(
                        "Opening balances and adjustments are changed from their account.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Parts("From", detail.from)
            Parts("To", detail.to)

            if (detail.tags.isNotEmpty() || detail.withPeople.isNotEmpty() || detail.note != null) {
                HkCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (detail.withPeople.isNotEmpty()) Fact("With", detail.withPeople.joinToString(", "))
                        if (detail.tags.isNotEmpty()) Fact("Tags", detail.tags.joinToString(", "))
                        detail.note?.let { Fact("Note", it) }
                    }
                }
            }

            if (detail.receipts.isNotEmpty()) {
                SectionHeader("Receipts")
                HkCard {
                    detail.receipts.forEach { r -> ListRow(title = r.fileName, leading = { Icon(HkIcons.Bills, null) }) }
                }
            }

            detail.refundOf?.let { p ->
                SectionHeader("Refund of")
                HkCard(contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                    TxnRow(p, onClick = { actions.onOpenTxn(p.id) }, trailingNote = LONG_DATE.format(p.date))
                }
            }
            if (detail.refunds.isNotEmpty()) {
                SectionHeader("Refunds")
                HkCard(contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                    detail.refunds.forEach { r -> TxnRow(r, onClick = { actions.onOpenTxn(r.id) }, trailingNote = LONG_DATE.format(r.date)) }
                }
            }

            if (detail.history.isNotEmpty()) {
                SectionHeader("History")
                val words = remember(detail, money) {
                    HistoryWords(
                        bucketName = { detail.bucketNames[it] ?: "Something deleted" },
                        tagName = { detail.tagNames[it] ?: "a deleted tag" },
                        money = money::format,
                    ).describe(detail.history)
                }
                HkCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        words.forEach { h ->
                            Column(Modifier.semantics(mergeDescendants = true) {}) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(h.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                    Text(
                                        WHEN.format(Instant.ofEpochMilli(h.at).atZone(ZoneId.systemDefault())),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                h.changes.forEach {
                                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete for good?") },
            text = { Text("This transaction and its history are removed for good. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    act("Deleted for good", null) { it.deleteForever(listOf(txnId)) }
                    onBack()
                }) { Text("Delete for good") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, primary: Boolean = false, onClick: () -> Unit) {
    val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
        Text(label)
    }
    if (primary) Button(onClick = onClick, content = content) else OutlinedButton(onClick = onClick, content = content)
}

@Composable
private fun Parts(title: String, parts: List<DetailPart>) {
    if (parts.isEmpty()) return
    SectionHeader(title)
    HkCard {
        parts.forEach { p ->
            val extra = listOfNotNull(p.note, p.tags.takeIf { it.isNotEmpty() }?.joinToString(", "))
            ListRow(
                title = p.name,
                subtitle = extra.joinToString(" · ").ifEmpty { null },
                leading = { RowTileView(p.tile) },
                trailing = { AmountText(p.amount, style = rowAmountStyle()) },
            )
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

