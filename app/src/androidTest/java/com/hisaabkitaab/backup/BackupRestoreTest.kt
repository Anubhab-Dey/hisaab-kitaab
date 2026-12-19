package com.hisaabkitaab.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.AppData
import com.hisaabkitaab.data.DataSwap
import com.hisaabkitaab.data.Mover
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.TxnDraft
import com.hisaabkitaab.ledger.assertFailsWith
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipInputStream

@RunWith(AndroidJUnit4::class)
class BackupRestoreTest {
    private val fixtures = mutableListOf<DataFixture>()

    private suspend fun fixture(seed: Int? = null, transactions: Int = 120): DataFixture {
        val f = DataFixture().open()
        fixtures += f
        if (seed != null) SampleData.populate(f, seed, transactions)
        return f
    }

    @After fun close() = fixtures.forEach { it.close() }

    private suspend fun DataFixture.assertHealthy() = health().let { assertTrue(it.toString(), it.isHealthy) }

    private fun DataFixture.assertStagingEmpty() =
        assertTrue(paths.staging.listFiles().orEmpty().joinToString(), paths.staging.listFiles().isNullOrEmpty())

    // --- Round trip -----------------------------------------------------------------------------

    @Test fun randomDataBackedUpAndRestoredIsIdentical() = runTest {
        val f = fixture(seed = 1)
        f.assertHealthy()
        val before = f.dump()
        val bytes = f.backupBytes()

        f.data.deleteEverything()
        assertNotEquals(before, f.dump())

        val oldDb = f.data.db
        f.restoreBytes(bytes)
        assertNotSame(oldDb, f.data.db)
        assertEquals(before, f.dump())
        f.assertHealthy()
        f.assertStagingEmpty()

        // The restored data is live: the ledger writes to it as usual.
        val bank = f.data.db.ledgerDao().liveBuckets().first { it.name == "SBI savings" }.id
        val cash = f.data.db.ledgerDao().liveBuckets().first { it.name == "Cash" }.id
        f.ledger.create(TxnDraft(TxnKind.TRANSFER, LocalDate.of(2026, 12, 19), listOf(LineDraft(bank, -100_00), LineDraft(cash, 100_00))))
        f.assertHealthy()
    }

    @Test fun manyRandomRoundTripsStayIdentical() = runTest {
        for (seed in 10..13) {
            val f = fixture(seed = seed, transactions = 40)
            val before = f.dump()
            val bytes = f.backupBytes()
            f.data.deleteEverything()
            f.restoreBytes(bytes)
            assertEquals("Seed $seed", before, f.dump())
            // A backup of the restored data restores to the same data again.
            f.restoreBytes(f.backupBytes())
            assertEquals("Seed $seed, second time", before, f.dump())
        }
    }

    @Test fun manifestComesFirstAndDescribesTheData() = runTest {
        val f = fixture(seed = 2, transactions = 30)
        val bytes = f.backupBytes()
        val first = ZipInputStream(ByteArrayInputStream(bytes)).use { it.nextEntry!!.name }
        assertEquals(BackupFormat.MANIFEST, first)

        val pending = f.data.openBackup(ByteArrayInputStream(bytes))
        val m = pending.manifest
        f.data.discard(pending)
        val dao = f.data.db.ledgerDao()
        assertEquals(1, m.formatVersion)
        assertEquals(AppDatabase.SCHEMA_VERSION, m.schemaVersion)
        assertEquals("0.3.0-test", m.appVersionName)
        assertEquals(7L, m.appVersionCode)
        assertEquals(f.clock.millis(), m.createdAt)
        assertEquals("none", m.encryption)
        assertEquals(dao.liveTxnsUnlocked().size.toLong(), m.counts.transactions)
        assertEquals(6L, m.counts.accounts)
        assertEquals(4L, m.counts.people)
        assertEquals(3L, m.counts.receipts)
        assertEquals(6, m.accountBalances.size)
        m.accountBalances.forEach { (id, balance) -> assertEquals(dao.bucketTotal(id), balance) }
        assertEquals(1 + 3, m.files.size)
        f.assertStagingEmpty()
    }

    // --- Restoring over other data, the safety copy and undo ------------------------------------

