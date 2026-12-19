package com.hisaabkitaab.ui.care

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.backup.BackupCounts
import com.hisaabkitaab.backup.BackupException
import com.hisaabkitaab.backup.BackupManifest
import com.hisaabkitaab.backup.DataCare
import com.hisaabkitaab.backup.RestoreException
import com.hisaabkitaab.backup.RestorePreview
import com.hisaabkitaab.ui.components.AmountText
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.entry.ConfirmDialog
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.nav.Route
import com.hisaabkitaab.ui.theme.HkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val whenMade = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)

/** "19 Dec 2026, 10:30 AM" in the phone's time zone. */
fun backupTime(createdAt: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    whenMade.format(Instant.ofEpochMilli(createdAt).atZone(zone))

private fun plural(n: Long, one: String, many: String = one + "s") = "$n ${if (n == 1L) one else many}"

/** "120 transactions, 4 accounts, 3 people, 2 receipts". */
fun countsLine(c: BackupCounts): String = listOf(
    plural(c.transactions, "transaction"),
    plural(c.accounts, "account"),
    plural(c.people, "person", "people"),
    plural(c.receipts, "receipt"),
).joinToString(", ")

@Composable
private fun Page(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(title, onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) { content() }
    }
}

@Composable
private fun Explain(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
}

