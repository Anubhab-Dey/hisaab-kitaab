package com.hisaabkitaab.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.backup.BackupCounts
import com.hisaabkitaab.backup.BackupManifest
import com.hisaabkitaab.backup.DataCare
import com.hisaabkitaab.backup.RestorePreview
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.home.HomeCardKind
import com.hisaabkitaab.home.HomeData
import com.hisaabkitaab.home.HomeLayout
import com.hisaabkitaab.home.HomeOverview
import com.hisaabkitaab.home.MonthSummary
import com.hisaabkitaab.home.RibbonPart
import com.hisaabkitaab.manage.AccountItem
import com.hisaabkitaab.manage.AccountsOverview
import com.hisaabkitaab.manage.PeopleOverview
import com.hisaabkitaab.manage.PersonItem
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.NumberStyle
import com.hisaabkitaab.money.PeriodKind
import com.hisaabkitaab.money.Periods
import com.hisaabkitaab.settings.AppSettings
import com.hisaabkitaab.ui.care.DocumentFiles
import com.hisaabkitaab.ui.care.LocalDocumentFiles
import com.hisaabkitaab.ui.care.OpenSource
import com.hisaabkitaab.ui.care.SaveTarget
import com.hisaabkitaab.ui.shell.AppShell
import com.hisaabkitaab.ui.theme.HisaabKitaabTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.DayOfWeek
import java.time.LocalDate

/** Home, Customise Home, the calendar settings and the backup screens, with fakes behind them. */
@RunWith(AndroidJUnit4::class)
class HomeAndDataScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private class FakeHome : HomeData {
        val layout = MutableStateFlow(HomeLayout.DEFAULT)
        val month = MonthSummary(
            Periods.containing(LocalDate.now(), PeriodKind.MONTH, CalendarPrefs()),
            spent = 760_00, cameIn = 50_000_00,
            parts = listOf(RibbonPart(1, "Shopping", 510_00), RibbonPart(2, "Transport", 250_00)),
        )
        val accounts = AccountsOverview.of(listOf(AccountItem(1, "SBI savings", AccountType.BANK, balance = 1_24_300_00)))
        val people = PeopleOverview.of(listOf(PersonItem(5, "Shantanu", balance = 400_00), PersonItem(6, "Kaushik", balance = -750_00)))

        override fun overview(today: LocalDate, calendar: CalendarPrefs): Flow<HomeOverview> =
            combine(layout, MutableStateFlow(month)) { l, m -> HomeOverview(l, m, accounts, people) }

