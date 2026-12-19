package com.hisaabkitaab.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.TxnKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The live views leave out the bin and, by default, everything touching a private account. */
@RunWith(AndroidJUnit4::class)
class LiveViewsTest {
    private lateinit var f: LedgerFixture

    @Before fun open() = runTest { f = LedgerFixture().seedBuckets() }

    @After fun close() = f.close()

    @Test fun binnedTransactionsAreLeftOutEverywhere() = runTest {
        with(f) {
            val kept = ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 100_00))
            val binned = ledger.create(draft(TxnKind.SPEND, card to -40_00, food to 40_00))
            rawSql("UPDATE txn SET deleted_at = 1 WHERE id = $binned")

            assertEquals(listOf(kept), dao.liveTxns().map { it.id })
            assertEquals(listOf(kept), dao.liveTxnsUnlocked().map { it.id })
            assertEquals(100_00L, dao.bucketTotal(food))
            assertEquals(100_00L, dao.bucketTotalLocked(food))
        }
    }

    @Test fun privateAccountsAndTheirTransactionsAreHiddenWholeUntilUnlocked() = runTest {
        with(f) {
            val open = ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 100_00))
            val hidden = ledger.create(draft(TxnKind.SPEND, secret to -70_00, food to 70_00))

            // Locked (the default views): the private spend is gone whole, its food line too.
            assertEquals(listOf(open), dao.liveTxns().map { it.id })
            assertEquals(100_00L, dao.bucketTotalLocked(food))
            assertFalse(dao.liveBuckets().any { it.id == secret })
            assertTrue(dao.liveBuckets().any { it.id == card })

            // Unlocked: everything outside the bin.
            assertEquals(setOf(open, hidden), dao.liveTxnsUnlocked().map { it.id }.toSet())
            assertEquals(170_00L, dao.bucketTotal(food))
            assertEquals(-70_00L, dao.bucketTotal(secret))
        }
    }

    @Test fun transferBetweenPrivateAndNormalAccountIsHiddenWhenLocked() = runTest {
        with(f) {
            ledger.create(draft(TxnKind.TRANSFER, bank to -500_00, secret to 500_00))
            assertTrue(dao.liveTxns().isEmpty())
            assertEquals(0L, dao.bucketTotalLocked(bank))
            assertEquals(-500_00L, dao.bucketTotal(bank))
        }
    }
}
