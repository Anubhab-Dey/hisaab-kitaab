package com.hisaabkitaab.money

import com.hisaabkitaab.data.db.Coded
import java.math.BigDecimal
import java.math.RoundingMode

/** How digits are grouped. Stored in settings by its [code]. */
enum class NumberStyle(override val code: String) : Coded {
    /** 1,23,45,678.90 and, when compact, 1.23 Cr / 4.5 L / 12 K. */
    INDIAN("indian"),

    /** 12,345,678.90 and, when compact, 12.35 M / 4.5 K. */
    INTERNATIONAL("international"),
}

enum class PaiseDisplay {
    /** ₹1,200.00 */
    ALWAYS,

    /** ₹1,200 but ₹1,200.50 */
    WHEN_NOT_ZERO,

    /** ₹1,201 (rounded half up, for tight spaces only; never for editing). */
    NEVER,
}

/**
 * Turns paise into text for the screen. Formatting never changes a stored amount: it only reads
 * the Long. [Money.formatInr][com.hisaabkitaab.data.Money.formatInr] stays as the fixed Indian
 * style for logs and tests.
 */
data class AmountFormat(
    val style: NumberStyle = NumberStyle.INDIAN,
    val paise: PaiseDisplay = PaiseDisplay.ALWAYS,
    val symbol: Boolean = true,
    /** Short form for cards and charts: ₹1.2 L. Keeps up to two decimals, rounded half up. */
    val compact: Boolean = false,
    /** Put "+" in front of amounts above zero (money coming in). */
    val plusSign: Boolean = false,
) {
    fun format(paise: Long): String {
        val sign = when {
            paise < 0 -> "-"
            paise > 0 && plusSign -> "+"
            else -> ""
        }
        val abs = BigDecimal.valueOf(paise).abs().movePointLeft(2)
        val prefix = if (symbol) "₹" else ""
        val body = if (compact) compactBody(abs) else fullBody(abs)
        return "$sign$prefix$body"
    }

    private fun fullBody(rupees: BigDecimal): String {
        val shown = when (paise) {
            PaiseDisplay.ALWAYS -> rupees.setScale(2, RoundingMode.UNNECESSARY)
            PaiseDisplay.WHEN_NOT_ZERO ->
                if (rupees.remainder(BigDecimal.ONE).signum() == 0) rupees.setScale(0, RoundingMode.UNNECESSARY)
                else rupees.setScale(2, RoundingMode.UNNECESSARY)
            PaiseDisplay.NEVER -> rupees.setScale(0, RoundingMode.HALF_UP)
        }
        val plain = shown.toPlainString()
        val whole = plain.substringBefore('.')
        val fraction = plain.substringAfter('.', "")
        val grouped = group(whole, style)
        return if (fraction.isEmpty()) grouped else "$grouped.$fraction"
    }

    private fun compactBody(rupees: BigDecimal): String {
        val units = when (style) {
            NumberStyle.INDIAN -> listOf("Cr" to 10_000_000L, "L" to 100_000L, "K" to 1_000L)
            NumberStyle.INTERNATIONAL ->
                listOf("B" to 1_000_000_000L, "M" to 1_000_000L, "K" to 1_000L)
        }
        // Pick the largest unit the rounded figure reaches, so 99,999 shows as 1 L, not 100 K.
        for (unit in units) {
            val scaled = rupees.divide(BigDecimal.valueOf(unit.second)).setScale(2, RoundingMode.HALF_UP)
            if (scaled >= BigDecimal.ONE) {
                val text = scaled.stripTrailingZeros().toPlainString()
                val grouped = group(text.substringBefore('.'), style) +
                    text.substringAfter('.', "").let { if (it.isEmpty()) "" else ".$it" }
                return "$grouped ${unit.first}"
            }
        }
        // Under a thousand: whole rupees unless there are paise.
        val small = if (rupees.remainder(BigDecimal.ONE).signum() == 0) rupees.setScale(0) else rupees.setScale(2)
        return small.toPlainString()
    }

    companion object {
        /** Groups whole-number digits: Indian 12,34,567 or international 1,234,567. */
        fun group(digits: String, style: NumberStyle): String {
            if (digits.length <= 3) return digits
            val last3 = digits.takeLast(3)
            val rest = digits.dropLast(3)
            val size = if (style == NumberStyle.INDIAN) 2 else 3
            val head = rest.reversed().chunked(size).joinToString(",").reversed()
            return "$head,$last3"
        }
    }
}
