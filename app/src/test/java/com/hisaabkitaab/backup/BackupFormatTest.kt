package com.hisaabkitaab.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneId

class BackupFormatTest {
    private val receipt = Sha256.of("receipt".toByteArray())
    private val manifest = BackupManifest(
        formatVersion = 1,
        schemaVersion = 1,
        appVersionCode = 42,
        appVersionName = "1.0.0",
        createdAt = 1_766_140_200_000,
        encryption = "none",
        counts = BackupCounts(transactions = 310, accounts = 5, people = 3, receipts = 1),
        accountBalances = mapOf(1L to -5_000_00L, 2L to 12_345_67L, 9L to 0L),
        files = listOf(
            BackupFile("database.db", Sha256.of("db".toByteArray()), 2),
            BackupFile("receipts/$receipt", receipt, 7),
        ),
    )

    @Test fun manifestRoundTripsExactly() {
        val text = BackupFormat.encode(manifest)
        assertEquals(manifest, BackupFormat.decode(text))
        assertEquals(7_345_67L, manifest.accountsTotal)
        assertTrue(text.contains("\"total\": 734567"))
    }

    @Test fun unknownKeysAreIgnored() {
        val text = BackupFormat.encode(manifest).replaceFirst("{", "{\n  \"addedLater\": {\"x\": 1},")
        assertEquals(manifest, BackupFormat.decode(text))
    }

    @Test fun anythingElseIsNotABackup() {
        val bad = listOf(
            "",
            "not json",
            "[]",
            "{}",
            BackupFormat.encode(manifest).replace("hisaab-kitaab-backup", "other-app"),
            BackupFormat.encode(manifest).replace("\"total\": 734567", "\"total\": 1"),
            BackupFormat.encode(manifest).replace("\"versionName\": \"1.0.0\"", "\"versionName\": 1"),
        )
        for (text in bad) {
            try {
                BackupFormat.decode(text)
                fail("Accepted: $text")
            } catch (e: RestoreException) {
                assertEquals(RestoreProblem.NotABackup, e.problem)
            }
        }
    }

    @Test fun newerFormatSchemaOrEncryptionMeansANewerApp() {
        assertNull(BackupFormat.readable(manifest, currentSchemaVersion = 1))
        assertNull(BackupFormat.readable(manifest, currentSchemaVersion = 3)) // older backups upgrade
        val newer = RestoreProblem.MadeByNewerVersion("1.0.0")
        assertEquals(newer, BackupFormat.readable(manifest.copy(formatVersion = 2), 1))
        assertEquals(newer, BackupFormat.readable(manifest.copy(schemaVersion = 2), 1))
        assertEquals(newer, BackupFormat.readable(manifest.copy(encryption = "aes-256-gcm"), 1))
        assertEquals(RestoreProblem.NotABackup, BackupFormat.readable(manifest.copy(schemaVersion = 0), 1))
    }

    @Test fun fileListMustBeOneDatabaseAndReceiptsNamedByTheirHash() {
        val db = manifest.files[0]
        val r = manifest.files[1]
        assertNull(BackupFormat.fileListProblem(listOf(db)))
        assertNull(BackupFormat.fileListProblem(listOf(db, r)))
        val bad = listOf(
            emptyList(),
            listOf(r),
            listOf(db, db),
            listOf(db, r, r),
            listOf(db, r.copy(path = "receipts/../../databases/x")),
            listOf(db, r.copy(path = "../$receipt")),
            listOf(db, r.copy(path = "receipts/${Sha256.of(byteArrayOf(1))}")), // name is not its hash
            listOf(db, r.copy(sha256 = "ABC")),
            listOf(db.copy(sha256 = receipt.uppercase())),
            listOf(db, r.copy(size = -1)),
            listOf(db, BackupFile("photo.jpg", receipt, 7)),
        )
        bad.forEach { assertTrue("Accepted $it", BackupFormat.fileListProblem(it) != null) }
    }

    @Test fun suggestedFileNameUsesThePhonesTimeZone() {
        assertEquals(
            "hisaab-kitaab-2026-12-19-1600.hkbackup",
            BackupFormat.suggestedFileName(java.time.Instant.parse("2026-12-19T10:30:00Z").toEpochMilli(), ZoneId.of("Asia/Kolkata")),
        )
    }

    @Test fun sha256MatchesKnownValuesAndCopyStopsAtTheLimit() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.of(ByteArray(0)))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.of("abc".toByteArray()))
        val big = ByteArray(200_000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        val hashed = Sha256.copy(ByteArrayInputStream(big), out)
        assertEquals(Sha256.Hashed(Sha256.of(big), 200_000), hashed)
        assertTrue(out.toByteArray().contentEquals(big))
        try {
            Sha256.copy(ByteArrayInputStream(big), ByteArrayOutputStream(), limit = 199_999)
            fail("Copied past the limit")
        } catch (_: Sha256.TooLargeException) {
        }
        assertTrue(Sha256.isValid(hashed.sha256))
        assertTrue(!Sha256.isValid(hashed.sha256.uppercase()))
    }
}
