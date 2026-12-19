package com.hisaabkitaab.ui.txns

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Shows a short message at the bottom of the screen, with Undo when [undo] is given. The app
 * shell provides the real one; screens shown on their own (tests, previews) get a silent one.
 */
fun interface Messenger {
    fun show(message: String, undo: (suspend () -> Unit)?)
}

val LocalMessenger = staticCompositionLocalOf { Messenger { _, _ -> } }
