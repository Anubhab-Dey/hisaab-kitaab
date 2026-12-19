package com.hisaabkitaab.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.money.PeriodKind
import com.hisaabkitaab.money.Periods
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import kotlin.random.Random

/**
 * Every phase 1 situation from the data model's "How real situations are stored" table, recorded
 * the way the app will record it, then checked figure by figure. Settlement rows, splits by
 * rule, foreign currency, EMIs, set-asides and revaluation belong to later phases.
 */
@RunWith(AndroidJUnit4::class)
class SituationsTest {
    private lateinit var f: LedgerFixture
    private lateinit var q: LedgerQueries
    private val december = Periods.containing(LocalDate.of(2026, 12, 1), PeriodKind.MONTH)

    @Before fun open() = runTest {
        f = LedgerFixture().seedBuckets()
        q = LedgerQueries(f.db)
    }

    @After fun close() = runTest {
        val report = HealthCheck(f.db).run()
        f.close()
        assertTrue(report.toString(), report.isHealthy)
    }

    @Test fun shantanuSharedPurchaseRepaidInPieces() = runTest {
        with(f) {
            ledger.create(draft(TxnKind.SPEND, card to -5_000_00, shopping to 3_000_00, shantanu to 2_000_00))
            ledger.create(draft(TxnKind.REPAYMENT, bank to 1_200_00, shantanu to -1_200_00, day = 16))
            ledger.create(draft(TxnKind.REPAYMENT, cash to 500_00, shantanu to -500_00, day = 18))
            assertEquals(3_000_00L, q.categoryTotals(december)[shopping]) // only my share is spending
            assertEquals(300_00L, dao.bucketTotal(shantanu)) // still pending
            assertEquals(listOf(2_000_00L, 800_00L, 300_00L), q.runningBalance(shantanu).rows.map { it.balance })
        }
    }

    @Test fun kaushikPaidMyCab() = runTest {
        with(f) {
            ledger.create(draft(TxnKind.SPEND, kaushik to -300_00, transport to 300_00))
            assertEquals(300_00L, q.categoryTotals(december)[transport])
            assertEquals(-300_00L, dao.bucketTotal(kaushik)) // I owe him
        }
    }

    @Test fun dinnerWithKaushikIPaidItAll() = runTest {
        with(f) {
            val id = ledger.create(draft(TxnKind.SPEND, card to -1_800_00, food to 1_800_00).copy(withPersonIds = setOf(kaushik)))
            assertEquals(0L, dao.bucketTotal(kaushik)) // nothing owed
            assertEquals(listOf(id), q.search(SearchQuery(withPersonIds = setOf(kaushik))).map { it.txn.id })
        }
    }

    @Test fun billSplitThreeWaysIPaid() = runTest {
        with(f) {
            val friend = ledger.createPerson("Riya")
            ledger.create(draft(TxnKind.SPEND, card to -3_000_00, food to 1_000_00, kaushik to 1_000_00, friend to 1_000_00))
            assertEquals(1_000_00L, q.categoryTotals(december)[food])
            assertEquals(1_000_00L, dao.bucketTotal(friend))
            // ₹100 three ways: paise go to the largest remainders and still add up.
            val parts = com.hisaabkitaab.data.Money.splitEqually(100_00, 3)
            ledger.create(draft(TxnKind.SPEND, card to -100_00, food to parts[0], kaushik to parts[1], friend to parts[2]))
            assertEquals(listOf(33_34L, 33_33L, 33_33L), parts)
        }
    }

    @Test fun lendAndGetRepaidInParts() = runTest {
        with(f) {
            ledger.create(draft(TxnKind.TRANSFER, bank to -10_000_00, shantanu to 10_000_00, day = 1))
            ledger.create(draft(TxnKind.REPAYMENT, bank to 4_000_00, shantanu to -4_000_00, day = 10))
            ledger.create(draft(TxnKind.REPAYMENT, cash to 6_000_00, shantanu to -6_000_00, day = 15))
            assertEquals(0L, dao.bucketTotal(shantanu))
            assertEquals(-6_000_00L, dao.bucketTotal(bank))
            assertTrue(q.categoryTotals(december).isEmpty()) // lending is never spending
        }
    }

    @Test fun atmWithdrawalAndCardBillAreNeverSpending() = runTest {
        with(f) {
            ledger.create(draft(TxnKind.SPEND, card to -15_000_00, shopping to 15_000_00, day = 2))
            ledger.create(draft(TxnKind.TRANSFER, bank to -2_000_00, cash to 2_000_00))
            ledger.create(draft(TxnKind.TRANSFER, bank to -15_000_00, card to 15_000_00, day = 20))
            assertEquals(mapOf(shopping to 15_000_00L), q.categoryTotals(december)) // counted once, at purchase
            assertEquals(0L, dao.bucketTotal(card))
            assertEquals(2_000_00L, dao.bucketTotal(cash))
        }
    }

