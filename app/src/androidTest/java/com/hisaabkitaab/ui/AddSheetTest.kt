package com.hisaabkitaab.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.entry.AppEntryData
import com.hisaabkitaab.txns.AppTxnData
import com.hisaabkitaab.ledger.LedgerFixture
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.TxnDraft
import com.hisaabkitaab.settings.AppSettings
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

/**
 * The add and edit sheet against a real (in-memory) database: the three-tap add, a purchase
 * partly for a friend, a refund, a transfer to an account added on the spot, and an edit.
 */
@RunWith(AndroidJUnit4::class)
class AddSheetTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var f: LedgerFixture
    private lateinit var data: AppEntryData

    @Before fun setUp() = runBlocking {
        f = LedgerFixture().seedBuckets()
        data = AppEntryData({ f.db }, flowOf(f.db), receiptStore = null, clock = f.clock)
    }

    // The database is left open: the screen may still be reading it while the activity closes.

    private fun show() = compose.setContent {
        HisaabKitaabTheme(dark = true, amountFormat = AppSettings().amountFormat) {
            AppShell(
                settings = AppSettings(), onThemeChange = {}, versionName = "test", showDesignPreview = false,
                entryData = data, txnData = AppTxnData({ f.db }, flowOf(f.db), f.clock),
            )
        }
    }

    private fun spend(vararg lines: Pair<Long, Long>, title: String? = null) =
        TxnDraft(TxnKind.SPEND, LocalDate.now(), lines.map { LineDraft(it.first, it.second) }, title = title)

    private fun inside(tag: String, matcher: SemanticsMatcher): SemanticsNodeInteraction =
        compose.onNode(matcher and hasAnyAncestor(hasTestTag(tag)))

    /** Presses keys on the sheet's own keypad. */
    private fun type(vararg keys: String) = keys.forEach {
        val key = hasContentDescription(it) and !hasAnyAncestor(hasTestTag("part-amount"))
        compose.onNode(key).performScrollTo()
        compose.tapWhenStill(key)
    }

    private fun pick(name: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(name) and hasAnyAncestor(hasTestTag("picker"))).fetchSemanticsNodes().isNotEmpty() }
        val before = shown()
        compose.tapWhenStill(hasText(name) and hasAnyAncestor(hasTestTag("picker")))
        compose.waitForIdle()
        trail += "pick $name: before $before; after ${shown()}"
    }

    /** Steps taken, for the failure message. */
    private val trail = mutableListOf<String>()

    /** Every text and description on screen. */
    private fun shown(): List<String> =
        compose.onAllNodes(SemanticsMatcher("anything") { true }, useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { n ->
                val t = n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString { it.text }
                val d = n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null }?.joinToString()
                listOfNotNull(t, d).joinToString(" / ").ifBlank { null }
            }

    private fun save() {
        compose.onNodeWithText("Save").performClick()
        try {
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("New transaction") or hasText("Edit transaction")).fetchSemanticsNodes().isEmpty() }
        } catch (e: Throwable) {
            // Say what the sheet showed, so a failure on a slow emulator can be read from the report.
            throw AssertionError("The sheet stayed open after Save. On screen: ${shown()}\nSteps: ${trail.joinToString("\n")}", e)
        }
    }

    private fun lines(txnId: Long) = runBlocking { f.ledger.draftOf(txnId).lines.map { it.bucketId to it.amount } }

    private fun newest(kind: TxnKind): Long = runBlocking { data.recent(setOf(kind)).first().id }

    @Test fun threeTapsWithTheLastAccountAndARecentCategory() {
        runBlocking { f.ledger.create(spend(f.card to -100, f.food to 100)) }
        show()
        compose.onNodeWithText("Add").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Paid with, HDFC card")).fetchSemanticsNodes().isNotEmpty() }
        type("4", "5", "0")
        compose.onNodeWithText("Food").performScrollTo().performClick()
        save()
        compose.onNodeWithText("Saved").assertExists()
        assertEquals(listOf(f.card to -45000L, f.food to 45000L), lines(newest(TxnKind.SPEND)))
    }

    @Test fun saveSaysWhatIsMissing() {
        show()
        compose.onNodeWithText("Add").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Enter an amount").assertExists()
        type("9")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Choose what you paid with").assertExists()
    }

    @Test fun aPurchasePartlyForAFriend() {
        show()
        compose.onNodeWithText("Add").performClick()
        type("5", "0", "0", "0")
        compose.onNodeWithText("Split").performScrollTo().performClick()
        // Paid with: HDFC card.
        compose.onAllNodes(hasText("Choose") and hasAnyAncestor(hasTestTag("parts")))[0].performScrollTo().performClick()
        pick("HDFC card")
        // For: Shopping, and Shantanu's share.
        compose.onAllNodes(hasText("Choose") and hasAnyAncestor(hasTestTag("parts")))[0].performScrollTo().performClick()
        pick("Shopping")
        inside("parts", hasText("+ Person")).performScrollTo().performClick()
        pick("Shantanu")
        // Parts without an amount share the rest: card, Shopping, Shantanu. Type Shantanu's ₹2,000.
        compose.onAllNodes(hasText("share") and hasAnyAncestor(hasTestTag("parts")))[2].performScrollTo().performClick()
        listOf("2", "0", "0", "0").forEach { compose.tapWhenStill(hasContentDescription(it) and hasAnyAncestor(hasTestTag("part-amount"))) }
        inside("part-amount", hasText("Done")).performClick()
        save()
        assertEquals(
            listOf(f.card to -500000L, f.shopping to 300000L, f.shantanu to 200000L),
            lines(newest(TxnKind.SPEND)),
        )
        assertEquals(200000L, runBlocking { f.dao.bucketTotal(f.shantanu) })
    }

    @Test fun aRefundLinkedToItsPurchase() {
        val purchase = runBlocking { f.ledger.create(spend(f.card to -500000, f.shopping to 300000, f.shantanu to 200000, title = "Mall")) }
        show()
        compose.onNodeWithText("Add").performClick()
        compose.onNodeWithText("Received").performClick()
        compose.onNodeWithText("Refund or cashback").performScrollTo().performClick()
        compose.onNodeWithText("Link it to the purchase").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Mall") and hasAnyAncestor(hasTestTag("txn-picker"))).fetchSemanticsNodes().isNotEmpty() }
        inside("txn-picker", hasText("Mall")).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Of: Mall")).fetchSemanticsNodes().isNotEmpty() }
        type("5", "0", "0")
        save()
        val refund = newest(TxnKind.REFUND)
        assertEquals(listOf(f.shopping to -50000L, f.card to 50000L), lines(refund))
        assertEquals(purchase, runBlocking { f.db.operationsDao().purchaseOf(refund) })
    }

    @Test fun aTransferToAnAccountAddedOnTheSpot() {
        show()
        compose.onNodeWithText("Add").performClick()
        compose.onNodeWithText("Transfer").performClick()
        type("1", "0", "0", "0")
        compose.onNodeWithContentDescription("From, not chosen").performScrollTo().performClick()
        pick("SBI savings")
        compose.onNodeWithContentDescription("To, not chosen").performScrollTo().performClick()
        compose.onNodeWithText("Search or add").performTextInput("Paytm")
        compose.tapWhenStill(hasText("Add “Paytm” as a new account") and hasAnyAncestor(hasTestTag("picker")))
        compose.tapWhenStill(hasText("Wallet") and hasAnyAncestor(isDialog()))
        compose.onNodeWithText("Add account").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("To, Paytm")).fetchSemanticsNodes().isNotEmpty() }
        save()
        val t = newest(TxnKind.TRANSFER)
        val paytm = runBlocking { data.choices().buckets.single { it.name == "Paytm" } }
        assertEquals(AccountType.WALLET, paytm.accountType)
        assertEquals(listOf(f.bank to -100000L, paytm.id to 100000L), lines(t))
    }

    @Test fun editingFromTheListKeepsLineIds() {
        val id = runBlocking { f.ledger.create(spend(f.card to -45000, f.food to 45000, title = "Chai")) }
        val ids = runBlocking { f.ledger.draftOf(id).lines.map { it.id } }
        show()
        compose.onNodeWithText("Transactions").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Chai")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Chai").performClick()
        // A row opens the transaction's detail (thread 6); Edit there opens the sheet.
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Edit")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Edit").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Edit transaction")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Amount, 450")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Amount, 450").performClick()
        type("Clear", "5", "0", "0")
        save()
        compose.onNodeWithText("Changes saved").assertExists()
        assertEquals(listOf(f.card to -50000L, f.food to 50000L), lines(id))
        assertEquals(ids, runBlocking { f.ledger.draftOf(id).lines.map { it.id } })
    }
}
