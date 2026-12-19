package com.hisaabkitaab.money

import com.hisaabkitaab.data.Money
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class AmountFormatTest {
    private val indian = AmountFormat()
    private val intl = AmountFormat(style = NumberStyle.INTERNATIONAL)

    @Test fun lakhAndCroreGrouping() {
        assertEquals("₹0.00", indian.format(0))
        assertEquals("₹999.99", indian.format(99_999))
        assertEquals("₹1,000.00", indian.format(1_000_00))
        assertEquals("₹1,23,456.78", indian.format(12_345_678))
        assertEquals("₹12,34,56,789.00", indian.format(12_34_56_789_00))
        assertEquals("-₹5,000.50", indian.format(-5_000_50))
    }

    @Test fun internationalGrouping() {
        assertEquals("₹123,456.78", intl.format(12_345_678))
        assertEquals("₹123,456,789.00", intl.format(123_456_789_00))
    }

    @Test fun paiseOptions() {
        val whenNotZero = AmountFormat(paise = PaiseDisplay.WHEN_NOT_ZERO)
        assertEquals("₹1,200", whenNotZero.format(1_200_00))
        assertEquals("₹1,200.50", whenNotZero.format(1_200_50))
        val never = AmountFormat(paise = PaiseDisplay.NEVER)
        assertEquals("₹1,201", never.format(1_200_50))
        assertEquals("₹1,200", never.format(1_200_49))
        assertEquals("-₹1,201", never.format(-1_200_50))
    }

    @Test fun signAndSymbol() {
        assertEquals("+₹50.00", AmountFormat(plusSign = true).format(50_00))
        assertEquals("1,23,456.78", AmountFormat(symbol = false).format(12_345_678))
    }

    @Test fun compactIndian() {
        val c = AmountFormat(compact = true)
        assertEquals("₹450", c.format(450_00))
        assertEquals("₹450.50", c.format(450_50))
        assertEquals("₹1.2 K", c.format(1_200_00))
        assertEquals("₹45 K", c.format(45_000_00))
        assertEquals("₹1.5 L", c.format(1_50_000_00))
        assertEquals("₹1 L", c.format(99_999_00)) // rounds up into the next unit
        assertEquals("₹2.35 Cr", c.format(2_34_56_789_00))
        assertEquals("₹1,234 Cr", c.format(1_234_00_00_000_00))
        assertEquals("-₹3 L", c.format(-3_00_000_00))
    }

    @Test fun compactInternational() {
        val c = AmountFormat(style = NumberStyle.INTERNATIONAL, compact = true)
        assertEquals("₹150 K", c.format(1_50_000_00))
        assertEquals("₹23.46 M", c.format(2_34_56_789_00))
        assertEquals("₹1.23 B", c.format(1_234_000_000_00))
    }

    @Test fun matchesTheOriginalIndianFormatterEverywhere() {
        val r = Random(7)
        repeat(5_000) {
            val p = r.nextLong(-1_000_000_000_000L, 1_000_000_000_000L)
            assertEquals(Money.formatInr(p), indian.format(p))
        }
    }

    @Test fun storedCodesArePinned() {
        assertEquals(listOf("indian", "international"), NumberStyle.entries.map { it.code })
    }
}
