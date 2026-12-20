package com.hisaabkitaab.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hisaabkitaab.data.AppVersion
import com.hisaabkitaab.lock.LockCodec
import com.hisaabkitaab.lock.LockDelay
import com.hisaabkitaab.lock.PinHash
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Makes a sample backup and its expected figures, for the test files. Runs only when asked
 * (instrumentation argument generateSampleBackup=true); the Build workflow does that on the
 * Android 15 emulator and uploads the result as the "sample-backup" artifact.
 *
 * A sample is made once per release and then frozen in src/androidTest/assets/backups/. Every
 * later build restores every frozen sample (SampleBackupTest).
 */
@RunWith(AndroidJUnit4::class)
class SampleBackupGenerator {
    @Test fun generate() = runTest {
        assumeTrue(InstrumentationRegistry.getArguments().getString("generateSampleBackup") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val f = DataFixture("sample").open(AppVersion.of(context)) // the real build's version
        try {
            // Since schema 2 a private account needs a PIN (decision 0012), so the sample has one.
            val pin = PinHash.create(PIN)
            f.rawSql(
                "INSERT INTO setting (key, value) VALUES ('${LockCodec.Keys.PIN}', '$pin'), " +
                    "('${LockCodec.Keys.ON_OPEN}', 'on'), ('${LockCodec.Keys.DELAY}', '${LockDelay.MINUTES_5.code}')",
            )
            SampleData.populate(f, seed = 20261219, transactions = 300)
            val report = f.health()
            assertTrue(report.toString(), report.isHealthy)
            val out = File(f.context.filesDir, "sample-backup").apply { deleteRecursively(); mkdirs() }
            // The expected figures come from the live data, not from a restore of the backup.
            File(out, "$NAME.expected.json").writeText(SampleFacts.encode(SampleFacts.read(f.data, f.paths.receipts)))
            File(out, "$NAME.hkbackup").outputStream().use { f.data.backup(it) }
        } finally {
            f.close()
        }
    }

    companion object {
        /** Sample 1 was made at schema 1 (thread 3); sample 2 at schema 2, the v1.0 release. */
        const val NAME = "sample-2"

        /** The PIN in sample 2, so a test can check a restore brings the lock back. */
        const val PIN = "2580"
    }
}
