package com.hisaabkitaab.ui

import android.os.SystemClock
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick

/**
 * Waits until the one node [matcher] finds has stayed in the same place on screen for
 * [stillMillis]. A bottom sheet opens in its own window: on the slower API 26 emulator the sheet
 * and its window can still be moving or being sized after the test thinks the app is idle, and a
 * tap then misses (it lands on the shade and closes the sheet, or on the wrong key). The place is
 * taken on screen, so a window that moves or is resized counts as moving.
 */
fun ComposeTestRule.waitStill(matcher: SemanticsMatcher, timeoutMillis: Long = 5_000, stillMillis: Long = 250) {
    var last: List<Float>? = null
    var since = 0L
    var seen = "nothing yet"
    try {
        waitUntil(timeoutMillis) {
            val nodes = onAllNodes(matcher).fetchSemanticsNodes()
            val node = nodes.singleOrNull()
            seen = "${nodes.size} node(s)"
            val now = node?.let {
                val p = it.positionOnScreen
                listOf(p.x, p.y, it.size.width.toFloat(), it.size.height.toFloat())
            }
            val clock = SystemClock.uptimeMillis()
            if (now == null || now != last) { last = now; since = clock }
            now != null && clock - since >= stillMillis
        }
    } catch (e: Throwable) {
        throw AssertionError("${matcher.description} did not settle: $seen, last at $last", e)
    }
}

/** Taps the one node [matcher] finds once it has stopped moving (see [waitStill]). */
fun ComposeTestRule.tapWhenStill(matcher: SemanticsMatcher) {
    waitStill(matcher)
    onNode(matcher).performClick()
}
