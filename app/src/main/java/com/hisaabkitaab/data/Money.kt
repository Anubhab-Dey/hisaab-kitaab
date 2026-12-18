package com.hisaabkitaab.data

import kotlin.math.absoluteValue

/** Money is always stored as whole paise (Long), never as floating point. */
object Money {
    /** Formats paise in Indian digit grouping, e.g. 12345678 -> "₹1,23,456.78". */
    fun formatInr(paise: Long): String {
        val sign = if (paise < 0) "-" else ""
        val abs = paise.absoluteValue
        val rupees = (abs / 100).toString()
        val fraction = (abs % 100).toString().padStart(2, '0')
        return "$sign₹${groupIndian(rupees)}.$fraction"
    }

    private fun groupIndian(digits: String): String {
        if (digits.length <= 3) return digits
        val last3 = digits.takeLast(3)
        val rest = digits.dropLast(3)
        val pairs = rest.reversed().chunked(2).joinToString(",").reversed()
        return "$pairs,$last3"
    }
}
