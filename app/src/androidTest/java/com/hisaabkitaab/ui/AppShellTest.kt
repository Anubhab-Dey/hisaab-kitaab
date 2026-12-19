package com.hisaabkitaab.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.settings.AppSettings
import com.hisaabkitaab.settings.ThemeChoice
import com.hisaabkitaab.ui.shell.AppShell
import com.hisaabkitaab.ui.theme.HisaabKitaabTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app's frame on its own, without the database: tabs, back, Add, Appearance, large text. */
@RunWith(AndroidJUnit4::class)
class AppShellTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var settings by mutableStateOf(AppSettings())
    private val themeChanges = mutableListOf<ThemeChoice>()

    private fun show(fontScale: Float = 1f) = compose.setContent {
        DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
            HisaabKitaabTheme(dark = settings.theme != ThemeChoice.LIGHT, amountFormat = settings.amountFormat) {
                AppShell(
                    settings = settings,
                    onThemeChange = { themeChanges += it; settings = settings.copy(theme = it) },
                    versionName = "test",
                    showDesignPreview = true,
                )
            }
        }
    }

    private fun tab(label: String) = compose.onNodeWithText(label)

    private fun pressBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test fun everyTabOpensAndBackReturnsHome() {
        show()
        compose.onNodeWithText("Hisaab Kitaab").assertIsDisplayed()
        tab("Transactions").performClick()
        compose.onNodeWithText("No transactions yet").assertIsDisplayed()
        tab("People").performClick()
        compose.onNodeWithText("No one here yet").assertIsDisplayed()
        tab("More").performClick()
        compose.onNodeWithText("Quiet by default").performScrollTo().assertIsDisplayed()
        pressBack()
        compose.onNodeWithText("Hisaab Kitaab").assertIsDisplayed()
    }

    @Test fun plansTabStaysHiddenUntilPhase3() {
        show()
        assertEquals(0, compose.onAllNodes(hasText("Plans")).fetchSemanticsNodes().size)
    }

    @Test fun addOpensTheSheetAndTheKeypadWorksOutSums() {
        show()
        compose.onNodeWithText("Add").performClick()
        compose.onNodeWithText("New transaction").assertIsDisplayed()
        listOf("4", "5", "0", "plus", "1", "2", "0").forEach {
            compose.onNodeWithContentDescription(it, useUnmergedTree = false).performScrollTo().performClick()
        }
        compose.onNodeWithText("= ₹570.00").assertExists()
        compose.onNodeWithContentDescription("equals 570 rupees").assertExists()
        compose.onNodeWithContentDescription("Close").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("New transaction")).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun appearanceSavesTheChoiceAndBackLeavesTheScreen() {
        show()
        tab("More").performClick()
        // Scrolled to first: the Bin row (thread 6) can push it below the bottom bar on some phones.
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        compose.onNodeWithText("Dark").assertIsSelected()
        compose.onNodeWithText("Light").performClick()
        compose.onNodeWithText("Light").assertIsSelected()
        assertEquals(listOf(ThemeChoice.LIGHT), themeChanges)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Quiet by default").performScrollTo().assertIsDisplayed()
    }

    @Test fun laterScreensSayWhatIsComing() {
        show()
        // Search arrived in thread 6 and Accounts in thread 7, so this checks a screen that is still to come.
        tab("More").performClick()
        compose.onNodeWithText("Back up to a file").performScrollTo().performClick()
        compose.onNodeWithText("Arrives in an upcoming build").assertIsDisplayed()
        pressBack()
        compose.onNodeWithText("Quiet by default").performScrollTo().assertIsDisplayed()
    }

    @Test fun searchOpensWithoutDataAndBackReturns() {
        show()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNodeWithText("Find any transaction").assertIsDisplayed()
        pressBack()
        compose.onNodeWithText("Hisaab Kitaab").assertIsDisplayed()
    }

    /** At the largest text size the bar, the Add button and the menu still show and work. */
    @Test fun worksAtDoubleTextSize() {
        show(fontScale = 2f)
        compose.onNodeWithText("Add").assertIsDisplayed()
        tab("Transactions").assertIsDisplayed()
        tab("More").performClick()
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        compose.onNodeWithText("Follow the phone").performScrollTo().performClick()
        assertEquals(listOf(ThemeChoice.FOLLOW_PHONE), themeChanges)
    }

    @Test fun designPreviewShowsSpokenAmounts() {
        show()
        tab("More").performClick()
        compose.onNodeWithText("Design preview").performScrollTo().performClick()
        compose.onNodeWithContentDescription("124300 rupees").assertExists()
        compose.onNodeWithContentDescription("400 rupees, owes you").assertExists()
        compose.onNodeWithContentDescription("750 rupees 50 paise, you owe").assertExists()
    }
}
