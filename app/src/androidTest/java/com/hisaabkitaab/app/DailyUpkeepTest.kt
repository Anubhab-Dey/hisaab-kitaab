package com.hisaabkitaab.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.backup.DataFixture
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.TxnDraft
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class DailyUpkeepTest {
    private val f = DataFixture("upkeep")

    private class MemoryStore : UpkeepClockStore {
        var last: Long? = null
        override fun lastRunMillis() = last
        override fun setLastRunMillis(millis: Long) { last = millis }
    }

    @After fun close() = f.close()

    @Test fun purgesOldBinAndUnusedReceiptsOncePerDay() = runBlocking {
        f.open()
        val ledger = f.ledger
        val bank = ledger.createAccount("Bank", AccountType.BANK)
        val food = ledger.createCategory("Food", CategoryDirection.SPENDING)
        fun draft() = TxnDraft(
            kind = TxnKind.SPEND,
            onDate = LocalDate.of(2026, 12, 1),
            lines = listOf(LineDraft(bank, -100_00), LineDraft(food, 100_00)),
        )
        val old = ledger.create(draft())
        val recent = ledger.create(draft())
        ledger.moveToBin(old)
        f.addReceipt(byteArrayOf(1, 2, 3)) // never attached

        f.clock.advance(Duration.ofDays(29))
        ledger.moveToBin(recent)
        f.clock.advance(Duration.ofDays(2)) // old: 31 days in the bin; recent: 2 days

        val store = MemoryStore()
        val upkeep = DailyUpkeep(f.data, store, f.clock)
        assertEquals(UpkeepResult(binnedTxnsDeleted = 1, unusedReceiptsDeleted = 1), upkeep.runIfDue())
        assertEquals(f.clock.millis(), store.last)

        // Not again the same day.
        f.clock.advance(Duration.ofHours(23))
        assertNull(upkeep.runIfDue())

        // A day later it runs again; the recent transaction is still within its 30 days.
        f.clock.advance(Duration.ofHours(1))
        assertEquals(UpkeepResult(0, 0), upkeep.runIfDue())
        assertTrue(f.health().toString(), f.health().isHealthy)
    }
}
