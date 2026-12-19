package com.hisaabkitaab.data

import java.math.BigDecimal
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

    /**
     * Reads a rupee amount typed by a person, such as "1,23,456.7" or "-50", into paise.
     * Grouping commas are ignored. More than two decimal places is refused rather than
     * rounded, so a typed amount is never silently changed.
     */
    fun parseInr(text: String): Long {
        val cleaned = text.trim().removePrefix("₹").replace(",", "").trim()
        require(cleaned.isNotEmpty()) { "No amount given" }
        val value = try {
            BigDecimal(cleaned)
        } catch (e: NumberFormatException) {
            throw IllegalArgumentException("\"$text\" is not an amount", e)
        }
        require(value.stripTrailingZeros().scale() <= 2) {
            "\"$text\" has more than two decimal places"
        }
        return value.movePointRight(2).longValueExact()
    }

    /** Adds paise amounts, failing loudly instead of wrapping around on overflow. */
    fun sum(amounts: Iterable<Long>): Long = amounts.fold(0L) { acc, it -> Math.addExact(acc, it) }

    /**
     * Splits [total] paise in proportion to [weights], so the parts always add up to [total]
     * exactly. Each part first gets its rounded-down share; the paise left over go one each to
     * the parts with the largest remainders (ties: the earlier part). A negative total is split
     * the same way and every part comes back negative.
     *
     * Example: 10000 split by [1, 1, 1] is [3334, 3333, 3333].
     */
    fun allocate(total: Long, weights: List<Long>): List<Long> {
        require(weights.isNotEmpty()) { "Nothing to split between" }
        require(weights.all { it >= 0 }) { "Weights cannot be negative" }
        val weightSum = sum(weights)
        require(weightSum > 0) { "At least one weight must be above zero" }

        val sign = if (total < 0) -1L else 1L
        val abs = BigDecimal.valueOf(total).abs().toBigInteger()
        val denominator = weightSum.toBigInteger()

        val floors = LongArray(weights.size)
        val remainders = arrayOfNulls<java.math.BigInteger>(weights.size)
        for ((i, w) in weights.withIndex()) {
            val (q, r) = (abs * w.toBigInteger()).divideAndRemainder(denominator)
            floors[i] = q.longValueExact()
            remainders[i] = r
        }
        var leftover = abs.longValueExact() - sum(floors.asList())
        val order = weights.indices.sortedWith(
            compareByDescending<Int> { remainders[it]!! }.thenBy { it },
        )
        for (i in order) {
            if (leftover == 0L) break
            if (weights[i] == 0L) continue
            floors[i] += 1
            leftover -= 1
        }
        check(leftover == 0L) { "Allocation left $leftover paise over" }
        return floors.map { it * sign }
    }

    /** Splits [total] paise into [parts] equal shares that add up exactly. */
    fun splitEqually(total: Long, parts: Int): List<Long> {
        require(parts > 0) { "Cannot split into $parts parts" }
        return allocate(total, List(parts) { 1L })
    }

    private fun Long.toBigInteger(): java.math.BigInteger = java.math.BigInteger.valueOf(this)
}
