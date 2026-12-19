package com.hisaabkitaab.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class PickerLogicTest {
    private val options = listOf("Food", "Fuel", "Eating out", "Household items").map { PickerOption(it, it) }

    @Test fun filterMatchesEveryWordAnyCase() {
        assertEquals(options, filterOptions(options, "  "))
        assertEquals(listOf("Food"), filterOptions(options, "FOO").map { it.value })
        assertEquals(listOf("Eating out"), filterOptions(options, "out eat").map { it.value })
        assertEquals(emptyList<String>(), filterOptions(options, "rent").map { it.value })
    }

    @Test fun dateLabels() {
        val today = LocalDate.of(2026, 12, 19)
        assertEquals("Today", dateLabel(today, today))
        assertEquals("Yesterday", dateLabel(today.minusDays(1), today))
        assertEquals("14 Dec 2026", dateLabel(LocalDate.of(2026, 12, 14), today))
    }
}