    @Test fun restoreReplacesOtherDataAndKeepsACopyUntilTheNextStart() = runTest {
        val a = fixture(seed = 3, transactions = 50)
        val b = fixture(seed = 4, transactions = 70)
        val aDump = a.dump()
        val bDump = b.dump()
        assertFalse(b.data.hasBeforeRestoreCopy)

        b.restoreBytes(a.backupBytes())
        assertEquals(aDump, b.dump())
        assertTrue(b.data.hasBeforeRestoreCopy)

        // Undo brings back exactly what was there, receipts included.
        assertTrue(b.data.undoRestore())
        assertEquals(bDump, b.dump())
        b.assertHealthy()

        // Restore again, then the next successful start drops the copy.
        b.restoreBytes(a.backupBytes())
        b.data.confirmStarted()
        assertFalse(b.data.hasBeforeRestoreCopy)
        assertFalse(b.data.undoRestore())
        assertEquals(aDump, b.dump())
    }

    @Test fun aRestoreCutOffHalfwayIsRolledBackAtTheNextStart() = runTest {
        val f = fixture(seed = 5, transactions = 40)
        val before = f.dump()
        f.data.close()

        // Swap in junk and "kill the app" after the old files are out and the new database is in,
        // just before the new receipts would move.
        val junkDir = File(f.paths.staging, "junk").apply { mkdirs() }
        val junkDb = File(junkDir, "ready.db").apply { writeText("not a database") }
        val junkReceipts = File(junkDir, "receipts").apply { mkdirs() }
        try {
            DataSwap(f.paths) { from, to ->
                if (to == f.paths.receipts && from == junkReceipts) throw IllegalStateException("killed")
                Mover.RENAME.move(from, to)
            }.swapIn(junkDb, junkReceipts)
        } catch (_: IllegalStateException) {
        }
        assertTrue(f.paths.restoreMarker.exists())
        assertEquals("not a database", f.paths.database.readText())

        f.data = AppData.open(f.context, f.paths, f.clock, com.hisaabkitaab.data.AppVersion(7, "0.3.0-test"))
        assertEquals(before, f.dump())
        assertFalse(f.paths.restoreMarker.exists())
        assertFalse(f.data.hasBeforeRestoreCopy)
        f.assertHealthy()
    }

    // --- Refusals: nothing on the phone changes -------------------------------------------------

    private suspend fun DataFixture.assertRefused(bytes: ByteArray, expected: (RestoreProblem) -> Boolean) {
        val before = dump()
        val e = assertFailsWith<RestoreException> { restoreBytes(bytes) }
        assertTrue("Unexpected problem ${e.problem}", expected(e.problem))
        assertEquals(before, dump())
        assertFalse(data.hasBeforeRestoreCopy)
        assertStagingEmpty()
        assertHealthy()
    }

    @Test fun backupsFromANewerAppAreRefused() = runTest {
        val source = fixture(seed = 6, transactions = 20)
        val target = fixture(seed = 7, transactions = 20)
        val good = source.backupBytes()
        val newer = { p: RestoreProblem -> p is RestoreProblem.MadeByNewerVersion }

        for (change in listOf<(BackupManifest) -> BackupManifest>(
            { it.copy(schemaVersion = AppDatabase.SCHEMA_VERSION + 1) },
            { it.copy(formatVersion = 2) },
            { it.copy(encryption = "aes-256-gcm") },
        )) {
            val zip = ZipBytes.of(good)
            zip.manifest = change(zip.manifest)
            target.assertRefused(zip.bytes(), newer)
        }

        // The database itself says it is newer, whatever the manifest claims.
        val zip = ZipBytes.of(good)
        zip.editDatabase(target.paths.staging, "PRAGMA user_version = ${AppDatabase.SCHEMA_VERSION + 1}")
        target.assertRefused(zip.bytes(), newer)
    }

    @Test fun damagedBackupsAreRefused() = runTest {
        val source = fixture(seed = 8, transactions = 20)
        val target = fixture(seed = 9, transactions = 20)
        val good = source.backupBytes()
        val receiptPath = ZipBytes.of(good).manifest.receipts.first().path

        fun damaged(p: RestoreProblem) = p is RestoreProblem.Damaged
        fun notABackup(p: RestoreProblem) = p == RestoreProblem.NotABackup

        // A flipped byte in the database or a receipt.
        for (path in listOf(BackupFormat.DATABASE, receiptPath)) {
            val zip = ZipBytes.of(good)
            zip.entries[path] = zip.entries.getValue(path).copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
            target.assertRefused(zip.bytes(), ::damaged)
        }
        // A missing receipt, an extra file, a file longer than recorded.
        ZipBytes.of(good).apply { entries.remove(receiptPath) }.let { target.assertRefused(it.bytes(), ::damaged) }
        ZipBytes.of(good).apply { entries["notes.txt"] = byteArrayOf(1) }.let { target.assertRefused(it.bytes(), ::damaged) }
        // A path that climbs out of the folder. Android 14+ refuses to open such a zip at all.
        ZipBytes.of(good).apply { entries["../../databases/evil.db"] = byteArrayOf(1) }
            .let { target.assertRefused(it.bytes()) { p -> damaged(p) || notABackup(p) } }
        ZipBytes.of(good).apply { entries[receiptPath] = entries.getValue(receiptPath) + byteArrayOf(0) }
            .let { target.assertRefused(it.bytes(), ::damaged) }
        // Not a backup at all: random bytes, half a file, a zip without a manifest, another app's manifest.
        target.assertRefused(fakePhoto(1), ::notABackup)
        target.assertRefused(good.copyOf(good.size / 2), ::notABackup)
        ZipBytes.of(good).apply { entries.remove(BackupFormat.MANIFEST) }.let { target.assertRefused(it.bytes(), ::notABackup) }
        ZipBytes.of(good).apply {
            entries[BackupFormat.MANIFEST] = entries.getValue(BackupFormat.MANIFEST).decodeToString().replace("hisaab-kitaab-backup", "x").toByteArray()
        }.let { target.assertRefused(it.bytes(), ::notABackup) }
    }

