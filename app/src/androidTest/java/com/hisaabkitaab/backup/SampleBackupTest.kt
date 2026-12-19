package com.hisaabkitaab.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Restores every frozen sample backup in src/androidTest/assets/backups/ and checks it brings
 * back exactly the figures recorded beside it when it was made: every bucket's balance, row
 * counts, settings, the Home layout, templates and receipt files. This is the guard against a
 * later version silently breaking older data. Samples are never edited; each release adds one.
 */
@RunWith(AndroidJUnit4::class)
class SampleBackupTest {
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets

    @Test fun everySampleBackupRestoresWithItsRecordedFigures() = runTest {
        val samples = assets.list("backups").orEmpty().filter { it.endsWith(".hkbackup") }.sorted()
        assertTrue("No sample backups found", samples.isNotEmpty())
        for (sample in samples) {
            val name = sample.removeSuffix(".hkbackup")
            val expected = SampleFacts.decode(assets.open("backups/$name.expected.json").use { it.readBytes().decodeToString() })
            val f = DataFixture("restore-$name").open()
            try {
                val pending = assets.open("backups/$sample").use { f.data.openBackup(it) }
                f.data.restore(pending)
                val report = f.health()
                assertTrue("$name: $report", report.isHealthy)
                assertEquals(name, SampleFacts.encode(expected), SampleFacts.encode(SampleFacts.read(f.data, f.paths.receipts)))
            } finally {
                f.close()
            }
        }
    }
}
