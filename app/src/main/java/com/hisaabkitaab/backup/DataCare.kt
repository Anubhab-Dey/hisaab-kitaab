package com.hisaabkitaab.backup

import com.hisaabkitaab.data.AppData
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.ZoneId

/** A backup read for its preview, beside what the phone holds now. */
data class RestorePreview(val manifest: BackupManifest, val onPhoneNow: BackupCounts)

/**
 * What the backup, restore and delete-everything screens do. The app's implementation is
 * [AppDataCare]; screen tests use a fake.
 *
 * Restore is two steps, as the screen is: [preview] reads and checks a file and keeps it ready,
 * then [restorePreviewed] or [discardPreviewed]. One previewed file at a time; a new preview
 * replaces the last.
 */
interface DataCare {
    /** A file name like hisaab-kitaab-2026-12-19-1030.hkbackup, for the save dialog. */
    fun suggestedFileName(): String

    /** Writes everything to [out]. Throws [BackupException] with a plain message if it cannot. */
    suspend fun backup(out: OutputStream): BackupManifest

    /** Reads a backup for its preview. Throws [RestoreException] for a file it refuses. */
    suspend fun preview(input: InputStream): RestorePreview

    /** Replaces all data with the previewed backup. Throws [RestoreException]; data is then unchanged. */
    suspend fun restorePreviewed()

    suspend fun discardPreviewed()

    /** Whether the data from before the last restore is still kept, until the app next starts. */
    val canUndoRestore: Boolean

    /** Puts back the data from before the last restore. False if none is kept. */
    suspend fun undoRestore(): Boolean

    /** Deletes every transaction, account, setting and receipt. Cannot be undone. */
    suspend fun deleteEverything()
}

class AppDataCare(
    private val data: AppData,
    private val clock: Clock = Clock.systemUTC(),
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) : DataCare {
    private val lock = Mutex()
    private var pending: PendingRestore? = null

    override fun suggestedFileName(): String = BackupFormat.suggestedFileName(clock.millis(), zone())

    // Backup, restore, undo and delete run to the end even if the screen that started them goes
    // away (Back pressed while working): stopping one half-way, after the files were swapped but
    // before the new database is open, would leave the app on a closed database.

    override suspend fun backup(out: OutputStream): BackupManifest = withContext(NonCancellable) { data.backup(out) }

    override suspend fun preview(input: InputStream): RestorePreview = lock.withLock {
        pending?.let { data.discard(it) }
        pending = null
        val p = data.openBackup(input)
        pending = p
        RestorePreview(p.manifest, data.currentCounts())
    }

    override suspend fun restorePreviewed() = lock.withLock {
        val p = pending ?: throw RestoreException(RestoreProblem.CouldNotSwap("Choose the backup again."))
        pending = null
        withContext(NonCancellable) { data.restore(p) }
    }

    override suspend fun discardPreviewed() = lock.withLock {
        pending?.let { data.discard(it) }
        pending = null
    }

    override val canUndoRestore: Boolean get() = data.hasBeforeRestoreCopy

    override suspend fun undoRestore(): Boolean = withContext(NonCancellable) { data.undoRestore() }

    override suspend fun deleteEverything() = lock.withLock {
        pending?.let { data.discard(it) }
        pending = null
        withContext(NonCancellable) { data.deleteEverything() }
    }
}
