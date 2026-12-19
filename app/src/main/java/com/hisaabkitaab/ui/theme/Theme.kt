package com.hisaabkitaab.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.money.AmountFormat
import com.hisaabkitaab.settings.ThemeChoice

/** Rounded corners from the sample screens: 8 for fields, 16 for cards, 28 for sheets. */
internal val HkShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** How amounts are written on screen; follows the number style setting. */
val LocalAmountFormat = staticCompositionLocalOf { AmountFormat() }

/** Whether [choice] means dark right now. */
@Composable
fun ThemeChoice.isDark(): Boolean = when (this) {
    ThemeChoice.DARK -> true
    ThemeChoice.LIGHT -> false
    ThemeChoice.FOLLOW_PHONE -> isSystemInDarkTheme()
}

/**
 * The app's look. Dark by default (Anubhab, 18 Dec 2026); light and "follow the phone" are
 * settings. [amountFormat] carries the number style setting to every [AmountText].
 */
@Composable
fun HisaabKitaabTheme(
    dark: Boolean = true,
    amountFormat: AmountFormat = AmountFormat(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalHkColors provides if (dark) DarkHk else LightHk,
        LocalAmountFormat provides amountFormat,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = HkTypography,
            shapes = HkShapes,
            content = content,
        )
    }
}

/** Shortcuts for the app's own colours. */
object HkTheme {
    val colors: HkColors
        @Composable @ReadOnlyComposable
        get() = LocalHkColors.current
}
