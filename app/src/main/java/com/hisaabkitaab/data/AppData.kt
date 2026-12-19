package com.hisaabkitaab.data

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import androidx.room3.useReaderConnection
import com.hisaabkitaab.backup.BackupCounts
import com.hisaabkitaab.backup.BackupManifest
import com.hisaabkitaab.backup.BackupStats
import com.hisaabkitaab.backup.BackupWriter
import com.hisaabkitaab.backup.PendingRestore
import com.hisaabkitaab.backup.Receipts
import com.hisaabkitaab.backup.RestoreException
import com.hisaabkitaab.backup.RestoreProblem
import com.hisaabkitaab.backup.RestoreStager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock

/** The installed app's version, written into every backup. */
data class AppVersion(val code: Long, val name: String) {
    companion object {
        fun of(context: Context): AppVersion {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            return AppVersion(PackageInfoCompat.getLongVersionCode(info), info.versionName ?: "unknown")
        }
    }
}

/**
 * Owns the user's data on the phone: the database and the receipts folder. The one place that
 * opens, swaps or deletes them, so backup, restore, receipts and "delete everything" never trip
 * over each other (they share one lock).
 *
 * The open database is [database]. Restore and delete everything replace it with a new
 * instance, so screens read it from the flow rather than keeping their own copy.
 *
 * At start ([open]): an interrupted restore is rolled back, leftover staging files are removed,
 * then the database opens. After the first screen shows, the app calls [confirmStarted], which
 * drops the copy kept from before the last restore.
 */
class AppData private constructor(
    private val context: Context,
    val paths: DataPaths,
    private val clock: Clock,
    private val appVersion: AppVersion,
    private val swap: DataSwap,
) {
    private val lock = Mutex()
    private val _database = MutableStateFlow(openDatabase())
    val database: StateFlow<AppDatabase> = _database.asStateFlow()
    val db: AppDatabase get() = _database.value

    val receipts = Receipts({ db }, paths.receipts, paths.incoming, lock, clock)

    private val writer = BackupWriter(paths, appVersion, clock)
    private val stager = RestoreStager(context, paths, clock)

    /** Whether the data from before the last restore is still kept (so [undoRestore] can run). */
    val hasBeforeRestoreCopy: Boolean get() = swap.hasBeforeCopy

    // --- Backup -------------------------------------------------------------------------------

    /**
     * Writes a backup of everything to [out] (a file the user picked). Does not close [out].
     * Throws [com.hisaabkitaab.backup.BackupException] with a plain message if it cannot.
     */
    suspend fun backup(out: OutputStream): BackupManifest = lock.withLock {
        withContext(Dispatchers.IO) { writer.write(db, out) }
    }

    /** What is on the phone now, counted as a backup's manifest counts it, to set beside a preview. */
    suspend fun currentCounts(): BackupCounts = db.useReaderConnection { c ->
        suspend fun count(sql: String): Long = c.usePrepared(sql) { st -> st.step(); st.getLong(0) }
        BackupCounts(
            transactions = count(BackupStats.COUNT_TRANSACTIONS),
            accounts = count(BackupStats.COUNT_ACCOUNTS),
            people = count(BackupStats.COUNT_PEOPLE),
            receipts = count(BackupStats.COUNT_RECEIPTS),
        )
    }

    // --- Restore ------------------------------------------------------------------------------

    /**
     * Reads a backup for its preview. Refuses (with [RestoreException]) a file that is not a
     * backup or that a newer app made. Live data is not touched.
     */
    suspend fun openBackup(input: InputStream): PendingRestore = withContext(Dispatchers.IO) {
        stager.open(input)
    }

    /** Forgets a previewed backup without restoring it. */
    suspend fun discard(pending: PendingRestore) = withContext(Dispatchers.IO) {
        pending.dir.deleteRecursively()
    }

    /**
     * Replaces all data with the backup. Every check runs on a private copy first (hashes,
     * upgrade, health check, totals); only then are the files swapped. The data from before is
     * kept until the next successful start, so [undoRestore] can bring it back. On any problem
     * the live data is left exactly as it was and [RestoreException] says why.
     */
    suspend fun restore(pending: PendingRestore): Unit = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                val (newDb, newReceipts) = stager.prepare(pending)
                replaceLive(newDb, newReceipts)
            } finally {
                pending.dir.deleteRecursively()
            }
        }
    }

    /** Puts back the data from before the last restore. Returns false if none is kept. */
    suspend fun undoRestore(): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!swap.hasBeforeCopy) return@withContext false
            db.close()
            val (oldDb, oldReceipts) = try {
                swap.takeBeforeCopy(File(paths.staging, "undo"))
            } catch (e: IOException) {
                _database.value = openDatabase()
                throw RestoreException(RestoreProblem.CouldNotSwap(e.message.orEmpty()), e)
            }
            try {
                swap.swapIn(oldDb, oldReceipts)
            } catch (e: IOException) {
                _database.value = openDatabase()
                throw RestoreException(RestoreProblem.CouldNotSwap(e.message.orEmpty()), e)
            } finally {
                File(paths.staging, "undo").deleteRecursively()
            }
            _database.value = openDatabase()
            true
        }
    }

    /** Called once the app has started and shown its first screen without trouble. */
    suspend fun confirmStarted() = lock.withLock {
        withContext(Dispatchers.IO) { swap.dropBeforeCopy() }
    }

    private suspend fun replaceLive(newDb: File, newReceipts: File) {
        db.close()
        try {
            swap.swapIn(newDb, newReceipts)
        } catch (e: IOException) {
            _database.value = openDatabase()
            throw RestoreException(RestoreProblem.CouldNotSwap(e.message.orEmpty()), e)
        }
        val reopened = try {
            openDatabase().also { it.receiptsDao().all() } // opens it for real
        } catch (e: Exception) {
            // Checked moments ago, so this should never happen; if it does, go back.
            val back = swap.takeBeforeCopy(File(paths.staging, "undo"))
            swap.swapIn(back.first, back.second)
            swap.dropBeforeCopy()
            File(paths.staging, "undo").deleteRecursively()
            _database.value = openDatabase()
            throw RestoreException(RestoreProblem.CannotUpgrade(e.message.orEmpty()), e)
        }
        _database.value = reopened
    }

    // --- Delete everything --------------------------------------------------------------------

    /**
     * Deletes every transaction, account, setting and receipt, and any kept copies, leaving a
     * fresh empty database. Cannot be undone; the screen asks first and offers a backup.
     */
    suspend fun deleteEverything(): Unit = lock.withLock {
        withContext(Dispatchers.IO) {
            db.close()
            paths.databaseFiles.forEach { it.delete() }
            paths.receipts.deleteRecursively()
            paths.work.deleteRecursively()
            _database.value = openDatabase()
        }
    }

    fun close() = db.close()

    private fun openDatabase(): AppDatabase {
        paths.database.parentFile?.mkdirs()
        return AppDatabase.build(context, clock, name = paths.database.absolutePath)
    }

    companion object {
        /** Opens the app's data, first rolling back a restore that was cut off. */
        suspend fun open(
            context: Context,
            paths: DataPaths = DataPaths.forApp(context),
            clock: Clock = Clock.systemUTC(),
            appVersion: AppVersion = AppVersion.of(context),
        ): AppData = withContext(Dispatchers.IO) {
            val swap = DataSwap(paths)
            swap.recover()
            paths.staging.deleteRecursively()
            paths.receipts.mkdirs()
            AppData(context.applicationContext, paths, clock, appVersion, swap)
        }
    }
}
