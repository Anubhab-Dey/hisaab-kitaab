package com.hisaabkitaab

import com.hisaabkitaab.data.Money
import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyTest {
    @Test fun formatsIndianGrouping() {
        assertEquals("₹1,23,456.78", Money.formatInr(12_345_678))
        assertEquals("₹999.00", Money.formatInr(99_900))
        assertEquals("₹0.05", Money.formatInr(5))
        assertEquals("-₹1,000.00", Money.formatInr(-100_000))
        assertEquals("₹1,00,00,000.00", Money.formatInr(1_000_000_000))
    }
}