        override fun layout(): Flow<HomeLayout> = layout
        override suspend fun saveLayout(layout: HomeLayout) { this.layout.value = layout }
    }

    private class FakeCare : DataCare {
        val calls = mutableListOf<String>()
        var undoable = false
        val manifest = BackupManifest(
            formatVersion = 1, schemaVersion = 1, appVersionCode = 9, appVersionName = "0.8.0",
            createdAt = 1_797_000_000_000L, encryption = "none",
            counts = BackupCounts(transactions = 12, accounts = 3, people = 2, receipts = 1),
            accountBalances = mapOf(1L to 5000_00L), files = emptyList(),
        )

        override fun suggestedFileName() = "hisaab-kitaab-test.hkbackup"
        override suspend fun backup(out: OutputStream): BackupManifest { calls += "backup"; out.write(1); return manifest }
        override suspend fun preview(input: InputStream): RestorePreview {
            calls += "preview"
            return RestorePreview(manifest, BackupCounts(transactions = 40, accounts = 4, people = 2, receipts = 0))
        }
        override suspend fun restorePreviewed() { calls += "restore"; undoable = true }
        override suspend fun discardPreviewed() { calls += "discard" }
        override val canUndoRestore: Boolean get() = undoable
        override suspend fun undoRestore(): Boolean { calls += "undo"; undoable = false; return true }
        override suspend fun deleteEverything() { calls += "delete" }
    }

    /** Stands in for the phone's save and open dialogs: the user always picks a file. */
    private class FakeFiles : DocumentFiles {
        val saved = ByteArrayOutputStream()

        @Composable
        override fun rememberSave(onPicked: (SaveTarget?) -> Unit): (String) -> Unit = {
            onPicked(object : SaveTarget {
                override fun open(): OutputStream = saved
                override fun delete() = Unit
            })
        }

        @Composable
        override fun rememberOpen(onPicked: (OpenSource?) -> Unit): () -> Unit = {
            onPicked(OpenSource { ByteArrayInputStream(byteArrayOf(1, 2, 3)) })
        }
    }

    private val home = FakeHome()
    private val care = FakeCare()
    private val files = FakeFiles()
    private var settings by mutableStateOf(AppSettings())

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalDocumentFiles provides files) {
            HisaabKitaabTheme(dark = true, amountFormat = settings.amountFormat) {
                AppShell(
                    settings = settings,
                    onThemeChange = {},
                    versionName = "test",
                    showDesignPreview = false,
                    homeData = home,
                    dataCare = care,
                    onNumberStyleChange = { settings = settings.copy(numberStyle = it) },
                    onCalendarChange = { settings = settings.copy(calendar = it) },
                )
            }
        }
    }

    private fun more(row: String) {
        compose.onNodeWithText("More").performClick()
        compose.onNode(hasText(row) and hasClickAction()).performScrollTo().performClick()
    }

    /**
     * Chooses an option in a picker sheet by its click action, not by a tap at its place: in CI
     * run 50510877073 a tap on "Tuesday" found the row but did not pick it while the sheet was
     * still sliding in. What is tested here is the choice being saved, not the sheet's movement.
     */
    private fun pickInSheet(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText(text) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun waitFor(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun homeShowsTheMonthAccountsAndPeople() {
        show()
        compose.onNodeWithText("₹760.00").assertIsDisplayed()
        compose.onNodeWithText("₹50,000.00").assertIsDisplayed()
        compose.onNodeWithText("Shopping").assertIsDisplayed()
        compose.onNodeWithText("SBI savings").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("₹1,24,300.00").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Kaushik").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("owes you").performScrollTo().assertIsDisplayed()
    }

    @Test fun numberStyleChangesHowHomeWritesAmounts() {
        show()
        more("Your calendar and number style")
        compose.onNodeWithText("International").performClick()
        compose.onNodeWithText("International").assertIsSelected()
        assertEquals(NumberStyle.INTERNATIONAL, settings.numberStyle)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Home").performClick()
        compose.onNodeWithText("₹124,300.00").performScrollTo().assertIsDisplayed()
    }

    @Test fun calendarChoicesAreSaved() {
        show()
        more("Your calendar and number style")
        compose.onNodeWithText("Week starts on").performClick()
        pickInSheet("Tuesday")
        compose.waitUntil(5_000) { settings.calendar.weekStart == DayOfWeek.TUESDAY }
        // The sheet has closed. (Not "Tuesday": the page's own row now says Tuesday too.)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Wednesday")).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Month starts on the").performClick()
        // 31 choices, so the sheet has a search box; typing narrows the list to the one wanted.
        compose.waitUntil(5_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput("25")
        pickInSheet("25th")
        compose.waitUntil(5_000) { settings.calendar.monthStartDay == 25 }
        waitFor("25th (for a salary on that day)")
    }

    @Test fun customiseHomeSwitchesCardsOffAndMovesThem() {
        show()
        compose.onNodeWithContentDescription("Customise Home").performClick()
        compose.onNodeWithContentDescription("Move This month up").assertIsNotEnabled()
        compose.onNode(isToggleable() and hasText("Accounts")).assertIsOn().performClick()
        compose.waitUntil(5_000) { !home.layout.value.isShown(HomeCardKind.ACCOUNTS) }
        compose.onNode(isToggleable() and hasText("Accounts")).assertIsOff()
        compose.onNodeWithContentDescription("Move Between you and others up").performClick()
        compose.waitUntil(5_000) { home.layout.value.cards.map { it.first }.indexOf(HomeCardKind.PEOPLE) == 1 }
        assertEquals(listOf(HomeCardKind.THIS_MONTH, HomeCardKind.PEOPLE), home.layout.value.shown)

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Kaushik").performScrollTo().assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(hasText("SBI savings")).fetchSemanticsNodes().size)
    }

    @Test fun everyCardOffLeavesAWayBack() {
        home.layout.value = HomeCardKind.entries.fold(HomeLayout.DEFAULT) { l, k -> l.setShown(k, false) }
        show()
        compose.onNodeWithText("Home is empty").assertIsDisplayed()
        compose.onNode(hasText("Customise Home") and hasClickAction()).performClick()
        compose.onNodeWithText("Choose what Home shows", substring = true).assertIsDisplayed()
    }

    @Test fun backUpSavesToTheChosenFile() {
        show()
        more("Back up to a file")
        compose.onNodeWithText("Choose where to save").performClick()
        waitFor("Backup saved")
        compose.onNodeWithText("12 transactions, 3 accounts, 2 people, 1 receipt", substring = true).assertIsDisplayed()
        assertEquals(listOf("backup"), care.calls)
        assertEquals(1, files.saved.size())
    }

    @Test fun restoreShowsAPreviewThenRestoresAndUndoes() {
        show()
        more("Restore from a file")
        compose.onNodeWithText("Choose a backup file").performClick()
        waitFor("Restore this backup")
        compose.onNodeWithText("Made by Hisaab Kitaab 0.8.0").assertIsDisplayed()
        compose.onNodeWithText("fewer transactions", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Restore this backup").performScrollTo().performClick()
        waitFor("Restored")
        compose.onNodeWithText("Undo restore").performClick()
        waitFor("Restore undone")
        assertEquals(listOf("preview", "restore", "undo"), care.calls)
    }

    @Test fun cancellingAPreviewForgetsTheFile() {
        show()
        more("Restore from a file")
        compose.onNodeWithText("Choose a backup file").performClick()
        waitFor("Cancel")
        compose.onNodeWithText("Cancel").performScrollTo().performClick()
        waitFor("Choose a backup file")
        compose.waitUntil(5_000) { care.calls == listOf("preview", "discard") }
    }

    @Test fun deleteEverythingAsksFirstThenGoesHome() {
        show()
        more("Delete everything")
        compose.onNode(hasText("Delete everything") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        assertTrue(care.calls.isEmpty())
        compose.onNode(hasText("Delete everything") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Delete everything") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitFor("Everything was deleted")
        assertEquals(listOf("delete"), care.calls)
        compose.onNodeWithText("Hisaab Kitaab").assertIsDisplayed()
    }
}
