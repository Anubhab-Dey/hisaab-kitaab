package com.hisaabkitaab.entry

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.LedgerFixture
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.TxnDraft
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
import java.time.LocalDate

/** What the add sheet reads: suggestions, lists, forms for editing, and saving through the ledger. */
@RunWith(AndroidJUnit4::class)
class AppEntryDataTest {
    private lateinit var f: LedgerFixture
    private lateinit var data: AppEntryData
    private val day = LocalDate.of(2026, 12, 14)

    @Before fun setUp() = runTest {
        f = LedgerFixture().seedBuckets()
        data = AppEntryData({ f.db }, flowOf(f.db), receiptStore = null, clock = f.clock)
    }

    @After fun tearDown() = f.close()

    private fun spend(vararg lines: Pair<Long, Long>, title: String? = null) =
        TxnDraft(TxnKind.SPEND, day, lines.map { LineDraft(it.first, it.second) }, title = title)

    private suspend fun save(form: EntryForm): Long = data.save(form)

    @Test fun choicesLeaveOutBookkeepingAndPrivateAccounts() = runTest {
        val c = data.choices()
        assertNull(c[f.opening])
        assertNull(c[f.secret])
        assertEquals(ChoiceKind.ACCOUNT, c.kindOf(f.card))
        assertEquals(ChoiceKind.INCOME, c.kindOf(f.salary))
        assertEquals("Transport › Cab", c.label(f.transport))
    }

    @Test fun aNewEntrySuggestsTheLastAccountAndRecentCategories() = runTest {
        assertEquals(Suggestions(), data.suggestions(EntryMode.SPENT, false))
        f.ledger.create(spend(f.cash to -100, f.food to 100))
        f.ledger.create(spend(f.card to -100, f.shopping to 100))
        val s = data.suggestions(EntryMode.SPENT, false)
        assertEquals(f.card, s.account)
        assertEquals(listOf(f.shopping, f.food), s.categories)
        // Income suggests no spending categories, and falls back to the last spending account.
        val income = data.suggestions(EntryMode.RECEIVED, false)
        assertEquals(emptyList<Long>(), income.categories)
        assertEquals(f.card, income.account)
    }

    @Test fun binnedAndPrivateTransactionsSuggestNothing() = runTest {
        val id = f.ledger.create(spend(f.cash to -100, f.food to 100))
        f.ledger.create(spend(f.secret to -100, f.shopping to 100))
        f.ledger.moveToBin(id)
        assertEquals(Suggestions(), data.suggestions(EntryMode.SPENT, false))
        assertEquals(emptyList<TxnSummary>(), data.recent(setOf(TxnKind.SPEND)))
        assertEquals(emptyList<TxnSummary>(), data.recentFlow().first())
    }

    @Test fun thePurchaseForAFriendSavesAndReadsBack() = runTest {
        val form = EntryForm(date = day, amountText = "5000", from = listOf(Part(f.card)), to = listOf(Part(f.shopping), Part(f.shantanu, "2000")), title = "Mall")
        val id = save(form)
        val back = data.formFor(id)!!
        assertEquals(id, back.txnId)
        assertEquals((form.toDraft() as DraftResult.Ready).draft.lines.map { it.bucketId to it.amount },
            (back.toDraft() as DraftResult.Ready).draft.lines.map { it.bucketId to it.amount })
        assertEquals(200000L, f.dao.bucketTotal(f.shantanu))
        val summary = data.recentFlow().first().single()
        assertEquals("Mall", summary.headline)
        assertEquals(500000L, summary.size)
    }

    @Test fun aRefundFormIsLinkedAndKnowsItsPurchase() = runTest {
        val p = f.ledger.create(spend(f.card to -500000, f.shopping to 300000, f.shantanu to 200000))
        val facts = data.purchase(p)!!
        assertEquals(listOf(f.shopping), facts.categories)
        assertEquals(listOf(f.card), facts.paidWith)
        val refund = EntryForm(date = day, amountText = "500")
            .withMode(EntryMode.RECEIVED).withRefund(true)
            .copy(refundOf = p, from = listOf(Part(f.shopping)), to = listOf(Part(f.card)))
        val r = save(refund)
        assertEquals(p, f.db.operationsDao().purchaseOf(r))
        assertEquals(p, data.formFor(r)!!.refundOf)
        // Only a spend is a purchase.
        assertNull(data.purchase(r))
    }

    @Test fun aTransferAndAPayBack() = runTest {
        val t = save(EntryForm(mode = EntryMode.TRANSFER, date = day, amountText = "1000", from = listOf(Part(f.bank)), to = listOf(Part(f.cash))))
        assertEquals(TxnKind.TRANSFER, f.dao.txn(t)!!.kind)
        val back = save(EntryForm(mode = EntryMode.TRANSFER, date = day, amountText = "500", from = listOf(Part(f.shantanu)), to = listOf(Part(f.cash)), payBack = true))
        assertEquals(TxnKind.REPAYMENT, f.dao.txn(back)!!.kind)
        assertEquals(-50000L, f.dao.bucketTotal(f.shantanu))
    }

    @Test fun copyAndTemplatesGiveNewForms() = runTest {
        val id = f.ledger.create(spend(f.card to -2000, f.food to 2000, title = "Chai"))
        val copy = data.copyOf(id, day.plusDays(1))!!
        assertNull(copy.txnId)
        assertEquals(day.plusDays(1), copy.date)
        val t = data.saveTemplate("Chai", (copy.toDraft() as DraftResult.Ready).draft)
        assertEquals(listOf("Chai"), data.templates().map { it.name })
        val fromTemplate = data.formFromTemplate(t, day)!!
        assertEquals("20", fromTemplate.amountText)
        assertEquals(listOf(Part(f.card)), fromTemplate.from)
        data.deleteTemplate(t)
        assertTrue(data.templates().isEmpty())
    }

    @Test fun thingsCreatedFromPickersShowUpInChoices() = runTest {
        val a = data.createAccount("Paytm", AccountType.WALLET)
        val c = data.createCategory("Chai", CategoryDirection.SPENDING)
        val p = data.createPerson("Riya")
        val tag = data.createTag("office")
        val choices = data.choices()
        assertEquals(ChoiceKind.ACCOUNT, choices.kindOf(a))
        assertEquals(AccountType.WALLET, choices[a]!!.accountType)
        assertEquals(ChoiceKind.SPENDING, choices.kindOf(c))
        assertEquals(ChoiceKind.PERSON, choices.kindOf(p))
        assertNotNull(choices.tag(tag))
        assertFalse(data.canAttach)
    }

    @Test fun undoAfterSavingANewEntryMovesItToTheBin() = runTest {
        val id = save(EntryForm(date = day, amountText = "10", from = listOf(Part(f.cash)), to = listOf(Part(f.food))))
        data.undoLast(id)
        assertNotNull(f.dao.txn(id)!!.deletedAt)
        assertEquals(emptyList<TxnSummary>(), data.recentFlow().first())
    }
}
