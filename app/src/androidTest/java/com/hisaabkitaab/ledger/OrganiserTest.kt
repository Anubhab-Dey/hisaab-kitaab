package com.hisaabkitaab.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.TxnKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Duration

/** Archive, delete, move, merge, split, and undo of merges and splits. */
@RunWith(AndroidJUnit4::class)
class OrganiserTest {
    private lateinit var f: LedgerFixture
    private lateinit var org: Organiser
    private val ops get() = f.db.operationsDao()

    @Before fun open() = runTest {
        f = LedgerFixture().seedBuckets()
        org = Organiser(f.db, f.clock)
    }

    @After fun close() = runTest {
        val report = HealthCheck(f.db).run()
        f.close()
        assertTrue(report.toString(), report.isHealthy)
    }

    @Test fun archivedBucketsKeepHistoryButLeavePickers() = runTest {
        with(f) {
            ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 100_00))
            org.archive(food)
            assertEquals(100_00L, dao.bucketTotal(food))
            assertEquals(listOf(LedgerProblem.ArchivedBucket(food)), assertFailsWith<LedgerException> { ledger.create(draft(TxnKind.SPEND, card to -1, food to 1)) }.problems)
            org.unarchive(food)
            ledger.create(draft(TxnKind.SPEND, card to -1, food to 1))
            assertFailsWith<LedgerException> { org.archive(opening) } // bookkeeping buckets never change
        }
    }

    @Test fun archivingACategoryTakesItsSubCategoriesAndBringsThemBack() = runTest {
        with(f) {
            val parent = dao.category(transport)!!.parentId!!
            val bus = ledger.createCategory("Bus", CategoryDirection.SPENDING, parentId = parent)
            val later = Organiser(db, Clock.offset(clock, Duration.ofMinutes(1)))
            org.archive(bus) // archived on its own first
            later.archive(parent)
            assertNotNull(dao.bucket(transport)!!.archivedAt)
            // Bringing back the cab category brings back its parent so it is reachable.
            org.unarchive(transport)
            assertNull(dao.bucket(parent)!!.archivedAt)
            later.archive(parent)
            later.unarchive(parent)
            assertNull(dao.bucket(transport)!!.archivedAt) // archived with the parent: back with it
            assertNotNull(dao.bucket(bus)!!.archivedAt) // archived separately: stays archived
        }
    }

    @Test fun tagsArchiveAndUnusedThingsCanBeDeleted() = runTest {
        with(f) {
            val used = ledger.createTag("Used")
            val typo = ledger.createTag("Tpyo")
            ledger.create(draft(TxnKind.SPEND, card to -1, food to 1).copy(tagIds = setOf(used)))
            org.archiveTag(used)
            assertFailsWith<LedgerException> { ledger.create(draft(TxnKind.SPEND, card to -1, food to 1).copy(tagIds = setOf(used))) }
            org.unarchiveTag(used)
            assertFailsWith<LedgerException> { org.deleteUnusedTag(used) }
            org.deleteUnusedTag(typo)
            val oops = ledger.createCategory("Fod", CategoryDirection.SPENDING)
            org.deleteUnused(oops)
            assertNull(dao.bucket(oops))
            assertFailsWith<LedgerException> { org.deleteUnused(food) } // has a line, so archive only
        }
    }

    @Test fun moveCategoryChecksLoopsAndDirection() = runTest {
        with(f) {
            val parent = dao.category(transport)!!.parentId!!
            org.moveCategory(parent, food) // Transport under Food
            assertEquals(food, dao.category(parent)!!.parentId)
            assertFailsWith<LedgerException> { org.moveCategory(food, transport) } // Food inside its own grandchild
            assertFailsWith<LedgerException> { org.moveCategory(food, food) }
            assertFailsWith<LedgerException> { org.moveCategory(food, salary) } // income parent
            org.moveCategory(parent, null)
            assertNull(dao.category(parent)!!.parentId)
        }
    }

    @Test fun mergeCategoriesMovesEverythingAndUndoesExactly() = runTest {
        with(f) {
            val parent = dao.category(transport)!!.parentId!!
            val a = ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 60_00, shopping to 40_00))
            ledger.create(draft(TxnKind.SPEND, cash to -30_00, parent to 30_00))
            val binned = ledger.create(draft(TxnKind.SPEND, cash to -5_00, parent to 5_00)).also { ledger.moveToBin(it) }
            val tpl = Templates(db, ledger).save("Cab", draft(TxnKind.SPEND, cash to -100_00, parent to 100_00))
            val before = snapshotAll()

            val log = org.mergeBuckets(parent, food)
            assertEquals(90_00L, dao.bucketTotal(food)) // 60 + 30; the binned 5 does not count
            assertEquals(food, dao.category(transport)!!.parentId) // Cab now under Food
            assertNotNull(dao.bucket(parent)!!.archivedAt)
            assertEquals(food, dao.lines(binned).last().bucketId)
            assertEquals(food, Templates(db, ledger).detail(tpl).lines.last().bucketId)
            assertEquals(60_00L, ledger.snapshot(a)!!.lines[1].amount) // amounts untouched

            org.undo(log)
            assertEquals(before, snapshotAll())
            assertNull(dao.bucket(parent)!!.archivedAt)
            assertEquals(parent, dao.category(transport)!!.parentId)
            assertTrue(org.log().isEmpty())
        }
    }

    @Test fun mergeRefusesWhatWouldBreakTheRules() = runTest {
        with(f) {
            val parent = dao.category(transport)!!.parentId!!
            assertFailsWith<LedgerException> { org.mergeBuckets(food, salary) } // direction
            assertFailsWith<LedgerException> { org.mergeBuckets(parent, transport) } // into own child
            assertFailsWith<LedgerException> { org.mergeBuckets(food, food) }
            assertFailsWith<LedgerException> { org.mergeBuckets(card, bank) } // accounts are not merged
            assertFailsWith<LedgerException> { org.mergeBuckets(shantanu, food) }
        }
    }

    @Test fun mergePeopleCombinesDuesAndWithMarks() = runTest {
        with(f) {
            val dup = ledger.createPerson("Shantanu D")
            ledger.create(draft(TxnKind.SPEND, card to -300_00, food to 100_00, shantanu to 200_00))
            ledger.create(draft(TxnKind.SPEND, card to -150_00, food to 50_00, dup to 100_00).copy(withPersonIds = setOf(dup, shantanu)))
            val onlyDup = ledger.create(draft(TxnKind.SPEND, card to -10_00, food to 10_00).copy(withPersonIds = setOf(dup)))
            val before = snapshotAll()
            val log = org.mergeBuckets(dup, shantanu)
            assertEquals(300_00L, dao.bucketTotal(shantanu))
            assertEquals(listOf(shantanu), dao.txnPersonIds(onlyDup))
            org.undo(log)
            assertEquals(before, snapshotAll())
        }
    }

    @Test fun mergeTagsHandlesTransactionsThatHadBoth() = runTest {
        with(f) {
            val goa = ledger.createTag("Goa")
            val goaTrip = ledger.createTag("Goa trip")
            ledger.create(draft(TxnKind.SPEND, card to -1, food to 1).copy(tagIds = setOf(goa)))
            ledger.create(draft(TxnKind.SPEND, card to -2, food to 2).copy(tagIds = setOf(goa, goaTrip)))
            ledger.create(
                draft(TxnKind.SPEND, card to -3, food to 3).copy(lines = listOf(LineDraft(card, -3), LineDraft(food, 3, tagIds = setOf(goaTrip)))),
            )
            val before = snapshotAll()
            val log = org.mergeTags(goaTrip, goa)
            assertEquals(3, ops.txnIdsWithTag(goa).size + ops.lineIdsWithTag(goa).size)
            assertTrue(ops.txnIdsWithTag(goaTrip).isEmpty())
            assertNotNull(ops.tag(goaTrip)!!.archivedAt)
            org.undo(log)
            assertEquals(before, snapshotAll())
            assertNull(ops.tag(goaTrip)!!.archivedAt)
        }
    }

    @Test fun splitMovesChosenLinesAndUndoes() = runTest {
        with(f) {
            val groceries = ledger.createCategory("Groceries", CategoryDirection.SPENDING)
            val a = ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 100_00))
            ledger.create(draft(TxnKind.SPEND, card to -50_00, food to 50_00))
            val before = snapshotAll()
            val foodLine = dao.lines(a).single { it.bucketId == food }.id
            val log = org.splitCategory(food, listOf(foodLine), groceries)
            assertEquals(50_00L, dao.bucketTotal(food))
            assertEquals(100_00L, dao.bucketTotal(groceries))
            assertTrue(dao.bucket(food)!!.archivedAt == null)
            assertFailsWith<LedgerException> { org.splitCategory(food, listOf(foodLine), groceries) } // not in Food any more
            org.undo(log)
            assertEquals(before, snapshotAll())

            val t1 = ledger.createTag("Work")
            val t2 = ledger.createTag("Client A")
            ledger.update(a, ledger.draftOf(a).copy(tagIds = setOf(t1)))
            val tagSplit = org.splitTag(t1, listOf(a), t2)
            assertEquals(listOf(t2), dao.txnTagIds(a))
            org.undo(tagSplit)
            assertEquals(listOf(t1), dao.txnTagIds(a))
        }
    }

    @Test fun undoLeavesRowsChangedSinceTheMerge() = runTest {
        with(f) {
            val a = ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 100_00))
            val log = org.mergeBuckets(food, shopping)
            // The user edits the merged line to Cab afterwards.
            ledger.update(a, ledger.draftOf(a).let { d -> d.copy(lines = d.lines.map { if (it.bucketId == shopping) it.copy(bucketId = transport) else it }) })
            org.undo(log)
            assertEquals(100_00L, dao.bucketTotal(transport))
            assertEquals(0L, dao.bucketTotal(food))
        }
    }

    /** Every transaction's full state, for exact before/after comparisons. */
    private suspend fun snapshotAll(): List<TxnSnapshot?> =
        (1L..f.count("txn") + 50).mapNotNull { f.ledger.snapshot(it) }
}
