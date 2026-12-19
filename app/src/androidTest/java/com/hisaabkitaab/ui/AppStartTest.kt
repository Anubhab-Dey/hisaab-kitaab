package com.hisaabkitaab.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.MainActivity
import com.hisaabkitaab.app.HisaabApp
import com.hisaabkitaab.app.StartState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The real app: data opens, the shell draws with its bottom bar, and tabs switch. */
@RunWith(AndroidJUnit4::class)
class AppStartTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun opensDataAndShowsTheShell() {
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Transactions")).fetchSemanticsNodes().isNotEmpty() }
        val app = compose.activity.application as HisaabApp
        assertTrue(app.container.state.value is StartState.Ready)
        compose.onNodeWithText("Transactions").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("No transactions yet")).fetchSemanticsNodes().isNotEmpty() }
    }
}
