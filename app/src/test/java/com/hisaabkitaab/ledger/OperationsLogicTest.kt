package com.hisaabkitaab.ledger

import com.hisaabkitaab.data.db.BucketMovement
import com.hisaabkitaab.data.db.CategoryDetail
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

/** Pure parts of thread 2: bulk changes, template scaling, running balance, roll-ups, search SQL. */
class OperationsLogicTest {
    private val day = LocalDate.of(2026, 12, 14)

    @Test fun bulkChangeTouchesOnlyWhatItNames() {
        val d = TxnDraft(
            TxnKind.SPEND, day,
            listOf(LineDraft(1, -500, id = 7), LineDraft(10, 300, tagIds = setOf(5, 6), id = 8), LineDraft(30, 200, id = 9)),
            tagIds = setOf(5), withPersonIds = setOf(31),
        )
        assertEquals(d, BulkChange().applyTo(d))
        val c = BulkChange(
            onDate = day.plusDays(1), addTagIds = setOf(7), removeTagIds = setOf(5),
            replaceBuckets = mapOf(10L to 11L), addPersonIds = setOf(32), removePersonIds = setOf(31),
        ).applyTo(d)
        assertEquals(day.plusDays(1), c.onDate)
        assertEquals(setOf(7L), c.tagIds)
        assertEquals(setOf(32L), c.withPersonIds)
        assertEquals(listOf(1L, 11L, 30L), c.lines.map { it.bucketId })
        assertEquals(setOf(6L), c.lines[1].tagIds)
        assertEquals(listOf(7L, 8L, 9L), c.lines.map { it.id }) // line ids kept
        assertEquals(d.lines.map { it.amount }, c.lines.map { it.amount }) // amounts never change
    }

    @Test fun templateScalingKeepsProportionsAndBalance() {
        assertEquals(listOf(-20_000_00L, 14_000_00L, 6_000_00L), Templates.scale(listOf(-18_000_00, 12_600_00, 5_400_00), 20_000_00))
        assertEquals(listOf(-100_00L, 33_34L, 33_33L, 33_33L), Templates.scale(listOf(-3_00, 1_00, 1_00, 1_00), 100_00))
        val r = Random(11)
        repeat(2_000) {
            val ins = List(r.nextInt(1, 4)) { r.nextLong(1, 1_000_000) }
            val outs = List(r.nextInt(1, 4)) { r.nextLong(1, 1_000_000) }
            // Balance the template.
            val diff = ins.sum() - outs.sum()
            val outs2 = if (diff >= 0) outs.dropLast(1) + (outs.last() + diff) else outs
            val ins2 = if (diff < 0) ins.dropLast(1) + (ins.last() - diff) else ins
            val amounts = (ins2 + outs2.map { -it }).shuffled(r)
            val total = r.nextLong(100, 100_000_000)
            val scaled = Templates.scale(amounts, total)
            assertEquals(0L, scaled.sum())
            assertEquals(total, scaled.filter { it > 0 }.sum())
            amounts.indices.forEach { i -> assertEquals(amounts[i] > 0, scaled[i] > 0) }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun templateTotalTooSmallForEveryLineIsRefused() {
        Templates.scale(listOf(-3, 1, 1, 1), 2)
    }

    @Test fun runningBalanceAddsInOrder() {
        fun m(id: Long, amount: Long) = BucketMovement(id, day, null, TxnKind.SPEND, null, amount)
        val rb = LedgerQueries.running(1_000, listOf(m(1, -300), m(2, 500), m(3, -1_200)))
        assertEquals(listOf(700L, 1_200L, 0L), rb.rows.map { it.balance })
        assertEquals(0L, rb.closing)
        assertEquals(1_000L, LedgerQueries.running(1_000, emptyList()).closing)
    }

    @Test fun categoryRollUpIncludesEveryLevel() {
        val cats = listOf(
            CategoryDetail(1, null, CategoryDirection.SPENDING),
            CategoryDetail(2, 1, CategoryDirection.SPENDING),
            CategoryDetail(3, 2, CategoryDirection.SPENDING),
            CategoryDetail(4, null, CategoryDirection.SPENDING),
        )
        val rolled = LedgerQueries.rollUp(mapOf(1L to 10L, 2L to 20L, 3L to 30L, 4L to 5L), cats)
        assertEquals(mapOf(1L to 60L, 2L to 50L, 3L to 30L, 4L to 5L), rolled)
        assertEquals(setOf(1L, 2L, 3L), LedgerQueries.withSubcategories(setOf(1), cats))
        assertEquals(setOf(2L, 3L, 4L), LedgerQueries.withSubcategories(setOf(2, 4), cats))
    }

    @Test fun searchSqlBindsEveryValueAndNeverInlinesText() {
        val q = SearchQuery(
            text = "cab \"goa trip\" 1,200 50%_off'--", from = day, to = day.plusDays(30),
            kinds = setOf(TxnKind.SPEND, TxnKind.REFUND), bucketIds = setOf(3, 1), tagIds = setOf(9),
            withPersonIds = setOf(30), minAmount = 100, maxAmount = 1_000_00,
        )
        val b = SearchSql.build(q)
        assertEquals(b.sql.count { it == '?' }, b.args.size)
        assertFalse(b.sql.contains("goa") || b.sql.contains("cab") || b.sql.contains("off"))
        assertTrue(b.args.contains("%goa trip%"))
        assertTrue(b.args.contains("%50\\%\\_off'--%"))
        assertTrue(b.args.contains(1_200_00L)) // "1,200" also searched as an amount
        assertTrue(b.sql.contains("FROM live_txn AS t"))
    }

    @Test fun searchSourceFollowsBinAndLock() {
        assertTrue(SearchSql.build(SearchQuery()).sql.contains("FROM live_txn AS t"))
        assertTrue(SearchSql.build(SearchQuery(unlocked = true)).sql.contains("FROM live_txn_all AS t"))
        val binLocked = SearchSql.build(SearchQuery(includeBin = true)).sql
        assertTrue(binLocked.contains("FROM txn AS t") && binLocked.contains("is_private = 1"))
        val binUnlocked = SearchSql.build(SearchQuery(includeBin = true, unlocked = true)).sql
        assertFalse(binUnlocked.contains("is_private"))
    }

    @Test fun searchWordsAndAmounts() {
        assertEquals(listOf("cab ride", "goa"), SearchSql.words("  \"cab ride\"   goa "))
        assertEquals(45_050L, SearchSql.amountOf("450.50"))
        assertEquals(1_20_000_00L, SearchSql.amountOf("₹1,20,000"))
        assertEquals(null, SearchSql.amountOf("12abc"))
        assertEquals(null, SearchSql.amountOf("0"))
        assertEquals(null, SearchSql.amountOf("1.234"))
    }
}
