package com.hisaabkitaab.ledger

import androidx.sqlite.SQLiteException
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.TxnKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The one ledger writer against a real SQLite database on the emulator. */
@RunWith(AndroidJUnit4::class)
class LedgerWriterTest {
    private lateinit var f: LedgerFixture

    @Before fun open() = runTest { f = LedgerFixture().seedBuckets() }

    @After fun close() = f.close()

    @Test fun sharedPurchaseRepaidInPiecesGivesTheRightBalances() = runTest {
        with(f) {
            ledger.create(draft(TxnKind.SPEND, card to -5_000_00, shopping to 3_000_00, shantanu to 2_000_00))
            ledger.create(draft(TxnKind.REPAYMENT, bank to 1_200_00, shantanu to -1_200_00))
            ledger.create(draft(TxnKind.REPAYMENT, cash to 500_00, shantanu to -500_00))

            assertEquals(-5_000_00L, dao.bucketTotal(card))
            assertEquals(3_000_00L, dao.bucketTotal(shopping))
            assertEquals(300_00L, dao.bucketTotal(shantanu))
            assertEquals(1_200_00L, dao.bucketTotal(bank))
            assertEquals(500_00L, dao.bucketTotal(cash))
        }
    }

    @Test fun savedTransactionReadsBackExactly() = runTest {
        with(f) {
            val trip = ledger.createTag("Goa trip")
            val draft = draft(TxnKind.SPEND, card to -1_800_00, food to 1_800_00).copy(
                title = "  Dinner  ",
                note = "",
                tagIds = setOf(trip),
                withPersonIds = setOf(kaushik),
                lines = listOf(LineDraft(card, -1_800_00), LineDraft(food, 1_800_00, note = "thali", tagIds = setOf(trip))),
            )
            val id = ledger.create(draft)

            val txn = dao.txn(id)!!
            assertEquals(TxnKind.SPEND, txn.kind)
            assertEquals("Dinner", txn.title)
            assertNull(txn.note)
            assertEquals(clock.millis(), txn.createdAt)
            val lines = dao.lines(id)
            assertEquals(listOf(card to -1_800_00L, food to 1_800_00L), lines.map { it.bucketId to it.amount })
            assertTrue(lines.all { it.origAmount == it.amount && it.origCurrency == "INR" && it.rate == "1" })
            assertEquals(listOf(0, 1), lines.map { it.position })
            assertEquals(listOf(trip), dao.txnTagIds(id))
            assertEquals(listOf(trip), dao.lineTagIds(lines[1].id))
            assertEquals(listOf(kaushik), dao.txnPersonIds(id))
        }
    }

    @Test fun refusedWritesSaveNothingAtAll() = runTest {
        with(f) {
            val before = listOf(count("txn"), count("line"), count("txn_tag"), count("txn_person"))
            val e = assertFailsWith<LedgerException> {
                ledger.create(
                    draft(TxnKind.SPEND, card to -5_000_00, shopping to 4_999_00)
                        .copy(withPersonIds = setOf(kaushik)),
                )
            }
            assertTrue(e.problems.contains(LedgerProblem.Unbalanced(-100)))
            assertEquals(before, listOf(count("txn"), count("line"), count("txn_tag"), count("txn_person")))
        }
    }

    @Test fun editKeepsLineIdsUpdatesAddsAndRemoves() = runTest {
        with(f) {
            val id = ledger.create(draft(TxnKind.SPEND, card to -3_000_00, food to 2_000_00, shantanu to 1_000_00))
            val (cardLine, foodLine, shantanuLine) = dao.lines(id)

            ledger.update(
                id,
                draft(TxnKind.SPEND).copy(
                    lines = listOf(
                        LineDraft(card, -3_000_00, id = cardLine.id),
                        LineDraft(food, 1_000_00, id = foodLine.id),
                        LineDraft(kaushik, 2_000_00),
                    ),
                ),
            )

            val after = dao.lines(id)
            assertEquals(cardLine.id, after[0].id)
            assertEquals(foodLine.id, after[1].id)
            assertEquals(1_000_00L, after[1].amount)
            assertTrue(after.none { it.id == shantanuLine.id })
            assertEquals(kaushik, after[2].bucketId)
            assertEquals(0L, dao.bucketTotal(shantanu))
            assertEquals(2_000_00L, dao.bucketTotal(kaushik))
        }
    }

    @Test fun refusedEditLeavesTheOldVersion() = runTest {
        with(f) {
            val id = ledger.create(draft(TxnKind.TRANSFER, bank to -2_000_00, cash to 2_000_00))
            val before = dao.lines(id)
            assertFailsWith<LedgerException> {
                ledger.update(id, draft(TxnKind.TRANSFER, bank to -2_000_00, cash to 1_000_00))
            }
            assertEquals(before, dao.lines(id))
        }
    }

