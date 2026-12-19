package com.hisaabkitaab.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.entry.AppEntryData
import com.hisaabkitaab.ledger.LedgerFixture
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.TxnDraft
import com.hisaabkitaab.settings.AppSettings
import com.hisaabkitaab.txns.AppTxnData
import com.hisaabkitaab.ui.shell.AppShell
import com.hisaabkitaab.ui.theme.HisaabKitaabTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** The Transactions tab, search, detail, bulk edit and the bin, against a real (in-memory) database. */
@RunWith(AndroidJUnit4::class)
class TransactionsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var f: LedgerFixture
    private val today = LocalDate.now()

    @Before fun setUp() = runBlocking { f = LedgerFixture().seedBuckets(); Unit }

    private fun show() = compose.setContent {
        HisaabKitaabTheme(dark = true, amountFormat = AppSettings().amountFormat) {
            AppShell(
                settings = AppSettings(), onThemeChange = {}, versionName = "test", showDesignPreview = false,
                entryData = AppEntryData({ f.db }, flowOf(f.db), receiptStore = null, clock = f.clock),
                txnData = AppTxnData({ f.db }, flowOf(f.db), f.clock),
            )
        }
    }

    private fun spend(title: String, account: Long, category: Long, amount: Long, day: LocalDate = today) = runBlocking {
        f.ledger.create(TxnDraft(TxnKind.SPEND, day, listOf(LineDraft(account, -amount), LineDraft(category, amount)), title = title))
    }

    private fun waitFor(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty() }

    private fun openTransactions() {
        compose.onNodeWithText("Transactions").performClick()
    }

    @Test fun groupsByDayWithWhatWasSpentAndOpensTheDetail() {
        spend("Chai", f.cash, f.food, 30_00)
        spend("Samosa", f.cash, f.food, 20_00)
        spend("Old shoes", f.card, f.shopping, 1500_00, day = today.minusDays(40))
        show()
        openTransactions()
        waitFor("Chai")
        compose.onNodeWithText("Today", substring = true).assertExists()
        compose.onNodeWithText("₹50", substring = true).assertExists() // today's total
        compose.onNodeWithText("Chai").performClick()
        waitFor("History")
        compose.onNodeWithText("History").performScrollTo()
        compose.onNodeWithText("Added").assertExists()
        compose.onNodeWithText("Cash").assertExists()
    }

    @Test fun thisMonthChipNarrowsTheList() {
        spend("Chai", f.cash, f.food, 30_00)
        spend("Old shoes", f.card, f.shopping, 1500_00, day = today.minusMonths(3))
        show()
        openTransactions()
        waitFor("Old shoes")
        compose.onNodeWithText("This month").performClick()
        waitGone("Old shoes")
        compose.onNodeWithText("Chai").assertExists()
    }

    @Test fun searchFindsByWordAndOffersNames() {
        spend("Chai at the station", f.cash, f.food, 30_00)
        spend("Shirt", f.card, f.shopping, 900_00)
        show()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("station")
        waitFor("Chai at the station")
        compose.onNodeWithText("Shirt").assertDoesNotExist()
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("shop")
        waitFor("Show everything for")
        compose.onNodeWithText("Shopping").performClick() // as a filter
        waitFor("Shirt")
        compose.onNodeWithText("Chai at the station").assertDoesNotExist()
    }

    @Test fun longPressChoosesThenBinAndUndo() {
        val chai = spend("Chai", f.cash, f.food, 30_00)
        show()
        openTransactions()
        waitFor("Chai")
        compose.onNodeWithText("Chai").performTouchInput { longClick() }
        waitFor("1 chosen")
        compose.onNodeWithText("Move to bin").performScrollTo().performClick()
        waitFor("Moved 1 transaction to the bin")
        assertNotNull(runBlocking { f.ledger.snapshot(chai)!!.deletedAt })
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { runBlocking { f.ledger.snapshot(chai)!!.deletedAt } == null }
        waitFor("Chai")
    }

    @Test fun bulkTagThenUndo() {
        val a = spend("Chai", f.cash, f.food, 30_00)
        val b = spend("Samosa", f.cash, f.food, 20_00)
        val trip = runBlocking { f.ledger.createTag("Goa trip") }
        show()
        openTransactions()
        waitFor("Chai")
        compose.onNodeWithText("Chai").performTouchInput { longClick() }
        waitFor("1 chosen")
        compose.onNodeWithText("Samosa").performClick()
        waitFor("2 chosen")
        compose.onNodeWithText("Add tag").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Goa trip")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Goa trip").performClick()
        waitFor("Tag added: 2 transactions")
        assertEquals(setOf(trip), runBlocking { f.ledger.draftOf(a).tagIds })
        assertEquals(setOf(trip), runBlocking { f.ledger.draftOf(b).tagIds })
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { runBlocking { f.ledger.draftOf(a).tagIds.isEmpty() && f.ledger.draftOf(b).tagIds.isEmpty() } }
    }

    @Test fun binScreenBringsBack() {
        val chai = spend("Chai", f.cash, f.food, 30_00)
        runBlocking { f.ledger.moveToBin(chai) }
        show()
        openTransactions()
        compose.onNodeWithContentDescription("Bin").performClick()
        waitFor("Chai")
        compose.onNodeWithText("· goes for good", substring = true).assertExists()
        compose.onNodeWithText("Chai").performClick()
        waitFor("In the bin")
        compose.onNodeWithText("Bring back").performScrollTo().performClick()
        compose.waitUntil(5_000) { runBlocking { f.ledger.snapshot(chai)!!.deletedAt } == null }
        waitFor("Brought back")
        assertNull(runBlocking { f.ledger.snapshot(chai)!!.deletedAt })
    }

    @Test fun detailEditOpensTheSheetAndCopyMakesANewOne() {
        spend("Chai", f.cash, f.food, 30_00)
        show()
        openTransactions()
        waitFor("Chai")
        compose.onNodeWithText("Chai").performClick()
        waitFor("Copy")
        compose.onNodeWithText("Copy").performClick()
        waitFor("New transaction")
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("New transaction")).fetchSemanticsNodes().isEmpty() }
        compose.waitUntil(5_000) { runBlocking { f.count("txn") } == 2L }
    }

}