/** A card that says how something went. Read out by TalkBack when it appears. */
@Composable
private fun OutcomeCard(title: String, body: String?, hero: Boolean = true, extra: @Composable () -> Unit = {}) {
    HkCard(
        container = if (hero) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = if (hero) HkTheme.colors.heroText else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        if (body != null) {
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = if (hero) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        extra()
    }
}

@Composable
private fun Working(text: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CircularProgressIndicator()
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

// --- Back up --------------------------------------------------------------------------------

private sealed interface BackupState {
    data object Idle : BackupState
    data object Working : BackupState
    data class Done(val manifest: BackupManifest) : BackupState
    data class Failed(val message: String) : BackupState
}

/**
 * Back up to a file: everything in one .hkbackup file, saved wherever the user picks. The app
 * never sends it anywhere by itself.
 */
@Composable
fun BackupScreen(care: DataCare?, onBack: () -> Unit) {
    var state by remember { mutableStateOf<BackupState>(BackupState.Idle) }
    val scope = rememberCoroutineScope()
    val save = LocalDocumentFiles.current.rememberSave { target ->
        if (target == null || care == null) return@rememberSave
        state = BackupState.Working
        scope.launch {
            state = try {
                // Not stopped by leaving the screen, so the file is never left half-written.
                val manifest = withContext(Dispatchers.IO + NonCancellable) { target.open().use { care.backup(it) } }
                BackupState.Done(manifest)
            } catch (e: Exception) {
                withContext(Dispatchers.IO + NonCancellable) { target.delete() }
                BackupState.Failed(
                    if (e is BackupException) e.message.orEmpty()
                    else "The backup could not be saved there, so nothing was kept. ${e.message.orEmpty()}".trim(),
                )
            }
        }
    }
    Page("Back up to a file", onBack) {
        Explain(
            "One file holds everything: transactions, accounts, categories, people, receipts, your settings and your Home layout. " +
                "Save it somewhere safe, like Google Drive or a computer. The app never sends it anywhere by itself.",
        )
        Explain("The file is not locked with a password yet, so keep it where only you can open it. Password-protected backups come in a later version.")
        when (val s = state) {
            BackupState.Working -> Working("Backing up…")
            is BackupState.Done -> OutcomeCard("Backup saved", "${backupTime(s.manifest.createdAt)}. ${countsLine(s.manifest.counts)}.")
            is BackupState.Failed -> OutcomeCard("No backup was made", s.message, hero = false)
            BackupState.Idle -> Unit
        }
        if (state != BackupState.Working) {
            Button(
                onClick = { care?.let { save(it.suggestedFileName()) } },
                enabled = care != null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(HkIcons.Backup, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text(if (state is BackupState.Done) "Back up again" else "Choose where to save")
            }
        }
    }
}

// --- Restore --------------------------------------------------------------------------------

private sealed interface RestoreState {
    data object Idle : RestoreState
    data object Reading : RestoreState
    data class Preview(val preview: RestorePreview) : RestoreState
    data object Restoring : RestoreState
    data class Restored(val manifest: BackupManifest) : RestoreState
    data object Undoing : RestoreState
    data object Undone : RestoreState
    data class Failed(val message: String) : RestoreState
}

/**
 * Restore from a file: pick a backup, see what it holds beside what the phone holds now, then
 * restore. Every check runs before anything is replaced; the data from before is kept until the
 * app next starts, so Undo can put it back.
 */
@Composable
fun RestoreScreen(care: DataCare?, onBack: () -> Unit, onReplaced: () -> Unit) {
    var state by remember { mutableStateOf<RestoreState>(RestoreState.Idle) }
    val scope = rememberCoroutineScope()
    fun failure(e: Exception): String =
        if (e is RestoreException) e.problem.message else "The file could not be read. ${e.message.orEmpty()}".trim()

    val open = LocalDocumentFiles.current.rememberOpen { source ->
        if (source == null || care == null) return@rememberOpen
        state = RestoreState.Reading
        scope.launch {
            state = try {
                RestoreState.Preview(withContext(Dispatchers.IO) { source.open().use { care.preview(it) } })
            } catch (e: Exception) {
                RestoreState.Failed(failure(e))
            }
        }
    }

    fun restore() {
        val c = care ?: return
        val manifest = (state as? RestoreState.Preview)?.preview?.manifest ?: return
        state = RestoreState.Restoring
        scope.launch {
            state = try {
                c.restorePreviewed()
                onReplaced()
                RestoreState.Restored(manifest)
            } catch (e: Exception) {
                RestoreState.Failed(failure(e))
            }
        }
    }

    fun undo() {
        val c = care ?: return
        state = RestoreState.Undoing
        scope.launch {
            state = try {
                if (c.undoRestore()) {
                    onReplaced()
                    RestoreState.Undone
                } else {
                    RestoreState.Failed("The data from before is no longer kept, so the restore stays.")
                }
            } catch (e: Exception) {
                RestoreState.Failed(failure(e))
            }
        }
    }

    fun cancel() {
        state = RestoreState.Idle
        scope.launch { care?.discardPreviewed() }
    }

    Page("Restore from a file", onBack) {
        when (val s = state) {
            RestoreState.Idle, is RestoreState.Failed -> {
                Explain(
                    "Restoring replaces everything on this phone with what the backup holds. You see what is in the file first, " +
                        "and nothing changes until you say so. The data on the phone now is kept until the app next starts, so you can undo straight after.",
                )
                if (s is RestoreState.Failed) OutcomeCard("Not restored", s.message + " Nothing on this phone was changed.", hero = false)
                Button(onClick = open, enabled = care != null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(HkIcons.Restore, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text(if (s is RestoreState.Failed) "Choose another file" else "Choose a backup file")
                }
            }
            RestoreState.Reading -> Working("Reading the backup…")
            is RestoreState.Preview -> {
                PreviewCard(s.preview)
                Explain("Restoring replaces everything shown under On this phone. You can undo it until the app next starts.")
                Button(onClick = ::restore, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Restore this backup") }
                OutlinedButton(onClick = ::cancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Cancel") }
            }
            RestoreState.Restoring -> Working("Checking and restoring…")
            is RestoreState.Restored -> {
                OutcomeCard("Restored", "Everything now matches the backup from ${backupTime(s.manifest.createdAt)}.") {
                    if (care?.canUndoRestore == true) {
                        TextButton(onClick = ::undo, modifier = Modifier.padding(top = 4.dp)) { Text("Undo restore") }
                    }
                }
            }
            RestoreState.Undoing -> Working("Putting back what was there before…")
            RestoreState.Undone -> {
                OutcomeCard("Restore undone", "The data from before the restore is back.")
            }
        }
    }
}

@Composable
private fun PreviewCard(p: RestorePreview) {
    val m = p.manifest
    HkCard(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
        Text("Backup from ${backupTime(m.createdAt)}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text(
            "Made by Hisaab Kitaab ${m.appVersionName}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
        )
        CompareRow("", "In the backup", "On this phone", header = true)
        CompareRow("Transactions", m.counts.transactions.toString(), p.onPhoneNow.transactions.toString())
        CompareRow("Accounts", m.counts.accounts.toString(), p.onPhoneNow.accounts.toString())
        CompareRow("People", m.counts.people.toString(), p.onPhoneNow.people.toString())
        CompareRow("Receipts", m.counts.receipts.toString(), p.onPhoneNow.receipts.toString())
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("All accounts together in the backup", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            AmountText(m.accountsTotal, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
        }
        if (m.counts.transactions < p.onPhoneNow.transactions) {
            Text(
                "This backup has fewer transactions than this phone has now. Check it is the one you mean.",
                style = MaterialTheme.typography.bodyMedium,
                color = HkTheme.colors.youOwe,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun CompareRow(label: String, backup: String, phone: String, header: Boolean = false) {
    val style = if (header) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyLarge
    val ink = if (header) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).then(
            if (header) Modifier else Modifier.semantics(mergeDescendants = true) {},
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = style, color = ink, modifier = Modifier.weight(1.2f))
        Text(
            backup, style = style, color = ink, modifier = Modifier.weight(1f)
                .then(if (header) Modifier else Modifier.semantics { contentDescription = "$backup in the backup" }),
        )
        Text(
            phone, style = style, color = ink, modifier = Modifier.weight(1f)
                .then(if (header) Modifier else Modifier.semantics { contentDescription = "$phone on this phone" }),
        )
    }
}

// --- Delete everything ----------------------------------------------------------------------

/**
 * Delete everything: every transaction, account, category, person, receipt and setting, and
 * any copy kept from a restore. Asks once more, and offers a backup first. Cannot be undone.
 */
@Composable
fun DeleteEverythingScreen(care: DataCare?, onBack: () -> Unit, onOpen: (Route) -> Unit, onDeleted: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Page("Delete everything", onBack) {
        Explain(
            "This deletes every transaction, account, category, person, receipt and setting on this phone, and the copy kept from the last restore. " +
                "The app starts again empty. It cannot be undone.",
        )
        Explain("Backups you saved before are files of their own and are not touched. If you might want this data again, back it up first.")
        OutlinedButton(onClick = { onOpen(Route.Backup) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(HkIcons.Backup, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text("Back up first")
        }
        problem?.let { OutcomeCard("Nothing was deleted", it, hero = false) }
        if (working) {
            Working("Deleting…")
        } else {
            Button(onClick = { asking = true }, enabled = care != null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Delete everything")
            }
        }
    }
    if (asking) {
        ConfirmDialog(
            title = "Delete everything?",
            body = "Every transaction, account, person, receipt and setting on this phone goes, for good.",
            confirm = "Delete everything",
            onConfirm = {
                asking = false
                val c = care ?: return@ConfirmDialog
                working = true
                scope.launch {
                    try {
                        c.deleteEverything()
                        onDeleted()
                    } catch (e: Exception) {
                        problem = e.message ?: "Something went wrong."
                    } finally {
                        working = false
                    }
                }
            },
            onDismiss = { asking = false },
        )
    }
}
