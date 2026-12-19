package com.hisaabkitaab.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.Attachment
import com.hisaabkitaab.data.db.TxnKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** [Ledger.saveEntry]: the transaction, its refund link and its receipts are saved together. */
@RunWith(AndroidJUnit4::class)
class EntrySaveTest {
    private lateinit var f: LedgerFixture
    private val ops get() = f.db.operationsDao()
    private val receipts get() = f.db.receiptsDao()

    @Before fun setUp() = runTest { f = LedgerFixture().seedBuckets() }

    @After fun tearDown() = f.close()

    private suspend fun receipt(sha: String): Long =
        receipts.insert(Attachment(sha256 = sha, fileName = "$sha.jpg", mime = "image/jpeg", size = 10, addedAt = 1))

    private suspend fun purchase(): Long = f.ledger.saveEntry(
        EntrySave(f.draft(TxnKind.SPEND, f.card to -500000, f.shopping to 300000, f.shantanu to 200000)),
    )

    @Test fun newEntryWithReceiptsIsSavedWithThem() = runTest {
        val a = receipt("a"); val b = receipt("b")
        val id = f.ledger.saveEntry(EntrySave(f.draft(TxnKind.SPEND, f.cash to -2000, f.food to 2000), attachmentIds = setOf(a, b)))
        assertEquals(setOf(a, b), receipts.forTxn(id).map { it.id }.toSet())
        assertEquals(listOf(RevisionAction.CREATED), f.ledger.history(id).map { it.action })
    }

    @Test fun editingSetsExactlyTheReceiptsGiven() = runTest {
        val a = receipt("a"); val b = receipt("b"); val c = receipt("c")
        val id = f.ledger.saveEntry(EntrySave(f.draft(TxnKind.SPEND, f.cash to -2000, f.food to 2000), attachmentIds = setOf(a, b)))
        val draft = f.ledger.draftOf(id)
        f.ledger.saveEntry(EntrySave(draft, txnId = id, attachmentIds = setOf(b, c)))
        assertEquals(setOf(b, c), receipts.forTxn(id).map { it.id }.toSet())
        // The receipt taken off is still stored (clean-up removes it a day later).
        assertTrue(receipts.byId(a) != null)
    }

    @Test fun anUnknownReceiptRefusesTheWholeSave() = runTest {
        val before = f.count("txn")
        assertFailsWith<LedgerException> {
            f.ledger.saveEntry(EntrySave(f.draft(TxnKind.SPEND, f.cash to -2000, f.food to 2000), attachmentIds = setOf(999)))
        }
        assertEquals(before, f.count("txn"))
    }

    @Test fun aRefundIsLinkedToItsPurchase() = runTest {
        val p = purchase()
        val r = f.ledger.saveEntry(EntrySave(f.draft(TxnKind.REFUND, f.shopping to -50000, f.card to 50000), refundOf = p))
        assertEquals(p, ops.purchaseOf(r))
        assertEquals(250000L, f.ledger.refundSummary(p).netSpent)
    }

    @Test fun aRefundLargerThanThePurchaseSavesNothing() = runTest {
        val p = purchase()
        val before = f.count("txn")
        val e = assertFailsWith<LedgerException> {
            f.ledger.saveEntry(EntrySave(f.draft(TxnKind.REFUND, f.shopping to -400000, f.card to 400000), refundOf = p))
        }
        assertTrue(e.problems.single() is LedgerProblem.RefundTooLarge)
        assertEquals(before, f.count("txn"))
        assertEquals(0, f.count("txn_link").toInt())
    }

    @Test fun onlyARefundCanBeLinkedAndNeverToItself() = runTest {
        val p = purchase()
        assertFailsWith<LedgerException> {
            f.ledger.saveEntry(EntrySave(f.draft(TxnKind.INCOME, f.salary to -100, f.bank to 100), refundOf = p))
        }
        val r = f.ledger.saveEntry(EntrySave(f.draft(TxnKind.REFUND, f.shopping to -100, f.card to 100)))
        assertFailsWith<LedgerException> {
            f.ledger.saveEntry(EntrySave(f.ledger.draftOf(r), txnId = r, refundOf = r))
        }
    }

    @Test fun editingARefundCanMoveOrDropItsLink() = runTest {
        val p1 = purchase()
        val p2 = f.ledger.saveEntry(EntrySave(f.draft(TxnKind.SPEND, f.cash to -100000, f.shopping to 100000)))
        val r = f.ledger.saveEntry(EntrySave(f.draft(TxnKind.REFUND, f.shopping to -50000, f.card to 50000), refundOf = p1))

        // Move it to the second purchase with a new amount that only fits there.
        f.ledger.saveEntry(EntrySave(f.draft(TxnKind.REFUND, f.shopping to -90000, f.cash to 90000), txnId = r, refundOf = p2))
        assertEquals(p2, ops.purchaseOf(r))
        assertEquals(listOf<Long>(), ops.liveRefundsOf(p1))

        // Turning it into income drops the link.
        f.ledger.saveEntry(EntrySave(f.draft(TxnKind.INCOME, f.salary to -90000, f.cash to 90000), txnId = r))
        assertNull(ops.purchaseOf(r))
    }

    @Test fun keepingTheSameLinkStillChecksTheNewAmount() = runTest {
        val p = purchase()
        val r = f.ledger.saveEntry(EntrySave(f.draft(TxnKind.REFUND, f.shopping to -50000, f.card to 50000), refundOf = p))
        assertFailsWith<LedgerException> {
            f.ledger.saveEntry(EntrySave(f.draft(TxnKind.REFUND, f.shopping to -350000, f.card to 350000), txnId = r, refundOf = p))
        }
        assertEquals(-50000L, f.ledger.draftOf(r).lines.first().amount)
    }

    @Test fun editsKeepLineIdsAndUndoReturnsTheOldAmounts() = runTest {
        val p = purchase()
        val before = f.ledger.draftOf(p)
        val changed = before.copy(lines = before.lines.map { if (it.bucketId == f.shantanu) it.copy(amount = 100000) else if (it.bucketId == f.shopping) it.copy(amount = 400000) else it })
        f.ledger.saveEntry(EntrySave(changed, txnId = p))
        assertEquals(before.lines.map { it.id }, f.ledger.draftOf(p).lines.map { it.id })
        f.ledger.undoLast(p)
        assertEquals(before, f.ledger.draftOf(p))
    }
}
