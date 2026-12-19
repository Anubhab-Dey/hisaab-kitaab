package com.hisaabkitaab.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.hisaabkitaab.R

/** Manrope, bundled in the app (it is offline, so no downloadable fonts). OFL licence in assets. */
val Manrope = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold),
)

/** Digits of equal width, so amounts line up in lists. */
const val TABULAR_FIGURES = "tnum"

private fun style(size: Int, weight: FontWeight, line: Int, tracking: Double = 0.0) = TextStyle(
    fontFamily = Manrope,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp,
)

/**
 * Sizes from the sample screens: 22 sp bold screen titles, 15 sp row titles, 13 sp secondary
 * lines, 14 sp section headings, 40 sp hero amounts. All in sp, so the phone's text size setting
 * scales every one of them.
 */
internal val HkTypography = Typography(
    displayLarge = style(52, FontWeight.Bold, 60, -0.5),
    displayMedium = style(46, FontWeight.Bold, 54, -0.5),
    displaySmall = style(40, FontWeight.Bold, 48, -0.5),
    headlineLarge = style(30, FontWeight.Bold, 38, -0.2),
    headlineMedium = style(26, FontWeight.Bold, 34, -0.2),
    headlineSmall = style(22, FontWeight.Bold, 30, -0.2),
    titleLarge = style(20, FontWeight.Medium, 28),
    titleMedium = style(16, FontWeight.Medium, 24),
    titleSmall = style(14, FontWeight.SemiBold, 20, 0.3),
    bodyLarge = style(15, FontWeight.Medium, 22),
    bodyMedium = style(13, FontWeight.Normal, 19),
    bodySmall = style(12, FontWeight.Normal, 17),
    labelLarge = style(14, FontWeight.SemiBold, 20),
    labelMedium = style(12, FontWeight.SemiBold, 16, 0.2),
    labelSmall = style(11, FontWeight.Medium, 16, 0.2),
)
