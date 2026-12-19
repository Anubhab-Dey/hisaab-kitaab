package com.hisaabkitaab.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.TxnKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Duration
import java.time.LocalDate

/** Thread 2: history and undo, bin, copy, templates, refunds, opening balance, reconcile, bulk edit. */
@RunWith(AndroidJUnit4::class)
class MoneyOperationsTest {
    private lateinit var f: LedgerFixture
    private lateinit var health: HealthCheck
    private val ops get() = f.db.operationsDao()

    @Before fun open() = runTest {
        f = LedgerFixture().seedBuckets()
        health = HealthCheck(f.db)
    }

    @After fun close() = runTest {
        val report = health.run()
        f.close()
        assertTrue(report.toString(), report.isHealthy)
    }

    private fun day(d: Int) = LocalDate.of(2026, 12, d)

    // --- Edit history and undo ---------------------------------------------------------------

    @Test fun everyChangeIsKeptInHistory() = runTest {
        with(f) {
            val id = ledger.create(draft(TxnKind.SPEND, card to -500_00, food to 500_00))
            ledger.update(id, ledger.draftOf(id).copy(title = "Lunch"))
            ledger.moveToBin(id)
            ledger.restore(id)
            val h = ledger.history(id)
            assertEquals(
                listOf(RevisionAction.CREATED, RevisionAction.EDITED, RevisionAction.BINNED, RevisionAction.RESTORED),
                h.map { it.action },
            )
            assertNull(h[0].snapshot.title)
            assertEquals("Lunch", h[1].snapshot.title)
            assertNotNull(h[2].snapshot.deletedAt)
            assertEquals(ledger.snapshot(id), h[3].snapshot)
        }
    }

    @Test fun undoStepsBackExactlyThroughEdits() = runTest {
        with(f) {
            val tag = ledger.createTag("Goa")
            val id = ledger.create(draft(TxnKind.SPEND, card to -5_000_00, shopping to 3_000_00, shantanu to 2_000_00))
            val v1 = ledger.snapshot(id)!!
            val lines = dao.lines(id)
            // Edit: change amounts, drop Shantanu's line, add a tag and a title.
            ledger.update(
                id,
                draft(TxnKind.SPEND, card to -4_000_00, shopping to 4_000_00).copy(
                    title = "Mall", tagIds = setOf(tag),
                    lines = listOf(LineDraft(card, -4_000_00, id = lines[0].id), LineDraft(shopping, 4_000_00, id = lines[1].id)),
                ),
            )
            val v2 = ledger.snapshot(id)!!
            ledger.update(id, ledger.draftOf(id).copy(onDate = day(15)))

            ledger.undoLast(id)
            assertEquals(v2, ledger.snapshot(id))
            ledger.undoLast(id)
            val back = ledger.snapshot(id)!!
            // Same state; the dropped line came back under a new id, kept lines keep theirs.
            assertEquals(v1.copy(lines = v1.lines.map { it.copy(id = 0) }), back.copy(lines = back.lines.map { it.copy(id = 0) }))
            assertEquals(lines[0].id, back.lines[0].id)
            assertEquals(2_000_00L, dao.bucketTotal(shantanu))

            // Undoing the creation moves it to the bin; nothing further to undo.
            ledger.undoLast(id)
            assertNotNull(dao.txn(id)!!.deletedAt)
            assertEquals(0L, dao.bucketTotal(card))
            assertFalse(ledger.canUndo(id))
            val e = assertFailsWith<LedgerException> { ledger.undoLast(id) }
            assertEquals(listOf(LedgerProblem.NothingToUndo(id)), e.problems)
        }
    }

