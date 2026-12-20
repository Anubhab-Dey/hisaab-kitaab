package com.hisaabkitaab.ui

import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.printToString

/**
 * [ComposeTestRule.waitUntil], but a timeout fails with what was on screen (every root's merged
 * tree, with bounds), so a failure on CI says why without guessing (lesson in
 * docs/decisions/0013 and project memory: evidence before fixes).
 */
fun ComposeTestRule.waitOrDump(what: String, timeoutMillis: Long = 5_000, condition: () -> Boolean) {
    try {
        waitUntil(timeoutMillis, condition)
    } catch (e: ComposeTimeoutException) {
        val screen = runCatching { onAllNodes(isRoot()).printToString(maxDepth = Int.MAX_VALUE) }.getOrElse { "(no tree: $it)" }
        throw AssertionError("Waited ${timeoutMillis}ms for $what. On screen:\n$screen", e)
    }
}
