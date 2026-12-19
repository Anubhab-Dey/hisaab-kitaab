package com.hisaabkitaab.backup

import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.AppVersion
import com.hisaabkitaab.data.DataPaths
import com.hisaabkitaab.ledger.HealthCheck
import java.io.File
import java.io.OutputStream
import java.time.Clock
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes one .hkbackup file. Callers hold the data lock, so receipts do not change meanwhile.
 *
 * 1. Run the health check on the live data and its receipts. A backup of broken data could
 *    never be restored (restore runs the same check), so the user is told now instead.
 * 2. VACUUM INTO a clean, consistent copy of the database, without stopping the app.
 * 3. Read counts, balances and the receipt list from that copy, so the manifest describes
 *    exactly what was copied.
 * 4. Hash every receipt again; a file damaged on the phone stops the backup with a message.
 * 5. Zip: manifest.json first (so a preview reads it without unpacking), the database, receipts.
 */
internal class BackupWriter(
    private val paths: DataPaths,
    private val appVersion: AppVersion,
    private val clock: Clock,
) {
    suspend fun write(db: AppDatabase, out: OutputStream): BackupManifest {
        val report = HealthCheck(db, paths.receipts).run()
        if (!report.isHealthy) {
            throw BackupException("The data check found problems, so no backup was made:\n$report")
        }

        val dir = File(paths.staging, "backup-${UUID.randomUUID()}")
        if (!dir.mkdirs()) throw BackupException("Could not make a folder for the backup")
        try {
            val copy = File(dir, BackupFormat.DATABASE)
            db.useWriterConnection { c ->
                c.usePrepared("VACUUM INTO ?") { st ->
                    st.bindText(1, copy.absolutePath)
                    st.step()
                }
            }

            val connection = BundledSQLiteDriver().open(copy.absolutePath)
            val (counts, balances, receipts) = try {
                Triple(
                    BackupStats.counts(connection),
                    BackupStats.accountBalances(connection),
                    BackupStats.receipts(connection),
                )
            } finally {
                connection.close()
            }

            val files = mutableListOf(BackupFile(BackupFormat.DATABASE, Sha256.of(copy), copy.length()))
            for ((sha, size) in receipts) {
                val file = File(paths.receipts, sha)
                if (!file.isFile || file.length() != size || Sha256.of(file) != sha) {
                    throw BackupException("A receipt file on this phone is damaged ($sha), so no backup was made")
                }
                files += BackupFile(BackupFormat.receiptPath(sha), sha, size)
            }

            val manifest = BackupManifest(
                formatVersion = BackupFormat.FORMAT_VERSION,
                schemaVersion = AppDatabase.SCHEMA_VERSION,
                appVersionCode = appVersion.code,
                appVersionName = appVersion.name,
                createdAt = clock.millis(),
                encryption = BackupFormat.ENCRYPTION_NONE,
                counts = counts,
                accountBalances = balances,
                files = files,
            )

            val zip = ZipOutputStream(out.buffered())
            fun entry(name: String, write: (OutputStream) -> Unit) {
                zip.putNextEntry(ZipEntry(name).apply { time = manifest.createdAt })
                write(zip)
                zip.closeEntry()
            }
            entry(BackupFormat.MANIFEST) { it.write(BackupFormat.encode(manifest).toByteArray()) }
            entry(BackupFormat.DATABASE) { o -> copy.inputStream().use { it.copyTo(o) } }
            for (f in files.drop(1)) {
                entry(f.path) { o -> File(paths.receipts, f.sha256).inputStream().use { it.copyTo(o) } }
            }
            zip.finish()
            zip.flush()
            return manifest
        } finally {
            dir.deleteRecursively()
        }
    }
}
