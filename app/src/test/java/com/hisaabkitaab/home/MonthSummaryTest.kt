package com.hisaabkitaab.home

import com.hisaabkitaab.entry.BucketChoice
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.money.Period
import com.hisaabkitaab.money.PeriodKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MonthSummaryTest {
    private val december = Period(PeriodKind.MONTH, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))

    private fun spending(id: Long, name: String, parent: Long? = null, archived: Boolean = false) =
        BucketChoice(id, ChoiceKind.SPENDING, name, archived = archived, parentId = parent, colour = "peach")

    private val categories = listOf(
        spending(1, "Food"), spending(2, "Groceries", parent = 1), spending(3, "Household"),
        spending(4, "Clothes"), spending(5, "Travel"), spending(6, "Hobby"), spending(7, "Gifts", archived = true),
        BucketChoice(10, ChoiceKind.INCOME, "Salary"), BucketChoice(11, ChoiceKind.INCOME, "Interest"),
        BucketChoice(20, ChoiceKind.ACCOUNT, "Cash"), BucketChoice(30, ChoiceKind.PERSON, "Kaushik"),
    )

    @Test fun spentAndCameInComeFromCategoriesOnly() {
        // Income is stored negative; accounts and people are never counted, so a friend's share is not spending.
        val s = MonthSummary.of(december, mapOf(1L to 500_00L, 3L to 200_00L, 10L to -50_000_00L, 11L to -120_00L, 20L to -999_00L, 30L to 300_00L), categories)
        assertEquals(700_00L, s.spent)
        assertEquals(50_120_00L, s.cameIn)
    }

    @Test fun subCategoriesCountTowardsTheirTopCategoryOnTheRibbon() {
        val s = MonthSummary.of(december, mapOf(1L to 100_00L, 2L to 400_00L, 3L to 300_00L), categories)
        assertEquals(listOf("Food" to 500_00L, "Household" to 300_00L), s.parts.map { it.name to it.amount })
        assertEquals(800_00L, s.ribbonTotal)
    }

    @Test fun pastFourNamedBandsTheRestIsOther() {
        val totals = mapOf(1L to 600_00L, 3L to 500_00L, 4L to 400_00L, 5L to 300_00L, 6L to 200_00L, 7L to 100_00L)
        val s = MonthSummary.of(december, totals, categories)
        assertEquals(listOf("Food", "Household", "Clothes", "Travel", "Other"), s.parts.map { it.name })
        assertEquals(300_00L, s.parts.last().amount)
        assertTrue(s.parts.last().isOther)
        assertEquals(2100_00L, s.spent)
    }

    @Test fun aCategoryWhereRefundsOutweighSpendingLowersSpentButHasNoBand() {
        val s = MonthSummary.of(december, mapOf(1L to 500_00L, 4L to -200_00L), categories)
        assertEquals(300_00L, s.spent)
        assertEquals(listOf("Food"), s.parts.map { it.name })
    }

    @Test fun equalAmountsAreOrderedByName() {
        val s = MonthSummary.of(december, mapOf(5L to 100_00L, 4L to 100_00L), categories)
        assertEquals(listOf("Clothes", "Travel"), s.parts.map { it.name })
    }

    @Test fun aLoopInTheParentsDoesNotHang() {
        val looped = listOf(spending(1, "A", parent = 2), spending(2, "B", parent = 1))
        val s = MonthSummary.of(december, mapOf(1L to 100_00L), looped)
        assertEquals(100_00L, s.spent)
        assertEquals(1, s.parts.size)
    }

    @Test fun anEmptyMonthIsEmpty() {
        val s = MonthSummary.of(december, emptyMap(), categories)
        assertTrue(s.isEmpty)
        assertTrue(s.parts.isEmpty())
    }
}
