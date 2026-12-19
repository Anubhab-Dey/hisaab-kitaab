package com.hisaabkitaab.manage

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.AccountSave
import com.hisaabkitaab.ledger.LedgerFixture
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.OpeningChange
import com.hisaabkitaab.ledger.TxnDraft
import com.hisaabkitaab.money.CalendarPrefs
import kotlinx.coroutines.flow.first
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

/** The Accounts, Categories and tags, and People screens' data against a real (in-memory) database. */
@RunWith(AndroidJUnit4::class)
class AppManageDataTest {
    private lateinit var f: LedgerFixture
    private lateinit var data: AppManageData
    private val today = LocalDate.of(2026, 12, 19)
    private val cal = CalendarPrefs()

    @Before fun setUp() = runBlocking {
        f = LedgerFixture().seedBuckets()
        data = AppManageData({ f.db }, flowOf(f.db), f.clock)
    }

    @After fun tearDown() = f.close()

    private fun spend(account: Long, category: Long, amount: Long, day: Int, friend: Long? = null, share: Long = 0) = runBlocking {
        val lines = mutableListOf(LineDraft(account, -amount), LineDraft(category, amount - share))
        if (friend != null) lines += LineDraft(friend, share)
        f.ledger.create(TxnDraft(TxnKind.SPEND, LocalDate.of(2026, 12, day), lines))
    }

    @Test fun accountsShowBalancesAndLeaveOutPrivateOnes() = runBlocking<Unit> {
        data.saveAccount(AccountSave(f.bank, "SBI savings", AccountType.BANK, opening = OpeningChange(10000_00, LocalDate.of(2026, 12, 1))))
        spend(f.bank, f.food, 300_00, 5)
        spend(f.card, f.shopping, 2000_00, 6)
        val o = data.accounts().first()
        val all = o.groups.flatMap { it.items }
        assertFalse(all.any { it.id == f.secret })
        assertEquals(9700_00L, all.first { it.id == f.bank }.balance)
        assertEquals(-2000_00L, all.first { it.id == f.card }.balance)
        assertEquals(7700_00L, o.netWorth)
    }

    @Test fun anAccountPageHasItsHistoryNewestFirstWithRunningBalance() = runBlocking<Unit> {
        data.saveAccount(AccountSave(f.cash, "Cash", AccountType.CASH, opening = OpeningChange(1000_00, LocalDate.of(2026, 12, 1))))
        spend(f.cash, f.food, 100_00, 3)
        spend(f.cash, f.food, 50_00, 4)
        val page = data.account(f.cash, limit = 2).first()!!
        assertEquals(850_00L, page.item.balance)
        assertEquals(OpeningInfo(1000_00, LocalDate.of(2026, 12, 1)), page.opening)
        assertEquals(listOf(-50_00L, -100_00L), page.history.map { it.change })
        assertEquals(listOf(850_00L, 900_00L), page.history.map { it.balanceAfter })
        assertTrue(page.hasMore) // the opening balance is the third row
        assertFalse(page.canDelete)
        assertNull(data.account(f.secret, 10).first()) // private until app lock
    }

    @Test fun checkingTheBalanceAddsAnAdjustmentOnlyWhenItDiffers() = runBlocking<Unit> {
        spend(f.cash, f.food, 100_00, 3)
        assertEquals(-100_00L, data.balanceAsOf(f.cash, today))
        val r = data.reconcile(f.cash, today, 400_00)
        assertEquals(500_00L, r.difference)
        val page = data.account(f.cash, 10).first()!!
        assertEquals(400_00L, page.item.balance)
        assertEquals(today, page.lastCheck!!.onDate)
        assertNull(data.reconcile(f.cash, today, 400_00).adjustTxnId)
    }

    @Test fun peopleShowWhatIsBetweenYou() = runBlocking<Unit> {
        spend(f.card, f.shopping, 3000_00, 14, friend = f.shantanu, share = 1200_00)
        val o = data.people().first()
        assertEquals(listOf("Shantanu", "Kaushik"), o.people.map { it.name })
        assertEquals(1200_00L, o.owedToYou)
        val page = data.person(f.shantanu, 10).first()!!
        assertEquals("Shantanu owes you", page.item.headline)
        assertEquals(listOf(1200_00L), page.history.map { it.change })
        assertTrue(data.person(f.kaushik, 10).first()!!.canDelete)
    }

    @Test fun categoriesShowThisMonthRolledUpAndTags() = runBlocking<Unit> {
        val cab = f.transport
        spend(f.cash, cab, 250_00, 10)
        f.ledger.createTag("Goa")
        val o = data.categories(today, cal).first()
        val transport = o.spending.first { it.choice.name == "Transport" }
        assertEquals(250_00L, transport.monthTotal)
        assertEquals(1, transport.children)
        assertEquals(listOf("Goa"), o.tags.map { it.tag.name })
        val page = data.category(cab, today, cal).first()!!
        assertEquals("Transport › Cab", page.label)
        assertEquals(1, page.txnCount)
        assertEquals(CategoryDirection.SPENDING, page.direction)
    }

    @Test fun splittingACategoryMovesTheChosenLinesAndUndoPutsThemBack() = runBlocking<Unit> {
        spend(f.cash, f.food, 100_00, 3)
        spend(f.cash, f.food, 200_00, 4)
        val groceries = data.createCategory("Groceries", CategoryDirection.SPENDING, f.food, "groceries", null)
        val lines = data.categoryLines(f.food).first()
        assertEquals(listOf(200_00L, 100_00L), lines.map { it.amount }) // newest first
        val log = data.splitCategory(f.food, listOf(lines.first().id), groceries)
        assertEquals(listOf(100_00L), data.categoryLines(f.food).first().map { it.amount })
        assertEquals(listOf(200_00L), data.categoryLines(groceries).first().map { it.amount })
        data.undoMerge(log)
        assertEquals(2, data.categoryLines(f.food).first().size)
    }

    @Test fun mergingPeopleMovesTheMoneyAndCanBeUndone() = runBlocking<Unit> {
        spend(f.card, f.shopping, 1000_00, 14, friend = f.kaushik, share = 500_00)
        val log = data.merge(f.kaushik, f.shantanu)
        val after = data.people().first()
        assertEquals(500_00L, after.people.first { it.id == f.shantanu }.balance)
        assertTrue(after.archived.any { it.id == f.kaushik })
        data.undoMerge(log)
        assertEquals(500_00L, data.people().first().people.first { it.id == f.kaushik }.balance)
    }

    @Test fun aTagsTransactionsCanBeMovedToAnotherTag() = runBlocking<Unit> {
        val goa = f.ledger.createTag("Goa")
        val work = f.ledger.createTag("Work")
        val id = f.ledger.create(TxnDraft(TxnKind.SPEND, today, listOf(LineDraft(f.cash, -50_00), LineDraft(f.food, 50_00)), tagIds = setOf(goa)))
        assertEquals(listOf(id), data.tagTxns(goa).first().map { it.id })
        data.splitTag(goa, listOf(id), work)
        assertEquals(emptyList<Long>(), data.tagTxns(goa).first().map { it.id })
        assertEquals(1, data.tag(work).first()!!.item.txnCount)
    }
}