    @Test fun binnedOrMissingTransactionsCannotBeEdited() = runTest {
        with(f) {
            val id = ledger.create(draft(TxnKind.TRANSFER, bank to -100, cash to 100))
            rawSql("UPDATE txn SET deleted_at = 1 WHERE id = $id")
            val inBin = assertFailsWith<LedgerException> { ledger.update(id, draft(TxnKind.TRANSFER, bank to -200, cash to 200)) }
            assertEquals(listOf(LedgerProblem.TxnInBin(id)), inBin.problems)
            val missing = assertFailsWith<LedgerException> { ledger.update(9999, draft(TxnKind.TRANSFER, bank to -200, cash to 200)) }
            assertEquals(listOf(LedgerProblem.TxnNotFound(9999)), missing.problems)
        }
    }

    @Test fun archivedBucketsAreRefusedOnNewTransactionsButKeptOnOldOnes() = runTest {
        with(f) {
            val id = ledger.create(draft(TxnKind.SPEND, card to -100, food to 100))
            rawSql("UPDATE bucket SET archived_at = 1 WHERE id = $food")

            val e = assertFailsWith<LedgerException> { ledger.create(draft(TxnKind.SPEND, card to -100, food to 100)) }
            assertEquals(listOf(LedgerProblem.ArchivedBucket(food)), e.problems)

            val lines = dao.lines(id)
            ledger.update(
                id,
                draft(TxnKind.SPEND).copy(
                    lines = listOf(LineDraft(card, -250, id = lines[0].id), LineDraft(food, 250, id = lines[1].id)),
                ),
            )
            assertEquals(250L, dao.bucketTotal(food))
        }
    }

    @Test fun categoriesNestOnlyUnderTheSameDirection() = runTest {
        with(f) {
            val sub = ledger.createCategory("Groceries", CategoryDirection.SPENDING, parentId = food)
            assertEquals(food, dao.category(sub)!!.parentId)
            assertFailsWith<LedgerException> { ledger.createCategory("Bonus", CategoryDirection.INCOME, parentId = food) }
            assertFailsWith<LedgerException> { ledger.createCategory("Odd", CategoryDirection.SPENDING, parentId = bank) }
        }
    }

    @Test fun namesAreTrimmedAndCannotBeEmpty() = runTest {
        with(f) {
            val id = ledger.createPerson("  Riya ")
            assertEquals("Riya", dao.bucket(id)!!.name)
            assertFailsWith<LedgerException> { ledger.createPerson("   ") }
            assertFailsWith<LedgerException> { ledger.createAccount("Card", com.hisaabkitaab.data.db.AccountType.CARD, last4 = "12a4") }
        }
    }

    @Test fun tagNamesAreUniqueRegardlessOfCase() = runTest {
        with(f) {
            ledger.createTag("Trip")
            assertFailsWith<LedgerException> { ledger.createTag("trip") }
        }
    }

    // --- Database-level guards that hold even if code bypasses the ledger --------------------

    @Test fun databaseRefusesAZeroLineEvenFromRawSql() = runTest {
        with(f) {
            val id = ledger.create(draft(TxnKind.TRANSFER, bank to -100, cash to 100))
            assertFailsWith<SQLiteException> {
                rawSql(
                    "INSERT INTO line (txn_id, bucket_id, amount, orig_amount, orig_currency, rate, position) " +
                        "VALUES ($id, $bank, 0, 0, 'INR', '1', 9)",
                )
            }
            assertFailsWith<SQLiteException> { rawSql("UPDATE line SET amount = 0 WHERE txn_id = $id") }
        }
    }

    @Test fun foreignKeysAreEnforced() = runTest {
        with(f) {
            ledger.create(draft(TxnKind.SPEND, card to -100, food to 100))
            // A bucket with history cannot be deleted.
            assertFailsWith<SQLiteException> { rawSql("DELETE FROM bucket WHERE id = $food") }
            // A line cannot point at a bucket that does not exist.
            assertFailsWith<SQLiteException> {
                rawSql(
                    "INSERT INTO line (txn_id, bucket_id, amount, orig_amount, orig_currency, rate, position) " +
                        "VALUES (1, 424242, 5, 5, 'INR', '1', 9)",
                )
            }
        }
    }

    @Test fun deletingATransactionRemovesItsLinesTagsAndPeople() = runTest {
        with(f) {
            val tag = ledger.createTag("Work")
            val id = ledger.create(
                draft(TxnKind.SPEND, card to -100, food to 100).copy(tagIds = setOf(tag), withPersonIds = setOf(kaushik)),
            )
            rawSql("DELETE FROM txn WHERE id = $id")
            assertEquals(0L, count("line"))
            assertEquals(0L, count("txn_tag"))
            assertEquals(0L, count("txn_person"))
        }
    }
}