    @Test fun refundOf500() = runTest {
        with(f) {
            val purchase = ledger.create(draft(TxnKind.SPEND, card to -2_000_00, shopping to 2_000_00))
            ledger.createRefund(purchase, draft(TxnKind.REFUND, bank to 500_00, shopping to -500_00, day = 17))
            assertEquals(1_500_00L, q.categoryTotals(december)[shopping])
            assertEquals(1_500_00L, ledger.refundSummary(purchase).netSpent)
        }
    }

    @Test fun openingBalanceIsNeverIncome() = runTest {
        with(f) {
            ledger.setOpeningBalance(bank, 12_000_00, LocalDate.of(2026, 12, 1))
            assertEquals(12_000_00L, dao.bucketTotal(bank))
            assertEquals(-12_000_00L, dao.bucketTotal(opening))
            assertTrue(q.categoryTotals(december).isEmpty())
        }
    }

    @Test fun reconcileWhenTheAppShows150TooMuch() = runTest {
        with(f) {
            ledger.setOpeningBalance(cash, 1_000_00, LocalDate.of(2026, 12, 1))
            val r = ledger.reconcile(cash, LocalDate.of(2026, 12, 19), 850_00)
            assertEquals(-150_00L, r.difference)
            assertEquals(850_00L, dao.bucketTotal(cash))
            assertEquals(150_00L, dao.bucketTotal(adjustment))
            assertTrue(q.categoryTotals(december).isEmpty())
        }
    }

    @Test fun incomeShowsAsMoneyIn() = runTest {
        with(f) {
            ledger.create(draft(TxnKind.INCOME, bank to 60_000_00, salary to -60_000_00, day = 1))
            assertEquals(-60_000_00L, q.categoryTotals(december)[salary])
            assertEquals(60_000_00L, dao.bucketTotal(bank))
        }
    }

    /** Thousands of random operations through every thread 2 path; the books must always balance. */
    @Test fun randomOperationsKeepTheBooksHealthy() = runTest {
        with(f) {
            val r = Random(2026_12_19)
            val org = Organiser(db, clock)
            val spendBuckets = listOf(food, shopping, transport)
            val payers = listOf(card, bank, cash)
            val ids = mutableListOf<Long>()
            val logs = mutableListOf<Long>()
            repeat(600) { step ->
                try {
                    when (r.nextInt(10)) {
                        0, 1, 2 -> {
                            val amount = r.nextLong(1, 1_000_000)
                            val share = r.nextLong(0, amount)
                            val lines = buildList {
                                add(payers.random(r) to -amount)
                                add(spendBuckets.random(r) to amount - share)
                                if (share > 0) add(listOf(shantanu, kaushik).random(r) to share)
                            }.filter { it.second != 0L }
                            ids += ledger.create(draft(TxnKind.SPEND, *lines.toTypedArray(), day = r.nextInt(1, 29)))
                        }
                        3 -> if (ids.isNotEmpty()) ledger.moveToBin(ids.random(r))
                        4 -> if (ids.isNotEmpty()) ledger.restore(ids.random(r))
                        5 -> if (ids.isNotEmpty()) ledger.undoLast(ids.random(r))
                        6 -> if (ids.isNotEmpty()) ids += ledger.duplicate(ids.random(r), LocalDate.of(2026, 12, r.nextInt(1, 29)))
                        7 -> if (ids.size > 3) ledger.bulkEdit(ids.shuffled(r).take(3), BulkChange(replaceBuckets = mapOf(spendBuckets.random(r) to spendBuckets.random(r))))
                        8 -> if (r.nextBoolean()) logs += org.mergeBuckets(food, shopping) else logs.removeLastOrNull()?.let { org.undo(it) }
                        9 -> ledger.reconcile(payers.random(r), LocalDate.of(2026, 12, r.nextInt(1, 29)), r.nextLong(-1_000_000, 1_000_000))
                    }
                } catch (_: LedgerException) {
                    // Refusals are expected (e.g. restoring something not in the bin); they must change nothing.
                }
                if (step % 100 == 99) {
                    val report = HealthCheck(db).run()
                    assertTrue("step $step: $report", report.isHealthy)
                }
            }
            // Balances are just sums of lines: every live transaction's lines add to zero.
            assertEquals(0L, q.balances(unlocked = true).values.sum())
        }
    }
}
