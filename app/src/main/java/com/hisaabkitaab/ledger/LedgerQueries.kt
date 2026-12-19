package com.hisaabkitaab.ledger

import androidx.room3.useReaderConnection
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.BucketMovement
import com.hisaabkitaab.data.db.CategoryDetail
import com.hisaabkitaab.data.db.Converters
import com.hisaabkitaab.data.db.Txn
import com.hisaabkitaab.money.Period
import java.time.LocalDate

/** A search result: the transaction and its size (money going in, which equals money going out). */
data class SearchHit(val txn: Txn, val size: Long)

/** One row of an account's (or person's) history with the balance after it. */
data class RunningRow(val movement: BucketMovement, val balance: Long)

/** A bucket's history over a period: the balance before it, each movement, and the balance at the end. */
data class RunningBalance(val opening: Long, val rows: List<RunningRow>) {
    val closing: Long get() = rows.lastOrNull()?.balance ?: opening
}

/**
 * Read-only questions about the money: search, balances, running balance, category totals.
 * Every query reads through the live views, so the bin is never counted, and private accounts
 * are left out unless `unlocked` is true (only while the app is unlocked).
 */
class LedgerQueries(private val db: AppDatabase) {
    private val ops = db.operationsDao()

    suspend fun search(q: SearchQuery): List<SearchHit> {
        val widen = q.includeSubcategories && (q.bucketIds.isNotEmpty() || q.alsoBucketSets.any { it.isNotEmpty() })
        val categories = if (widen) ops.allCategories() else emptyList()
        val buckets = if (widen) withSubcategories(q.bucketIds, categories) else q.bucketIds
        val also = if (widen) q.alsoBucketSets.map { withSubcategories(it, categories) } else q.alsoBucketSets
        val bound = SearchSql.build(q, buckets, also)
        return db.useReaderConnection { connection ->
            connection.usePrepared(bound.sql) { st ->
                bound.args.forEachIndexed { i, a ->
                    when (a) {
                        is Long -> st.bindLong(i + 1, a)
                        is String -> st.bindText(i + 1, a)
                        else -> error("Unsupported argument $a")
                    }
                }
                buildList {
                    while (st.step()) {
                        add(
                            SearchHit(
                                Txn(
                                    id = st.getLong(0),
                                    kind = Converters.textToTxnKind(st.getText(1)),
                                    onDate = LocalDate.parse(st.getText(2)),
                                    atTime = if (st.isNull(3)) null else Converters.textToTime(st.getText(3)),
                                    title = if (st.isNull(4)) null else st.getText(4),
                                    note = if (st.isNull(5)) null else st.getText(5),
                                    createdAt = st.getLong(6),
                                    updatedAt = st.getLong(7),
                                    deletedAt = if (st.isNull(8)) null else st.getLong(8),
                                ),
                                st.getLong(9),
                            ),
                        )
                    }
                }
            }
        }
    }

    /** Every bucket's balance (sum of its live lines). Buckets with no lines are absent. */
    suspend fun balances(unlocked: Boolean = false): Map<Long, Long> =
        (if (unlocked) ops.allBalances() else ops.allBalancesLocked()).associate { it.bucketId to it.total }

    /** A bucket's balance at the end of [onDate]. */
    suspend fun balanceAsOf(bucketId: Long, onDate: LocalDate, unlocked: Boolean = false): Long =
        if (unlocked) ops.balanceAsOf(bucketId, onDate) else ops.balanceAsOfLocked(bucketId, onDate)

    /**
     * A bucket's movements from [from] to [to] with the balance after each one, in date order
     * (same day: untimed first, then by time, then by entry order).
     */
    suspend fun runningBalance(
        bucketId: Long,
        from: LocalDate = FIRST_DAY,
        to: LocalDate = LAST_DAY,
        unlocked: Boolean = false,
    ): RunningBalance {
        val opening = if (from == FIRST_DAY) 0L else balanceAsOf(bucketId, from.minusDays(1), unlocked)
        val moves = if (unlocked) ops.movements(bucketId, from, to) else ops.movementsLocked(bucketId, from, to)
        return running(opening, moves)
    }

    /**
     * Net total per category over [period]. Spending categories come out positive (refunds
     * reduce them); income categories come out negative, as stored. With [rollUp], each
     * category also includes everything under it.
     */
    suspend fun categoryTotals(
        period: Period,
        refundsOnPurchaseDate: Boolean = false,
        rollUp: Boolean = false,
        unlocked: Boolean = false,
    ): Map<Long, Long> {
        val rows = if (unlocked) {
            ops.categoryTotals(period.start, period.end, refundsOnPurchaseDate)
        } else {
            ops.categoryTotalsLocked(period.start, period.end, refundsOnPurchaseDate)
        }
        val totals = rows.associate { it.bucketId to it.total }
        return if (rollUp) rollUp(totals, ops.allCategories()) else totals
    }

    companion object {
        val FIRST_DAY: LocalDate = LocalDate.of(1, 1, 1)
        val LAST_DAY: LocalDate = LocalDate.of(9999, 12, 31)

        /** Adds each movement to the balance in turn. Pure. */
        fun running(opening: Long, moves: List<BucketMovement>): RunningBalance {
            var balance = opening
            return RunningBalance(opening, moves.map { m -> balance = Math.addExact(balance, m.amount); RunningRow(m, balance) })
        }

        /** Each category's total plus all its sub-categories' totals, at any depth. Pure. */
        fun rollUp(totals: Map<Long, Long>, categories: List<CategoryDetail>): Map<Long, Long> {
            val parent = categories.associate { it.bucketId to it.parentId }
            val out = mutableMapOf<Long, Long>()
            for ((id, total) in totals) {
                var node: Long? = id
                val seen = mutableSetOf<Long>()
                while (node != null && seen.add(node)) {
                    out[node] = Math.addExact(out[node] ?: 0L, total)
                    node = parent[node]
                }
            }
            return out
        }

        /** [ids] plus every category under any of them. Pure. */
        fun withSubcategories(ids: Set<Long>, categories: List<CategoryDetail>): Set<Long> {
            val children = categories.groupBy({ it.parentId }, { it.bucketId })
            val out = ids.toMutableSet()
            val queue = ArrayDeque(ids)
            while (queue.isNotEmpty()) {
                children[queue.removeFirst()].orEmpty().forEach { if (out.add(it)) queue += it }
            }
            return out
        }
    }
}
