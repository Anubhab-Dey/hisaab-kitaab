package com.hisaabkitaab.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick

/**
 * Waits until the one node [matcher] finds has stopped moving: a bottom sheet that is still
 * sliding in moves its keys between a tap's down and up, and on the slower API 26 emulator a
 * tap then lands on the wrong key or is refused. "Still" means the same place over three looks.
 */
fun ComposeTestRule.waitStill(matcher: SemanticsMatcher, timeoutMillis: Long = 5_000) {
    var last: Rect? = null
    var same = 0
    var seen = "nothing yet"
    try {
        waitUntil(timeoutMillis) {
            val nodes = onAllNodes(matcher).fetchSemanticsNodes()
            val now = nodes.singleOrNull()?.boundsInWindow
            seen = "${nodes.size} node(s), at ${nodes.map { it.boundsInWindow }}"
            same = if (now != null && now == last) same + 1 else 0
            last = now
            same >= 2
        }
    } catch (e: Throwable) {
        throw AssertionError("${matcher.description} did not settle: $seen", e)
    }
}

/** Taps the one node [matcher] finds once it has stopped moving (see [waitStill]). */
fun ComposeTestRule.tapWhenStill(matcher: SemanticsMatcher) {
    waitStill(matcher)
    onNode(matcher).performClick()
}
