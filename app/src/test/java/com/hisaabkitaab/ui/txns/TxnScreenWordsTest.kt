package com.hisaabkitaab.ui.txns

import com.hisaabkitaab.entry.BucketChoice
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.entry.EntryChoices
import com.hisaabkitaab.txns.KindFilter
import com.hisaabkitaab.txns.PeriodFilter
import com.hisaabkitaab.txns.TxnFilter
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TxnScreenWordsTest {
    private val today = LocalDate.of(2026, 12, 19)

    @Test fun dayHeadersReadNaturally() {
        assertEquals("Today, 19 Dec", dayHeader(today, today))
        assertEquals("Yesterday, 18 Dec", dayHeader(today.minusDays(1), today))
        assertEquals("Wed, 16 Dec", dayHeader(LocalDate.of(2026, 12, 16), today))
        assertEquals("Thu, 18 Dec 2025", dayHeader(LocalDate.of(2025, 12, 18), today))
    }

    @Test fun eachActiveChipRemovesOnlyItself() {
        val choices = EntryChoices(
            listOf(BucketChoice(1, ChoiceKind.ACCOUNT, "HDFC"), BucketChoice(2, ChoiceKind.SPENDING, "Food"), BucketChoice(3, ChoiceKind.PERSON, "Kaushik")),
            emptyList(),
        )
        val f = TxnFilter(
            period = PeriodFilter.CUSTOM, from = LocalDate.of(2026, 1, 1), to = LocalDate.of(2026, 1, 31),
            kinds = setOf(KindFilter.SPENT), accounts = setOf(1), categories = setOf(2), people = setOf(3), minAmount = 100_00,
        )
        val chips = activeChips(f, choices) { "₹" + it / 100 }
        assertEquals(listOf("1 Jan 2026 – 31 Jan 2026", "Spent", "HDFC", "Food", "With Kaushik", "₹100 or more"), chips.map { it.label })
        assertEquals(f.copy(accounts = emptySet()), chips[2].without)
        assertEquals(f.copy(minAmount = null), chips[5].without)
        assertEquals("Until 5 Jan 2026", periodLabel(TxnFilter(period = PeriodFilter.CUSTOM, to = LocalDate.of(2026, 1, 5))))
        assertEquals("This year", periodLabel(TxnFilter(period = PeriodFilter.THIS_YEAR)))
        assertEquals("1 transaction", countWords(1))
        assertEquals("3 transactions", countWords(3))
    }
}