    @Test fun unhealthyDataAndWrongTotalsAreRefused() = runTest {
        val source = fixture(seed = 10, transactions = 20)
        val target = fixture(seed = 11, transactions = 20)
        val good = source.backupBytes()

        // Lines that no longer add up, with the hashes forged to match.
        ZipBytes.of(good).apply {
            editDatabase(target.paths.staging, "UPDATE line SET amount = amount + 1 WHERE id = (SELECT MIN(id) FROM line)")
        }.let { target.assertRefused(it.bytes()) { p -> p is RestoreProblem.Unhealthy } }

        // A balance the manifest recorded differently.
        ZipBytes.of(good).apply {
            val m = manifest
            val id = m.accountBalances.keys.first()
            manifest = m.copy(accountBalances = m.accountBalances + (id to m.accountBalances.getValue(id) + 1))
        }.let { target.assertRefused(it.bytes()) { p -> p is RestoreProblem.TotalsDiffer } }

        // A count the manifest recorded differently.
        ZipBytes.of(good).apply {
            manifest = manifest.copy(counts = manifest.counts.copy(transactions = manifest.counts.transactions + 1))
        }.let { target.assertRefused(it.bytes()) { p -> p is RestoreProblem.TotalsDiffer } }

        // A database Room cannot open as this schema.
        ZipBytes.of(good).apply {
            editDatabase(target.paths.staging, "UPDATE room_master_table SET identity_hash = 'other'")
        }.let { target.assertRefused(it.bytes()) { p -> p is RestoreProblem.CannotUpgrade } }
    }

    // --- Backup refusals ------------------------------------------------------------------------

    @Test fun backupRefusesDataThatCouldNotBeRestored() = runTest {
        val f = fixture(seed = 12, transactions = 20)
        val receipt = f.data.db.receiptsDao().all().first()
        val file = f.data.receipts.file(receipt)
        val original = file.readBytes()

        // Same size, different bytes: only the hash can tell.
        file.writeBytes(original.copyOf().also { it[10] = (it[10] + 1).toByte() })
        assertFailsWith<BackupException> { f.backupBytes() }
        file.writeBytes(original)

        file.delete()
        assertFailsWith<BackupException> { f.backupBytes() }
        file.writeBytes(original)

        f.rawSql("UPDATE line SET amount = amount + 1 WHERE id = (SELECT MIN(id) FROM line)")
        assertFailsWith<BackupException> { f.backupBytes() }
        f.assertStagingEmpty()
    }

    // --- Delete everything ----------------------------------------------------------------------

    @Test fun deleteEverythingLeavesAFreshEmptyDatabase() = runTest {
        val f = fixture(seed = 13, transactions = 30)
        f.restoreBytes(f.backupBytes()) // so a before-restore copy exists too
        assertTrue(f.data.hasBeforeRestoreCopy)
        val old = f.data.db

        f.data.deleteEverything()
        assertNotSame(old, f.data.db)
        val dao = f.data.db.ledgerDao()
        assertTrue(dao.liveTxnsUnlocked().isEmpty())
        assertEquals(listOf("system", "system", "system"), dao.liveBuckets().map { it.kind.code })
        assertTrue(f.data.db.receiptsDao().all().isEmpty())
        assertTrue(f.paths.receipts.listFiles().isNullOrEmpty())
        assertFalse(f.data.hasBeforeRestoreCopy)
        assertFalse(f.paths.work.listFiles().orEmpty().any { it.name != "staging" && it.name != "incoming" })
        f.assertHealthy()
        f.ledger.createAccount("Cash", com.hisaabkitaab.data.db.AccountType.CASH)
    }
}
