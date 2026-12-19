package com.hisaabkitaab.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.home.HomeCardKind
import com.hisaabkitaab.home.HomeLayout
import com.hisaabkitaab.home.HomeLayoutStore
import com.hisaabkitaab.ledger.assertFailsWith
import com.hisaabkitaab.money.NumberStyle
import com.hisaabkitaab.settings.AppSettings
import com.hisaabkitaab.settings.SettingsStore
import com.hisaabkitaab.settings.ThemeChoice
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneOffset

/** What the backup, restore and delete-everything screens call, on real files. */
@RunWith(AndroidJUnit4::class)
class DataCareTest {
    private val fixtures = mutableListOf<DataFixture>()

    private suspend fun fixture(seed: Int? = null, transactions: Int = 40): DataFixture {
        val f = DataFixture("care").open()
        fixtures += f
        if (seed != null) SampleData.populate(f, seed, transactions)
        return f
    }

    @After fun tearDown() = fixtures.forEach { it.close() }

    private fun care(f: DataFixture) = AppDataCare(f.data, f.clock) { ZoneOffset.UTC }
    private fun layouts(f: DataFixture) = HomeLayoutStore(f.data.database) { f.data.db }

    private suspend fun DataCare.backupBytes(): ByteArray = ByteArrayOutputStream().also { backup(it) }.toByteArray()

    @Test fun theFileNameSaysWhenItWasMade() = runTest {
        val f = fixture()
        assertEquals("hisaab-kitaab-2026-12-19-1000.hkbackup", care(f).suggestedFileName())
    }

    @Test fun previewSetsTheBackupBesideWhatIsOnThePhoneNow() = runTest {
        val a = fixture(seed = 11, transactions = 60)
        val b = fixture(seed = 12, transactions = 20)
        val bytes = care(a).backupBytes()
        val p = care(b).preview(ByteArrayInputStream(bytes))
        assertEquals(b.data.currentCounts(), p.onPhoneNow)
        assertEquals(a.data.currentCounts(), p.manifest.counts)
        assertTrue(p.manifest.counts.transactions > p.onPhoneNow.transactions)
    }

    @Test fun restoreBringsBackSettingsAndTheHomeLayoutAndCanBeUndone() = runTest {
        val a = fixture(seed = 13, transactions = 30)
        val mine = HomeLayout.DEFAULT.move(HomeCardKind.PEOPLE, -1).setShown(HomeCardKind.ACCOUNTS, false)
        layouts(a).save(mine)
        SettingsStore(a.data.database).setNumberStyle(NumberStyle.INTERNATIONAL)
        val bytes = care(a).backupBytes()

        val b = fixture()
        val bDump = b.dump()
        val c = care(b)
        c.preview(ByteArrayInputStream(bytes))
        c.restorePreviewed()
        assertEquals(a.dump(), b.dump())
        assertEquals(mine, layouts(b).current())
        assertEquals(NumberStyle.INTERNATIONAL, SettingsStore(b.data.database).current().numberStyle)

        assertTrue(c.canUndoRestore)
        assertTrue(c.undoRestore())
        assertEquals(bDump, b.dump())
        assertEquals(HomeLayout.DEFAULT, layouts(b).current())
    }

    @Test fun restoringWithoutAPreviewOrAfterCancelChangesNothing() = runTest {
        val a = fixture(seed = 14, transactions = 30)
        val b = fixture(seed = 15, transactions = 30)
        val before = b.dump()
        val c = care(b)
        assertFailsWith<RestoreException> { c.restorePreviewed() }
        c.preview(ByteArrayInputStream(care(a).backupBytes()))
        c.discardPreviewed()
        assertFailsWith<RestoreException> { c.restorePreviewed() }
        assertEquals(before, b.dump())
        assertFalse(c.canUndoRestore)
    }

    @Test fun aFileThatIsNotABackupIsRefusedWithAPlainReason() = runTest {
        val f = fixture(seed = 16, transactions = 30)
        val before = f.dump()
        val e = assertFailsWith<RestoreException> { care(f).preview(ByteArrayInputStream("hello".toByteArray())) }
        assertEquals(RestoreProblem.NotABackup, e.problem)
        assertEquals(before, f.dump())
    }

    @Test fun deleteEverythingLeavesAnEmptyAppWithDefaults() = runTest {
        val f = fixture(seed = 17, transactions = 20)
        layouts(f).save(HomeLayout.DEFAULT.setShown(HomeCardKind.PEOPLE, false))
        SettingsStore(f.data.database).setTheme(ThemeChoice.LIGHT)
        care(f).deleteEverything()
        assertEquals(BackupCounts(0, 0, 0, 0), f.data.currentCounts())
        assertEquals(HomeLayout.DEFAULT, layouts(f).current())
        assertEquals(AppSettings(), SettingsStore(f.data.database).current())
        assertTrue(f.health().isHealthy)
    }
}
