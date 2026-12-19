package com.hisaabkitaab.txns

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.BulkChange
import com.hisaabkitaab.ledger.LedgerFixture
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.RevisionAction
import com.hisaabkitaab.ledger.TxnDraft
import com.hisaabkitaab.ledger.assertFailsWith
import com.hisaabkitaab.ledger.LedgerException
import com.hisaabkitaab.money.CalendarPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** The Transactions list, search, detail and bin against a real (in-memory) database. */
@RunWith(AndroidJUnit4::class)
class AppTxnDataTest {
    private lateinit var f: LedgerFixture
    private lateinit var data: AppTxnData
    private val today = LocalDate.of(2026, 12, 19)
    private val cal = CalendarPrefs()

    @Before fun setUp() = runBlocking {
        f = LedgerFixture().seedBuckets()
        data = AppTxnData({ f.db }, flowOf(f.db), f.clock)
    }

    @After fun tearDown() = f.close()

    private fun spend(day: LocalDate, vararg lines: Pair<Long, Long>, title: String? = null, with: Set<Long> = emptySet()) =
        runBlocking { f.ledger.create(TxnDraft(TxnKind.SPEND, day, lines.map { LineDraft(it.first, it.second) }, title = title, withPersonIds = with)) }

    private fun list(filter: TxnFilter = TxnFilter(), limit: Int = 200) = runBlocking { data.list(filter, cal, today, limit).first() }

    @Test fun listsNewestFirstWithSpendingAndHidesBinAndPrivate() {
        val mall = spend(LocalDate.of(2026, 12, 14), f.card to -3000_00, f.shopping to 1800_00, f.shantanu to 1200_00, title = "Phoenix Mall")
        val lunch = spend(LocalDate.of(2026, 12, 18), f.cash to -250_00, f.food to 250_00, with = setOf(f.kaushik))
        val gone = spend(LocalDate.of(2026, 12, 18), f.cash to -10_00, f.food to 10_00)
        spend(LocalDate.of(2026, 12, 18), f.secret to -99_00, f.food to 99_00) // private
        runBlocking { f.ledger.moveToBin(gone) }

        val page = list()
        assertEquals(listOf(lunch, mall), page.items.map { it.id })
        assertFalse(page.hasMore)
        val byId = page.items.associateBy { it.id }
        assertEquals(1800_00L, byId.getValue(mall).spent)
        assertEquals(3000_00L, byId.getValue(mall).summary.size)
        assertEquals(listOf("Shantanu"), byId.getValue(mall).people)
        assertEquals(listOf("Kaushik"), byId.getValue(lunch).people)
        assertEquals(setOf(f.card, f.shopping, f.shantanu), byId.getValue(mall).bucketIds)
    }

    @Test fun filtersCombineAndPagesSayWhenThereIsMore() {
        val a = spend(LocalDate.of(2026, 12, 2), f.card to -500_00, f.food to 500_00, title = "Dinner")
        val b = spend(LocalDate.of(2026, 11, 20), f.cash to -200_00, f.food to 200_00)
        val c = spend(LocalDate.of(2026, 12, 3), f.cash to -900_00, f.transport to 900_00, title = "Airport cab")
        assertEquals(listOf(c, a), list(TxnFilter(period = PeriodFilter.THIS_MONTH)).items.map { it.id })
        assertEquals(listOf(b), list(TxnFilter(period = PeriodFilter.LAST_MONTH)).items.map { it.id })
        // Account AND category: cash, on Food.
        assertEquals(listOf(b), list(TxnFilter(accounts = setOf(f.cash), categories = setOf(f.food))).items.map { it.id })
        // A parent category includes its sub-categories (Transport holds Cab).
        val transportParent = runBlocking { f.db.operationsDao().allCategories().single { it.bucketId == f.transport }.parentId!! }
        assertEquals(listOf(c), list(TxnFilter(categories = setOf(transportParent))).items.map { it.id })
        assertEquals(listOf(c, a), list(TxnFilter(minAmount = 300_00)).items.map { it.id })
        assertEquals(listOf(c), list(TxnFilter(text = "airport")).items.map { it.id })
        val first = list(limit = 2)
        assertEquals(listOf(c, a), first.items.map { it.id })
        assertTrue(first.hasMore)
        assertFalse(list(limit = 3).hasMore)
    }

