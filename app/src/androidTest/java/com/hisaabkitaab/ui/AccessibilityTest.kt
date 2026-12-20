package com.hisaabkitaab.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityValidator
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.entry.AppEntryData
import com.hisaabkitaab.home.AppHomeData
import com.hisaabkitaab.ledger.LedgerFixture
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.TxnDraft
import com.hisaabkitaab.manage.AppManageData
import com.hisaabkitaab.settings.AppSettings
import com.hisaabkitaab.txns.AppTxnData
import com.hisaabkitaab.ui.shell.AppShell
import com.hisaabkitaab.ui.theme.HisaabKitaabTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * The TalkBack and large-text pass (phase 1 plan, thread 10), over the main screens with real data.
 *
 * Google's Accessibility Test Framework runs on the whole screen at every tap: each control has
 * something TalkBack can say, touch targets are big enough, text has enough contrast, and no two
 * controls sit on top of each other. At the largest font scale Android offers (2x), it also checks
 * that no text is cut off: a text whose box is shorter than its lines.
 *
 * Both themes are walked; dark is the default (decision 0006).
 */
@RunWith(AndroidJUnit4::class)
class AccessibilityTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var f: LedgerFixture
    private val today = LocalDate.now()

    @Before fun setUp() = runBlocking {
        f = LedgerFixture().seedBuckets()
        f.ledger.create(TxnDraft(TxnKind.SPEND, today, listOf(LineDraft(f.card, -450_00), LineDraft(f.food, 450_00)), title = "Chai and samosa"))
        f.ledger.create(
            TxnDraft(
                TxnKind.SPEND, today,
                listOf(LineDraft(f.card, -3_000_00), LineDraft(f.shopping, 2_000_00), LineDraft(f.shantanu, 1_000_00)),
                title = "Shoes, partly for Shantanu",
            ),
        )
        f.ledger.create(TxnDraft(TxnKind.INCOME, today.withDayOfMonth(1), listOf(LineDraft(f.bank, 85_000_00), LineDraft(f.salary, -85_000_00)), title = "Salary"))
        Unit
    }

    private fun show(fontScale: Float, dark: Boolean) {
        compose.enableAccessibilityChecks(AccessibilityValidator().setRunChecksFromRootView(true))
        val manage = AppManageData({ f.db }, flowOf(f.db), f.clock)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                HisaabKitaabTheme(dark = dark, amountFormat = AppSettings().amountFormat) {
                    AppShell(
                        settings = AppSettings(), onThemeChange = {}, versionName = "test", showDesignPreview = false,
                        entryData = AppEntryData({ f.db }, flowOf(f.db), receiptStore = null, clock = f.clock),
                        txnData = AppTxnData({ f.db }, flowOf(f.db), f.clock),
                        manageData = manage,
                        homeData = AppHomeData({ f.db }, flowOf(f.db), manage),
                    )
                }
            }
        }
    }

    private val problems = mutableListOf<String>()

    /**
     * Waits until [text] is on screen. At 2x text a list may show only its first row, and a lazy
     * list does not build rows that are off screen, so it scrolls the list to the text too.
     */
    private fun waitFor(text: String) = compose.waitOrDump("“$text”") {
        val match = hasText(text, substring = true)
        compose.onAllNodes(match).fetchSemanticsNodes().isNotEmpty() || run {
            val lists = compose.onAllNodes(hasScrollToIndexAction())
            (0 until lists.fetchSemanticsNodes().size).forEach { i -> runCatching { lists[i].performScrollToNode(match) } }
            compose.onAllNodes(match).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun tap(text: String) {
        waitFor(text)
        compose.orDump("Tapping “$text”") { compose.onAllNodes(hasText(text)).onFirst().performScrollTo().performClick() }
        compose.waitForIdle()
    }

    /** A bottom-bar tab: the clickable node with that name (a screen may show the word too). */
    private fun tab(name: String) {
        compose.orDump("Tapping the $name tab") { compose.onAllNodes(hasText(name) and hasClickAction()).onFirst().performClick() }
        compose.waitForIdle()
    }

    private fun back() {
        compose.orDump("Tapping Back") { compose.onNodeWithContentDescription("Back").performClick() }
        compose.waitForIdle()
    }

    /** Notes every text on screen whose box is shorter than its lines need, i.e. cut off. */
    private fun noteCutText(screen: String) {
        compose.waitForIdle()
        fun visit(n: SemanticsNode) {
            val layout = n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.let { get ->
                mutableListOf<TextLayoutResult>().also { get(it) }.firstOrNull()
            }
            if (layout != null && layout.size.height + 1 < layout.multiParagraph.height) {
                val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
                problems += "$screen: “$text” is cut off (${layout.size.height}px of ${layout.multiParagraph.height.toInt()}px)"
            }
            n.children.forEach(::visit)
        }
        compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().forEach(::visit)
    }

    private fun walk(fontScale: Float, dark: Boolean) {
        show(fontScale, dark)
        waitFor("so far"); noteCutText("Home")
        tab("Transactions"); waitFor("Chai and samosa"); noteCutText("Transactions")
        tap("Chai and samosa"); waitFor("Edit"); noteCutText("Transaction detail")
        back()
        tab("People"); waitFor("Shantanu"); noteCutText("People")
        tab("More"); waitFor("Accounts"); noteCutText("More")
        tap("Accounts"); waitFor("SBI savings"); noteCutText("Accounts")
        tap("SBI savings"); waitFor("Check balance"); noteCutText("Account page")
        back(); back()
        tap("Categories and tags"); waitFor("Shopping"); noteCutText("Categories")
        back()
        tap("Your calendar and number style"); waitFor("Month starts on the"); noteCutText("Calendar")
        back()
        tab("Home")
        compose.orDump("Tapping Add") { compose.onAllNodes(hasText("Add") and hasClickAction()).onFirst().performClick() }
        compose.waitOrDump("the 7 key") { compose.onAllNodes(hasContentDescription("7")).fetchSemanticsNodes().isNotEmpty() }
        compose.orDump("Tapping the 7 key") { compose.onNodeWithContentDescription("7").performClick() }
        noteCutText("Add sheet")
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test fun normalTextDarkTheme() = walk(fontScale = 1f, dark = true)

    @Test fun largestTextDarkTheme() = walk(fontScale = 2f, dark = true)

    @Test fun largestTextLightTheme() = walk(fontScale = 2f, dark = false)
}