    @Test fun undoOfBinAndRestore() = runTest {
        with(f) {
            val id = ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 100_00))
            ledger.moveToBin(id)
            val binnedAt = dao.txn(id)!!.deletedAt
            ledger.undoLast(id) // undo the delete
            assertNull(dao.txn(id)!!.deletedAt)
            assertEquals(100_00L, dao.bucketTotal(food))
            ledger.moveToBin(id)
            ledger.restore(id)
            ledger.undoLast(id) // undo the restore: back in the bin with its original time
            assertNotNull(dao.txn(id)!!.deletedAt)
            assertTrue(binnedAt != null)
        }
    }

    @Test fun undoUsesArchivedBucketsTheOldStateHad() = runTest {
        with(f) {
            val id = ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 100_00))
            ledger.update(id, ledger.draftOf(id).let { d -> d.copy(lines = d.lines.map { if (it.bucketId == food) it.copy(bucketId = shopping) else it }) })
            Organiser(db, clock).archive(food)
            ledger.undoLast(id)
            assertEquals(100_00L, dao.bucketTotal(food))
        }
    }

    @Test fun undoIsRefusedWhenAMergeChangedTheTransactionSince() = runTest {
        with(f) {
            val id = ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 100_00))
            val log = Organiser(db, clock).mergeBuckets(food, shopping)
            assertFalse(ledger.canUndo(id))
            assertEquals(listOf(LedgerProblem.ChangedSince(id)), assertFailsWith<LedgerException> { ledger.undoLast(id) }.problems)
            Organiser(db, clock).undo(log)
            assertTrue(ledger.canUndo(id))
        }
    }

    // --- Bin ---------------------------------------------------------------------------------

    @Test fun binnedTransactionsStopCountingAndArePurgedAfter30Days() = runTest {
        with(f) {
            val old = ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 100_00))
            val kept = ledger.create(draft(TxnKind.SPEND, card to -50_00, food to 50_00))
            ledger.moveToBin(old)
            assertEquals(50_00L, dao.bucketTotal(food))
            assertEquals(listOf(old), ops.bin().map { it.id })
            assertEquals(listOf(LedgerProblem.TxnInBin(old)), assertFailsWith<LedgerException> { ledger.moveToBin(old) }.problems)
            assertEquals(listOf(LedgerProblem.TxnNotInBin(kept)), assertFailsWith<LedgerException> { ledger.restore(kept) }.problems)

            assertEquals(0, ledger.emptyBin()) // not 30 days yet
            assertEquals(0, Ledger(db, Clock.offset(clock, Duration.ofDays(29))).emptyBin())
            assertEquals(1, Ledger(db, Clock.offset(clock, Duration.ofDays(30))).emptyBin())
            assertNull(dao.txn(old))
            assertEquals(0, Ledger(db, Clock.offset(clock, Duration.ofDays(60))).emptyBin())
            assertEquals(listOf(kept), dao.liveTxns().map { it.id })
        }
    }

    @Test fun privateBinnedTransactionsStayHiddenInTheBinWhenLocked() = runTest {
        with(f) {
            val p = ledger.create(draft(TxnKind.SPEND, secret to -10_00, food to 10_00))
            ledger.moveToBin(p)
            assertTrue(ops.bin().isEmpty())
            assertEquals(listOf(p), ops.binUnlocked().map { it.id })
        }
    }

    @Test fun bulkBinIsAllOrNothing() = runTest {
        with(f) {
            val a = ledger.create(draft(TxnKind.SPEND, card to -100, food to 100))
            val b = ledger.create(draft(TxnKind.SPEND, card to -200, food to 200))
            ledger.moveToBin(b)
            val e = assertFailsWith<LedgerException> { ledger.moveToBin(listOf(a, b)) }
            assertEquals(listOf(LedgerProblem.ForTxn(b, LedgerProblem.TxnInBin(b))), e.problems)
            assertNull(dao.txn(a)!!.deletedAt)
            ledger.restore(b)
            ledger.moveToBin(listOf(a, b))
            ledger.restore(listOf(a, b))
            assertEquals(300L, dao.bucketTotal(food))
            ledger.deleteForever(ledger.create(draft(TxnKind.SPEND, card to -1, food to 1)).also { ledger.moveToBin(it) })
            assertEquals(300L, dao.bucketTotal(food))
        }
    }

    // --- Copy and templates ------------------------------------------------------------------

    @Test fun copyMakesAnIndependentTransaction() = runTest {
        with(f) {
            val tag = ledger.createTag("Office")
            val id = ledger.create(
                draft(TxnKind.SPEND, card to -300_00, food to 200_00, kaushik to 100_00).copy(
                    title = "Lunch", tagIds = setOf(tag), withPersonIds = setOf(shantanu),
                ),
            )
            val copy = ledger.duplicate(id, day(18))
            val a = ledger.snapshot(id)!!
            val b = ledger.snapshot(copy)!!
            assertEquals(day(18), b.onDate)
            assertEquals(a.copy(onDate = day(18), lines = emptyList()), b.copy(lines = emptyList()))
            assertEquals(a.lines.map { it.bucketId to it.amount }, b.lines.map { it.bucketId to it.amount })
            assertTrue((a.lines.map { it.id } intersect b.lines.map { it.id }.toSet()).isEmpty())
            assertEquals(200_00L, dao.bucketTotal(kaushik))
        }
    }

    @Test fun templatesSaveScaleAndFollowMerges() = runTest {
        with(f) {
            val t = Templates(db, ledger)
            val rent = t.save(
                "Rent",
                draft(TxnKind.SPEND, bank to -18_000_00, shopping to 12_600_00, shantanu to 5_400_00).copy(title = "Rent"),
            )
            val same = t.use(rent, day(1))
            assertEquals(listOf(-18_000_00L, 12_600_00L, 5_400_00L), dao.lines(same).map { it.amount })
            val more = t.use(rent, day(31), total = 20_000_00)
            assertEquals(listOf(-20_000_00L, 14_000_00L, 6_000_00L), dao.lines(more).map { it.amount })
            assertEquals("Rent", dao.txn(more)!!.title)

            // An unbalanced template is refused at save time.
            assertFailsWith<LedgerException> { t.save("Bad", draft(TxnKind.SPEND, card to -1, food to 2)) }
            assertFailsWith<LedgerException> { t.save("  ", draft(TxnKind.SPEND, card to -1, food to 1)) }

            // Merging a category updates templates too.
            val fromTxn = t.saveFrom(ledger.create(draft(TxnKind.SPEND, cash to -20_00, food to 20_00)), "Chai")
            Organiser(db, clock).mergeBuckets(food, shopping)
            assertEquals(listOf(cash, shopping), t.detail(fromTxn).lines.map { it.bucketId })
            assertEquals(listOf("Chai", "Rent"), t.list().map { it.name })
            t.delete(rent)
            assertEquals(listOf("Chai"), t.list().map { it.name })
        }
    }

    // --- Refunds ----------------------------------------------------------------------------

    @Test fun refundLinksToItsPurchaseAndCannotExceedIt() = runTest {
        with(f) {
            val purchase = ledger.create(draft(TxnKind.SPEND, card to -5_000_00, shopping to 3_000_00, shantanu to 2_000_00))
            val r1 = ledger.createRefund(purchase, draft(TxnKind.REFUND, bank to 500_00, shopping to -500_00, day = 16))
            assertEquals(purchase, ops.purchaseOf(r1))
            assertEquals(2_500_00L, dao.bucketTotal(shopping))
            assertEquals(RefundSummary(purchase, 3_000_00, 500_00, listOf(r1)), ledger.refundSummary(purchase))

            // More than is left on Shopping is refused, as is a category the purchase never used.
            val tooMuch = assertFailsWith<LedgerException> {
                ledger.createRefund(purchase, draft(TxnKind.REFUND, bank to 2_600_00, shopping to -2_600_00))
            }
            assertEquals(listOf(LedgerProblem.RefundTooLarge(purchase, shopping, 100_00)), tooMuch.problems)
            assertEquals(
                listOf(LedgerProblem.RefundCategoryNotOnPurchase(purchase, food)),
                assertFailsWith<LedgerException> { ledger.createRefund(purchase, draft(TxnKind.REFUND, bank to 1_00, food to -1_00)) }.problems,
            )
            // Editing the refund or the purchase past the limit is refused too.
            assertFailsWith<LedgerException> {
                ledger.update(r1, ledger.draftOf(r1).let { d -> d.copy(lines = listOf(d.lines[0].copy(amount = 3_100_00), d.lines[1].copy(amount = -3_100_00))) })
            }
            assertFailsWith<LedgerException> {
                ledger.update(purchase, draft(TxnKind.SPEND, card to -2_400_00, shopping to 400_00, shantanu to 2_000_00))
            }
            // Only a spend can be refunded; a refund links to one purchase.
            assertFailsWith<LedgerException> { ledger.createRefund(r1, draft(TxnKind.REFUND, bank to 1, shopping to -1)) }
            assertFailsWith<LedgerException> { ledger.linkRefund(r1, purchase) }

            // A binned refund frees its amount; restoring it is checked again.
            ledger.moveToBin(r1)
            val r2 = ledger.createRefund(purchase, draft(TxnKind.REFUND, bank to 2_800_00, shopping to -2_800_00))
            assertFailsWith<LedgerException> { ledger.restore(r1) }
            ledger.unlinkRefund(r2)
            ledger.restore(r1)
            assertNull(ops.purchaseOf(r2))
            ledger.linkRefund(ledger.create(draft(TxnKind.REFUND, card to 100_00, shopping to -100_00)), purchase)
        }
    }

    @Test fun refundCountsOnItsOwnDateByDefaultOrOnThePurchaseDate() = runTest {
        with(f) {
            val purchase = ledger.create(draft(TxnKind.SPEND, card to -1_000_00, shopping to 1_000_00, day = 28).copy(onDate = LocalDate.of(2026, 11, 28)))
            ledger.createRefund(purchase, draft(TxnKind.REFUND, card to 400_00, shopping to -400_00, day = 3))
            val q = LedgerQueries(db)
            val dec = com.hisaabkitaab.money.Periods.containing(day(3), com.hisaabkitaab.money.PeriodKind.MONTH)
            val nov = com.hisaabkitaab.money.Periods.previous(dec)
            assertEquals(mapOf(shopping to -400_00L), q.categoryTotals(dec))
            assertEquals(mapOf(shopping to 1_000_00L), q.categoryTotals(nov))
            assertEquals(emptyMap<Long, Long>(), q.categoryTotals(dec, refundsOnPurchaseDate = true))
            assertEquals(mapOf(shopping to 600_00L), q.categoryTotals(nov, refundsOnPurchaseDate = true))
        }
    }

    // --- Opening balance and reconcile -------------------------------------------------------

    @Test fun openingBalanceIsOneTransactionThatCanChange() = runTest {
        with(f) {
            val id = ledger.setOpeningBalance(bank, 12_000_00, day(1))!!
            assertEquals(12_000_00L, dao.bucketTotal(bank))
            assertEquals(-12_000_00L, dao.bucketTotal(opening))
            assertEquals(id, ledger.setOpeningBalance(bank, 15_000_00, day(1)))
            assertEquals(15_000_00L, dao.bucketTotal(bank))
            assertEquals(1L, count("txn"))
            // A person's dues from before the app.
            ledger.setOpeningBalance(shantanu, 700_00, day(1))
            assertEquals(700_00L, dao.bucketTotal(shantanu))
            // Zero clears it (to the bin).
            assertNull(ledger.setOpeningBalance(bank, 0, day(1)))
            assertEquals(0L, dao.bucketTotal(bank))
            assertFailsWith<LedgerException> { ledger.setOpeningBalance(food, 1, day(1)) }
        }
    }

    @Test fun reconcileAdjustsTheDifferenceOnThatDay() = runTest {
        with(f) {
            ledger.setOpeningBalance(cash, 2_000_00, day(1))
            ledger.create(draft(TxnKind.SPEND, cash to -350_00, food to 350_00, day = 10))
            ledger.create(draft(TxnKind.SPEND, cash to -100_00, food to 100_00, day = 20)) // after the check
            // App says 1,650 on the 15th; the wallet has 1,500.
            val r = ledger.reconcile(cash, day(15), 1_500_00)
            assertEquals(1_650_00L, r.appBalance)
            assertEquals(-150_00L, r.difference)
            assertEquals(1_500_00L - 100_00L, dao.bucketTotal(cash))
            assertEquals(150_00L, dao.bucketTotal(adjustment))
            assertEquals(450_00L, dao.bucketTotal(food)) // never counts as spending
            assertEquals(TxnKind.ADJUSTMENT, dao.txn(r.adjustTxnId!!)!!.kind)
            // Matching balance: logged, no adjustment.
            val ok = ledger.reconcile(cash, day(15), 1_500_00)
            assertNull(ok.adjustTxnId)
            assertEquals(2, ops.reconciliations(cash).size)
            assertFailsWith<LedgerException> { ledger.reconcile(shantanu, day(15), 0) }
        }
    }

    // --- Bulk edit --------------------------------------------------------------------------

    @Test fun bulkEditChangesManyAndUndoesTogether() = runTest {
        with(f) {
            val trip = ledger.createTag("Trip")
            val a = ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 100_00))
            val b = ledger.create(draft(TxnKind.SPEND, cash to -50_00, food to 30_00, transport to 20_00))
            val c = ledger.create(draft(TxnKind.TRANSFER, bank to -10_00, cash to 10_00))
            val changed = ledger.bulkEdit(listOf(a, b, c), BulkChange(replaceBuckets = mapOf(food to shopping), addTagIds = setOf(trip)))
            assertEquals(listOf(a, b, c), changed)
            assertEquals(0L, dao.bucketTotal(food))
            assertEquals(130_00L, dao.bucketTotal(shopping))
            assertEquals(listOf(trip), dao.txnTagIds(c))
            // A change that breaks one transaction's rules changes none.
            val e = assertFailsWith<LedgerException> {
                ledger.bulkEdit(listOf(a, c), BulkChange(replaceBuckets = mapOf(bank to salary)))
            }
            assertTrue(e.problems.all { it is LedgerProblem.ForTxn && it.txnId == c })
            ledger.undoLast(listOf(a, b, c))
            assertEquals(130_00L, dao.bucketTotal(food))
            assertTrue(dao.txnTagIds(c).isEmpty())
        }
    }
}
