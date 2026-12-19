package com.hisaabkitaab.ui.txns

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.txns.TxnData
import com.hisaabkitaab.txns.TxnListItem
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.icons.HkIcons
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale

private val GOES = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/**
 * The bin: transactions moved there in the last 30 days, most recent first. They count nowhere
 * until brought back. Long press to choose several; bring them back or delete them for good.
 */
@Composable
fun BinScreen(data: TxnData?, onBack: () -> Unit, onOpenTxn: (Long) -> Unit) {
    val messenger = LocalMessenger.current
    val scope = rememberCoroutineScope()
    val flow = remember(data) { data?.bin() ?: flowOf(emptyList()) }
    val loaded by flow.collectAsState(initial = null)
    val items = loaded.orEmpty()
    val choices = rememberChoices(data)
    var chosen by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = chosen.isNotEmpty()) { chosen = emptyList() }
    LaunchedEffect(items) { chosen = chosen.filter { id -> items.any { it.id == id } } }

    fun act(done: String, undo: (suspend (List<Long>) -> Unit)?, block: suspend (TxnData, List<Long>) -> Unit) {
        val d = data ?: return
        val ids = chosen
        scope.launch {
            try {
                block(d, ids)
                chosen = emptyList()
                messenger.show(done.replace("#", countWords(ids.size)), undo?.let { u -> { u(ids) } })
            } catch (e: Exception) {
                messenger.show(friendlyError(e, choices), null)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(if (chosen.isEmpty()) "Bin" else "${chosen.size} chosen", onBack = {
            if (chosen.isEmpty()) onBack() else chosen = emptyList()
        }) {
            if (chosen.isNotEmpty() && chosen.size < items.size) {
                TextButton(onClick = { chosen = items.map { it.id } }) { Text("Choose all") }
            }
        }
        if (loaded == null) return@Column
        if (items.isEmpty()) {
            EmptyState(
                icon = HkIcons.Bin,
                title = "The bin is empty",
                body = "Transactions you delete wait here for 30 days, so you can bring them back.",
            )
            return@Column
        }
        if (chosen.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { act("Brought back #", { d -> data?.moveToBin(d) }) { d, ids -> d.restore(ids) } }) {
                    Text("Bring back")
                }
                OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete for good") }
            }
        } else {
            Text(
                "These count nowhere. Each goes for good 30 days after it was deleted. Long press to choose several.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            items(items, key = { it.id }) { item: TxnListItem ->
                TxnRow(
                    item = item,
                    onClick = {
                        if (chosen.isEmpty()) onOpenTxn(item.id)
                        else chosen = if (item.id in chosen) chosen - item.id else chosen + item.id
                    },
                    selected = item.id in chosen,
                    selecting = chosen.isNotEmpty(),
                    onLongClick = { if (item.id !in chosen) chosen = chosen + item.id },
                    trailingNote = item.deletedAt?.let { "${GOES.format(item.date)} · goes for good ${GOES.format(binEnds(it))}" },
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${countWords(chosen.size)} for good?") },
            text = { Text("They and their history are removed for good. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    act("Deleted # for good", null) { d, ids -> d.deleteForever(ids) }
                }) { Text("Delete for good") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep them") } },
        )
    }
}
