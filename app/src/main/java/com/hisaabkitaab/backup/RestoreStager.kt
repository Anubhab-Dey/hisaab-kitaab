package com.hisaabkitaab.backup

import android.content.Context
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.DataPaths
import com.hisaabkitaab.ledger.HealthCheck
import java.io.File
import java.io.InputStream
import java.time.Clock
import java.util.UUID
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * A backup that has been read and previewed but not restored. Show [manifest] (date, counts,
 * the app version that made it), then pass it to restore, or discard it.
 */
class PendingRestore internal constructor(
    val manifest: BackupManifest,
    internal val dir: File,
) {
    internal val zip: File get() = File(dir, "backup.zip")
}

/**
 * Checks a backup in a private staging folder. Nothing here touches the live data: the result
 * is a database file and receipts folder that passed every check, ready to be swapped in.
 */
internal class RestoreStager(
    private val context: Context,
    private val paths: DataPaths,
    private val clock: Clock,
) {
    /** Copies the backup in and reads its manifest. Refuses a file from a newer app. */
    fun open(input: InputStream): PendingRestore {
        val dir = File(paths.staging, "restore-${UUID.randomUUID()}")
        if (!dir.mkdirs()) throw RestoreException(RestoreProblem.CouldNotSwap("Could not make a staging folder."))
        try {
            val pending = File(dir, "backup.zip")
            pending.outputStream().use { input.copyTo(it) }
            val manifest = readManifest(pending)
            BackupFormat.readable(manifest, AppDatabase.SCHEMA_VERSION)?.let { throw RestoreException(it) }
            return PendingRestore(manifest, dir)
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    /**
     * Unpacks and checks every file, upgrades the database, runs the health check and compares
     * the totals. Returns the database file and receipts folder to swap in.
     */
    suspend fun prepare(p: PendingRestore): Pair<File, File> {
        val m = p.manifest
        val unpacked = File(p.dir, "unpacked").apply { deleteRecursively(); mkdirs() }
        val receiptsDir = File(unpacked, "receipts").apply { mkdirs() }
        val stagedDb = File(unpacked, "staged.db")

        // 1. Every listed file is there with its hash and size, and nothing else is.
        zipOf(p.zip).use { zip ->
            val expected = m.files.map { it.path }.toSet() + BackupFormat.MANIFEST
            val extra = zip.entries().asSequence().map { it.name }.firstOrNull { it !in expected }
            if (extra != null) damaged("It holds an unexpected file (${extra.take(80)}).")
            for (f in m.files) {
                val entry = zip.getEntry(f.path) ?: damaged("A file is missing (${f.path}).")
                val target = if (f.path == BackupFormat.DATABASE) stagedDb else File(receiptsDir, f.sha256)
                val hashed = try {
                    zip.getInputStream(entry).use { input -> target.outputStream().use { Sha256.copy(input, it, f.size) } }
                } catch (e: Sha256.TooLargeException) {
                    damaged("A file is bigger than recorded (${f.path}).")
                } catch (e: ZipException) {
                    damaged("A file cannot be unpacked (${f.path}).")
                }
                if (hashed.size != f.size || hashed.sha256 != f.sha256) damaged("A file does not match its checksum (${f.path}).")
            }
        }

        // 2. The database itself must not be newer than this app, whatever the manifest says.
        val fileVersion = try {
            val c = BundledSQLiteDriver().open(stagedDb.absolutePath)
            try { BackupStats.userVersion(c) } finally { c.close() }
        } catch (e: Exception) {
            damaged("The database inside cannot be read.")
        }
        if (fileVersion > AppDatabase.SCHEMA_VERSION) throw RestoreException(RestoreProblem.MadeByNewerVersion(m.appVersionName))
        if (fileVersion != m.schemaVersion) damaged("The database version does not match the manifest.")

        // 3. Upgrade with the same steps an app update uses, then 4. the health check.
        val staged = try {
            AppDatabase.build(context, clock, name = stagedDb.absolutePath)
        } catch (e: Exception) {
            throw RestoreException(RestoreProblem.CannotUpgrade(e.message.orEmpty()), e)
        }
        try {
            val report = try {
                HealthCheck(staged, receiptsDir).run()
            } catch (e: Exception) {
                throw RestoreException(RestoreProblem.CannotUpgrade(e.message.orEmpty()), e)
            }
            if (!report.isHealthy) throw RestoreException(RestoreProblem.Unhealthy(report.toString()))
        } finally {
            staged.close()
        }

        // 5. Totals match what the backup recorded, then 6. one clean file to swap in.
        val ready = File(unpacked, "ready.db")
        val c = BundledSQLiteDriver().open(stagedDb.absolutePath)
        try {
            val counts = BackupStats.counts(c)
            if (counts != m.counts) totalsDiffer("Expected ${m.counts}, found $counts.")
            val balances = BackupStats.accountBalances(c)
            if (balances != m.accountBalances) {
                val ids = (balances.keys + m.accountBalances.keys).filter { balances[it] != m.accountBalances[it] }.sorted()
                totalsDiffer("Accounts that differ: ${ids.joinToString(limit = 10)}.")
            }
            c.prepare("VACUUM INTO ?").use { st ->
                st.bindText(1, ready.absolutePath)
                st.step()
            }
        } finally {
            c.close()
        }
        DataPaths.DB_SUFFIXES.forEach { File(stagedDb.path + it).delete() }
        return ready to receiptsDir
    }

    private fun readManifest(file: File): BackupManifest = zipOf(file).use { zip ->
        val entry = zip.getEntry(BackupFormat.MANIFEST) ?: throw RestoreException(RestoreProblem.NotABackup)
        if (entry.size > BackupFormat.MAX_MANIFEST_BYTES) throw RestoreException(RestoreProblem.NotABackup)
        val text = try {
            zip.getInputStream(entry).use { input ->
                val out = java.io.ByteArrayOutputStream()
                Sha256.copy(input, out, BackupFormat.MAX_MANIFEST_BYTES)
                out.toString(Charsets.UTF_8.name())
            }
        } catch (e: Exception) {
            throw RestoreException(RestoreProblem.NotABackup, e)
        }
        BackupFormat.decode(text)
    }

    private fun zipOf(file: File): ZipFile = try {
        ZipFile(file)
    } catch (e: Exception) {
        throw RestoreException(RestoreProblem.NotABackup, e)
    }

    private fun damaged(detail: String): Nothing = throw RestoreException(RestoreProblem.Damaged(detail))

    private fun totalsDiffer(detail: String): Nothing = throw RestoreException(RestoreProblem.TotalsDiffer(detail))
}
