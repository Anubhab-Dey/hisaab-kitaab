package com.hisaabkitaab.ui

import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.printToString

/** Runs [action]; if it fails (an accessibility check, say), the failure says what was on screen. */
fun <T> ComposeTestRule.orDump(what: String, action: () -> T): T = try {
    action()
} catch (e: Throwable) {
    throw AssertionError("$what failed: ${e.message}\nOn screen:\n${screen()}", e)
}

private fun ComposeTestRule.screen(): String =
    runCatching { onAllNodes(isRoot()).printToString(maxDepth = Int.MAX_VALUE) }.getOrElse { "(no tree: $it)" }

/**
 * [ComposeTestRule.waitUntil], but a timeout fails with what was on screen (every root's merged
 * tree, with bounds), so a failure on CI says why without guessing (lesson in
 * docs/decisions/0013 and project memory: evidence before fixes).
 */
fun ComposeTestRule.waitOrDump(what: String, timeoutMillis: Long = 5_000, condition: () -> Boolean) {
    try {
        waitUntil(timeoutMillis, condition)
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("Waited ${timeoutMillis}ms for $what. On screen:\n${screen()}", e)
    }
}