    @Test fun listRefreshesWhenTheLedgerChanges() = runBlocking {
        val seen = MutableStateFlow(-1)
        val job = launch(Dispatchers.Default) { data.list(TxnFilter(), cal, today, 200).collect { seen.value = it.items.size } }
        withTimeout(5_000) { seen.first { it == 0 } }
        spend(today, f.cash to -100, f.food to 100)
        withTimeout(5_000) { seen.first { it == 1 } } // the same collection saw the change
        job.cancel()
    }

    @Test fun detailShowsPartsHistoryAndRefunds() = runBlocking {
        val mall = spend(LocalDate.of(2026, 12, 14), f.card to -3000_00, f.shopping to 1800_00, f.shantanu to 1200_00, title = "Mall")
        f.ledger.update(mall, f.ledger.draftOf(mall).copy(title = "Phoenix Mall"))
        val refund = f.ledger.createRefund(
            mall,
            TxnDraft(TxnKind.REFUND, LocalDate.of(2026, 12, 15), listOf(LineDraft(f.shopping, -300_00), LineDraft(f.card, 300_00))),
        )
        val d = data.detail(mall).first()!!
        assertEquals("Phoenix Mall", d.headline)
        assertEquals(3000_00L, d.size)
        assertEquals(listOf("HDFC card"), d.from.map { it.name })
        assertEquals(listOf("Shopping" to 1800_00L, "Shantanu" to 1200_00L), d.to.map { it.name to it.amount })
        assertEquals(listOf(RevisionAction.CREATED, RevisionAction.EDITED), d.history.map { it.action })
        assertTrue(d.canUndo)
        assertTrue(d.canEdit)
        assertEquals(listOf(refund), d.refunds.map { it.id })
        assertEquals(mall, data.detail(refund).first()!!.refundOf!!.id)
        assertNull(data.detail(999).first())
        val private = spend(today, f.secret to -1, f.food to 1)
        assertNull(data.detail(private).first()) // hidden until private accounts are shown (thread 9)
    }

    @Test fun bulkEditThenUndoPutsEverythingBack() = runBlocking {
        val a = spend(LocalDate.of(2026, 12, 2), f.card to -500_00, f.food to 500_00)
        val b = spend(LocalDate.of(2026, 12, 3), f.cash to -200_00, f.food to 200_00)
        val c = spend(LocalDate.of(2026, 12, 4), f.cash to -100_00, f.shopping to 100_00)
        val changed = data.bulkEdit(listOf(a, b, c), BulkChange(replaceBuckets = mapOf(f.food to f.shopping)))
        assertEquals(listOf(a, b), changed)
        assertEquals(listOf(a, b, c), list(TxnFilter(categories = setOf(f.shopping))).items.map { it.id }.sorted())
        data.undoLast(changed)
        assertEquals(listOf(a, b), list(TxnFilter(categories = setOf(f.food))).items.map { it.id }.sorted())
    }

    @Test fun binRestoreAndDeleteForever() = runBlocking {
        val a = spend(LocalDate.of(2026, 12, 2), f.card to -500_00, f.food to 500_00)
        val b = spend(LocalDate.of(2026, 12, 3), f.cash to -200_00, f.food to 200_00)
        data.moveToBin(listOf(a, b))
        assertEquals(emptyList<Long>(), list().items.map { it.id })
        assertEquals(setOf(a, b), data.bin().first().map { it.id }.toSet())
        assertTrue(data.detail(a).first()!!.inBin)
        data.restore(listOf(a))
        assertEquals(listOf(a), list().items.map { it.id })
        data.deleteForever(listOf(b))
        assertEquals(emptyList<Long>(), data.bin().first())
        assertNull(data.detail(b).first())
        // A live one cannot be deleted for good: it has to go to the bin first. Nothing changes.
        assertFailsWith<LedgerException> { data.deleteForever(listOf(a)) }
        assertEquals(listOf(a), list().items.map { it.id })
    }

    @Test fun choicesListEverythingFiltersCanName() = runBlocking {
        val names = data.choices().buckets.map { it.name }.toSet()
        assertTrue(names.containsAll(listOf("HDFC card", "Food", "Shantanu")))
        assertFalse("Private savings" in names)
    }
}
