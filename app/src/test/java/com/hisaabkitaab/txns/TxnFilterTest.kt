package com.hisaabkitaab.txns

import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.SearchQuery
import com.hisaabkitaab.ledger.SearchSql
import com.hisaabkitaab.money.CalendarPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TxnFilterTest {
    private val today = LocalDate.of(2026, 12, 19)
    private val cal = CalendarPrefs()

    @Test fun emptyFilterAsksForEverythingLive() {
        val q = TxnFilter().toQuery(today, cal, 200)
        assertEquals(SearchQuery(limit = 200, alsoBucketSets = listOf(emptySet())), q)
        assertTrue(TxnFilter().isEmpty)
        assertTrue(TxnFilter(text = "cab").isEmpty)
        assertEquals(0, TxnFilter(text = "cab").count)
    }

    @Test fun periodsFollowTheCalendar() {
        assertEquals(LocalDate.of(2026, 12, 1) to LocalDate.of(2026, 12, 31), TxnFilter(period = PeriodFilter.THIS_MONTH).dates(today, cal))
        assertEquals(LocalDate.of(2026, 11, 1) to LocalDate.of(2026, 11, 30), TxnFilter(period = PeriodFilter.LAST_MONTH).dates(today, cal))
        assertEquals(LocalDate.of(2026, 4, 1) to LocalDate.of(2027, 3, 31), TxnFilter(period = PeriodFilter.THIS_YEAR).dates(today, cal))
        // Paid on the 25th: "this month" on 19 Dec runs 25 Nov to 24 Dec.
        val payday = CalendarPrefs(monthStartDay = 25)
        assertEquals(LocalDate.of(2026, 11, 25) to LocalDate.of(2026, 12, 24), TxnFilter(period = PeriodFilter.THIS_MONTH).dates(today, payday))
        val custom = TxnFilter(period = PeriodFilter.CUSTOM, from = LocalDate.of(2026, 1, 5), to = null)
        assertEquals(LocalDate.of(2026, 1, 5) to null, custom.dates(today, cal))
    }

    @Test fun groupsAreAndedAndValuesOred() {
        val f = TxnFilter(
            text = "  cab ",
            kinds = setOf(KindFilter.SPENT, KindFilter.TRANSFERS),
            accounts = setOf(1, 2), categories = setOf(10, 11), people = setOf(20), tags = setOf(30),
            minAmount = 500_00, maxAmount = 100_00,
        )
        val q = f.toQuery(today, cal, 50)
        assertEquals("cab", q.text)
        assertEquals(setOf(TxnKind.SPEND, TxnKind.TRANSFER, TxnKind.REPAYMENT), q.kinds)
        assertEquals(setOf(1L, 2L), q.bucketIds)
        assertEquals(listOf(setOf(10L, 11L)), q.alsoBucketSets)
        assertEquals(setOf(20L), q.withPersonIds)
        assertEquals(setOf(30L), q.tagIds)
        assertEquals(100_00L, q.minAmount) // typed the wrong way round, read as meant
        assertEquals(500_00L, q.maxAmount)
        assertEquals(50, q.limit)
        assertEquals(6, f.count)
        assertFalse(f.isEmpty)
    }

    @Test fun accountAndCategoryBecomeTwoSeparateConditions() {
        val b = SearchSql.build(TxnFilter(accounts = setOf(1), categories = setOf(10, 11)).toQuery(today, cal, 10))
        assertEquals(2, Regex("FROM line AS bl").findAll(b.sql).count())
        assertEquals(b.sql.count { it == '?' }, b.args.size)
        assertTrue(b.args.containsAll(listOf(1L, 10L, 11L)))
    }

    @Test fun survivesSavingAsTextAndToleratesNonsense() {
        val f = TxnFilter(
            text = "dinner \"goa trip\"", period = PeriodFilter.CUSTOM, from = LocalDate.of(2026, 1, 1),
            to = LocalDate.of(2026, 2, 1), kinds = setOf(KindFilter.REFUNDS), accounts = setOf(3),
            categories = setOf(4, 5), people = setOf(6), tags = setOf(7), minAmount = 1, maxAmount = null,
        )
        assertEquals(f, TxnFilter.decode(f.encode()))
        assertEquals(TxnFilter(), TxnFilter.decode(TxnFilter().encode()))
        assertEquals(TxnFilter(), TxnFilter.decode(null))
        assertEquals(TxnFilter(), TxnFilter.decode("{not json"))
        val partly = TxnFilter.decode("""{"v":1,"period":"someday","kinds":["spent","later"],"accounts":[1,"x"]}""")
        assertEquals(PeriodFilter.ALL, partly.period)
        assertEquals(setOf(KindFilter.SPENT), partly.kinds)
        assertEquals(setOf(1L), partly.accounts)
        assertNull(partly.minAmount)
    }

    @Test fun keepOnlyDropsIdsThatAreGone() {
        val f = TxnFilter(accounts = setOf(1, 2), categories = setOf(3), people = setOf(4), tags = setOf(5))
        assertEquals(
            TxnFilter(accounts = setOf(2), categories = emptySet(), people = setOf(4), tags = emptySet()),
            f.keepOnly(setOf(2), emptySet(), setOf(4), setOf(9)),
        )
    }

    @Test fun storedCodesAreFixed() {
        assertEquals(listOf("all", "this_month", "last_month", "this_year", "custom"), PeriodFilter.entries.map { it.code })
        assertEquals(listOf("spent", "received", "refunds", "transfers", "balances"), KindFilter.entries.map { it.code })
        // Every kind of transaction can be found by some kind filter.
        assertEquals(TxnKind.entries.toSet(), KindFilter.entries.flatMap { it.kinds }.toSet())
    }
}
