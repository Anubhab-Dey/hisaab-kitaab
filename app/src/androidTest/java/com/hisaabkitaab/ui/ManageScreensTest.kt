package com.hisaabkitaab.ui

import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.entry.AppEntryData
import com.hisaabkitaab.ledger.LedgerFixture
import com.hisaabkitaab.ledger.LedgerQueries
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.TxnDraft
import com.hisaabkitaab.manage.AppManageData
import com.hisaabkitaab.settings.AppSettings
import com.hisaabkitaab.txns.AppTxnData
import com.hisaabkitaab.ui.shell.AppShell
import com.hisaabkitaab.ui.theme.HisaabKitaabTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Accounts, categories and the People tab, against a real (in-memory) database. */
@RunWith(AndroidJUnit4::class)
class ManageScreensTest {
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
                manageData = AppManageData({ f.db }, flowOf(f.db), f.clock),
            )
        }
    }

    private fun waitFor(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty() }

    /** Presses calculator keys. The reconcile sheet scrolls; the amount sheet does not. */
    private fun keys(vararg spoken: String, scroll: Boolean = true) = spoken.forEach {
        // The keypad's sheet opens after the keyboard is put away; on API 29 the first key was
        // looked for before the sheet existed (CI run 50510877073), so wait for the key to be there.
        compose.waitOrDump("the $it key") { compose.onAllNodes(hasContentDescription(it)).fetchSemanticsNodes().isNotEmpty() }
        val key = compose.onNodeWithContentDescription(it)
        (if (scroll) key.performScrollTo() else key).performClick()
    }

    /** Waits (up to 3 s) for the keyboard to show and the page to settle; an emulator without one just goes on. */
    private fun waitForKeyboard() {
        runCatching {
            compose.waitUntil(3_000) {
                ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            }
        }
        compose.waitForIdle()
    }

    private fun openMore(row: String) {
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText(row).performScrollTo().performClick()
    }

    @Test fun addAnAccountWithWhatItHeld() {
        show()
        openMore("Accounts")
        waitFor("SBI savings")
        compose.onNodeWithContentDescription("Add account").performClick()
        waitFor("New account")
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Axis")
        // On API 29 the tap on the amount row sometimes never reached it: twice the screen dump
        // showed the name field still focused (the row's tap clears focus first) and the page
        // scrolled back to the name field, the row at y=759 of 640 (runs 50571448925 and
        // 50573402748, the second after waiting for the keyboard). The focused field pulls itself
        // back into view after our scroll. A person taps what they see, so tap again until the
        // calculator opens, at most three times.
        waitForKeyboard()
        repeat(3) {
            if (compose.onAllNodes(hasContentDescription("5")).fetchSemanticsNodes().isNotEmpty()) return@repeat
            compose.onNodeWithContentDescription("Opening amount, none").performScrollTo().performClick()
            runCatching { compose.waitUntil(2_000) { compose.onAllNodes(hasContentDescription("5")).fetchSemanticsNodes().isNotEmpty() } }
        }
        keys("5", "0", "0", scroll = false)
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Add account").performScrollTo().performClick()
        waitFor("Added Axis")
        waitFor("Axis")
        compose.onNodeWithText("Axis").performScrollTo().performClick()
        waitFor("Opening balance ₹500.00")
    }

    @Test fun checkingTheBalanceAddsAnAdjustment() {
        runBlocking { f.ledger.create(TxnDraft(TxnKind.SPEND, today, listOf(LineDraft(f.bank, -100_00), LineDraft(f.food, 100_00)), title = "Chai")) }
        show()
        openMore("Accounts")
        waitFor("SBI savings")
        compose.onNodeWithText("SBI savings").performScrollTo().performClick()
        waitFor("Check balance")
        compose.onNodeWithText("Check balance").performClick()
        waitFor("Check the balance")
        compose.onNodeWithText("It has").performClick()
        keys("4", "0", "0")
        waitFor("An adjustment of +₹500.00")
        compose.onNodeWithText("Save check").performScrollTo().performClick()
        waitFor("Adjusted by +₹500.00")
        assertEquals(400_00L, runBlocking { LedgerQueries(f.db).balances()[f.bank] })
    }

    @Test fun mergeACategoryThenUndo() {
        show()
        openMore("Categories and tags")
        waitFor("Food")
        compose.onNodeWithText("Food").performClick()
        waitFor("Merge into another")
        compose.onNodeWithText("Merge into another").performScrollTo().performClick()
        waitFor("Merge Food into")
        compose.onNodeWithText("Shopping").performClick()
        compose.onNodeWithText("Merge").performClick()
        waitFor("Merged into Shopping")
        waitGone("Food")
        compose.onNodeWithText("Undo").performClick()
        waitFor("Food")
    }

    @Test fun peopleShowWhatIsOwedAndOfferARepayment() {
        runBlocking {
            f.ledger.create(
                TxnDraft(
                    TxnKind.SPEND, today,
                    listOf(LineDraft(f.card, -3000_00), LineDraft(f.shopping, 1800_00), LineDraft(f.shantanu, 1200_00)),
                    title = "Phoenix Mall",
                ),
            )
        }
        show()
        compose.onNodeWithText("People").performClick()
        waitFor("Owes you")
        compose.onNodeWithText("Shantanu").performClick()
        waitFor("Shantanu owes you")
        compose.onNodeWithText("Phoenix Mall").performScrollTo().assertExists()
        compose.onNodeWithText("Record repayment").performClick()
        waitFor("Paying back")
        compose.onNodeWithText("Paying back").assertExists()
    }
}
