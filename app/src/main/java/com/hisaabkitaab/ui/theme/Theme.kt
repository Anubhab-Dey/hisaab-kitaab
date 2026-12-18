package com.hisaabkitaab.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Calm, low-contrast palette. Placeholder until the design pass.
private val Light = lightColorScheme(
    primary = Color(0xFF3E5C50),
    background = Color(0xFFFAF7F2),
    surface = Color(0xFFFAF7F2),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA9C8BA),
)

@Composable
fun HisaabKitaabTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        content = content,
    )
}
