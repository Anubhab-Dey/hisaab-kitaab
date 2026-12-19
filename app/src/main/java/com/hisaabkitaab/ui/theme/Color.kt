package com.hisaabkitaab.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/*
 * The approved v2 look (sample screens canvas, 18 Dec 2026): dark ground, soft cards, one mint
 * accent. No red anywhere: money you owe is amber, money owed to you is mint. Light mode keeps
 * the same roles with darker inks so every text colour passes 4.5:1 on its background.
 */

/** Colours Material's scheme has no slot for. Read with `HkTheme.colors`. */
@Immutable
data class HkColors(
    val isDark: Boolean,
    /** Thin line around cards. */
    val cardBorder: Color,
    /** Background of the bottom bar. */
    val navBar: Color,
    /** Big numbers on the primary-container hero card. */
    val heroText: Color,
    /** Someone owes you; money coming back. Never "good", just a fact. */
    val owedToYou: Color,
    /** You owe someone. Amber, never red: no alarms. */
    val youOwe: Color,
)

internal object DarkTokens {
    val ground = Color(0xFF0F1312)
    val card = Color(0xFF181E1C)
    val cardHigh = Color(0xFF1F2624)
    val border = Color(0xFF28312E)
    val navBar = Color(0xFF151A18)
    val mint = Color(0xFF8FD9BE)
    val onMint = Color(0xFF08251C)
    val mintContainer = Color(0xFF1E3B32)
    val onMintContainer = Color(0xFFC4F2DF)
    val text = Color(0xFFE9EEEB)
    val textMuted = Color(0xFFA4B0AA)
    val outline = Color(0xFF5E6C66)
    val outlineSoft = Color(0xFF4A5752)
    val hero = Color(0xFFF2FBF7)
    val amber = Color(0xFFF3C07A)
    val onAmber = Color(0xFF2E1F05)
    val lilac = Color(0xFFE3A6EE)
}

internal object LightTokens {
    val ground = Color(0xFFF5F7F6)
    val card = Color(0xFFFFFFFF)
    val cardHigh = Color(0xFFEEF2F0)
    val border = Color(0xFFDDE4E1)
    val navBar = Color(0xFFECF1EF)
    val mint = Color(0xFF1D6E55)
    val onMint = Color(0xFFFFFFFF)
    val mintContainer = Color(0xFFCDEEE0)
    val onMintContainer = Color(0xFF0B2C21)
    val text = Color(0xFF16201C)
    val textMuted = Color(0xFF55625C)
    val outline = Color(0xFF7B8A84)
    val outlineSoft = Color(0xFFC3CDC9)
    val hero = Color(0xFF0B2C21)
    val amber = Color(0xFF8C5A00)
    val onAmber = Color(0xFFFFFFFF)
    val lilac = Color(0xFF74348A)
}

internal val DarkScheme: ColorScheme = with(DarkTokens) {
    darkColorScheme(
        primary = mint,
        onPrimary = onMint,
        primaryContainer = mintContainer,
        onPrimaryContainer = onMintContainer,
        secondary = mint,
        onSecondary = onMint,
        secondaryContainer = mintContainer,
        onSecondaryContainer = onMintContainer,
        tertiary = amber,
        onTertiary = onAmber,
        background = ground,
        onBackground = text,
        surface = ground,
        onSurface = text,
        surfaceVariant = card,
        onSurfaceVariant = textMuted,
        surfaceContainerLowest = ground,
        surfaceContainerLow = ground,
        surfaceContainer = card,
        surfaceContainerHigh = cardHigh,
        surfaceContainerHighest = cardHigh,
        surfaceBright = cardHigh,
        surfaceDim = ground,
        inverseSurface = text,
        inverseOnSurface = ground,
        inversePrimary = LightTokens.mint,
        outline = outline,
        outlineVariant = outlineSoft,
        // Errors use the amber, not red: the app never alarms.
        error = amber,
        onError = onAmber,
        errorContainer = Color(0xFF3A2E17),
        onErrorContainer = amber,
        scrim = Color.Black,
    )
}

internal val LightScheme: ColorScheme = with(LightTokens) {
    lightColorScheme(
        primary = mint,
        onPrimary = onMint,
        primaryContainer = mintContainer,
        onPrimaryContainer = onMintContainer,
        secondary = mint,
        onSecondary = onMint,
        secondaryContainer = mintContainer,
        onSecondaryContainer = onMintContainer,
        tertiary = amber,
        onTertiary = onAmber,
        background = ground,
        onBackground = text,
        surface = ground,
        onSurface = text,
        surfaceVariant = card,
        onSurfaceVariant = textMuted,
        surfaceContainerLowest = card,
        surfaceContainerLow = ground,
        surfaceContainer = card,
        surfaceContainerHigh = cardHigh,
        surfaceContainerHighest = cardHigh,
        surfaceBright = card,
        surfaceDim = cardHigh,
        inverseSurface = text,
        inverseOnSurface = ground,
        inversePrimary = DarkTokens.mint,
        outline = outline,
        outlineVariant = outlineSoft,
        error = amber,
        onError = onAmber,
        errorContainer = Color(0xFFF8EBD3),
        onErrorContainer = amber,
        scrim = Color.Black,
    )
}

internal val DarkHk = HkColors(
    isDark = true,
    cardBorder = DarkTokens.border,
    navBar = DarkTokens.navBar,
    heroText = DarkTokens.hero,
    owedToYou = DarkTokens.mint,
    youOwe = DarkTokens.amber,
)

internal val LightHk = HkColors(
    isDark = false,
    cardBorder = LightTokens.border,
    navBar = LightTokens.navBar,
    heroText = LightTokens.hero,
    owedToYou = LightTokens.mint,
    youOwe = LightTokens.amber,
)

internal val LocalHkColors = staticCompositionLocalOf { DarkHk }
