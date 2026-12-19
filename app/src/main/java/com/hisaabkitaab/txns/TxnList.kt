package com.hisaabkitaab.txns

import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.ListLineRow
import com.hisaabkitaab.data.db.RecentLineRow
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.entry.TxnSummary
import java.time.LocalDate

/** The square or round picture at the start of a row. */
sealed interface RowTile {
    /** A category or account tile: its stored icon key and colour, [seed] for a steady tint. */
    data class Bucket(val icon: String?, val colour: String?, val seed: Long) : RowTile

    /** A person's initial. */
    data class Person(val name: String, val seed: Long) : RowTile
}

/** One row of the Transactions list, search results or the bin. */
data class TxnListItem(
    val summary: TxnSummary,
    val tile: RowTile,
    /** People on the money side or marked "with", for the small name chips. */
    val people: List<String>,
    /**
     * What it did to your spending: spending-category lines added up. Positive for a purchase,
     * negative for a refund, zero for income and transfers. A friend's share is not yours, so
     * it is left out.
     */
    val spent: Long,
    val deletedAt: Long?,
    /** Every account, category and person on its lines, for bulk edits. */
    val bucketIds: Set<Long> = emptySet(),
) {
    val id: Long get() = summary.id
    val date: LocalDate get() = summary.date
    val kind: TxnKind get() = summary.kind

    /** The second line of the row: what it was (when a title leads) and what it went through. */
    val detailLine: String
        get() {
            val parts = mutableListOf<String>()
            if (kind !in QUIET_KINDS) parts += kindLabel(kind)
            if (summary.title != null) parts += summary.what
            if (summary.via.isNotEmpty() && summary.via != summary.what) parts += summary.via
            return parts.distinct().filter { it.isNotEmpty() }.joinToString(" · ")
        }

    /** Money coming in to you shows a plus. */
    val isIncoming: Boolean get() = kind == TxnKind.INCOME || kind == TxnKind.REFUND

    companion object {
        /** Kinds whose word is left off the row because the amount and category already say it. */
        private val QUIET_KINDS = setOf(TxnKind.SPEND, TxnKind.INCOME)

        /**
         * Builds rows from the lines of the chosen transactions, in [order] (the search's order).
         * Ids with no lines are dropped. Pure.
         */
        fun build(
            order: List<Long>,
            lines: List<ListLineRow>,
            withPeople: Map<Long, List<String>> = emptyMap(),
        ): List<TxnListItem> {
            val byTxn = lines.groupBy { it.txnId }
            return order.mapNotNull { id ->
                val rows = byTxn[id] ?: return@mapNotNull null
                val summary = TxnSummary.fromLines(rows.map { it.toRecent() }).single()
                val first = rows.first()
                val spent = rows.filter { it.direction == CategoryDirection.SPENDING }.sumOf { it.amount }
                val linePeople = rows.filter { it.bucketKind == BucketKind.PERSON }.map { it.bucketName }
                TxnListItem(
                    summary = summary,
                    tile = tileFor(rows),
                    people = (linePeople + withPeople[id].orEmpty()).distinct(),
                    spent = spent,
                    deletedAt = first.deletedAt,
                    bucketIds = rows.map { it.bucketId }.toSet(),
                )
            }
        }

        /**
         * The row's picture: its biggest category, else the person the money went to or came
         * from, else the account it left (or reached).
         */
        fun tileFor(rows: List<ListLineRow>): RowTile {
            rows.filter { it.bucketKind == BucketKind.CATEGORY }.maxByOrNull { kotlin.math.abs(it.amount) }?.let {
                return RowTile.Bucket(it.icon, it.colour, it.bucketId)
            }
            rows.firstOrNull { it.bucketKind == BucketKind.PERSON }?.let { return RowTile.Person(it.bucketName, it.bucketId) }
            val account = rows.firstOrNull { it.bucketKind == BucketKind.ACCOUNT && it.amount < 0 }
                ?: rows.firstOrNull { it.bucketKind == BucketKind.ACCOUNT }
                ?: rows.first()
            return RowTile.Bucket(account.icon ?: account.accountType?.let(::accountIcon), account.colour, account.bucketId)
        }

        fun accountIcon(type: AccountType): String = when (type) {
            AccountType.CASH -> "cash"
            AccountType.CARD -> "card"
            AccountType.WALLET -> "wallet"
            else -> "bank"
        }

        private fun ListLineRow.toRecent() = RecentLineRow(
            txnId = txnId,
            kind = kind,
            onDate = onDate,
            title = title,
            bucketId = bucketId,
            amount = amount,
            bucketName = bucketName,
            bucketKind = bucketKind,
            direction = direction,
        )
    }
}

/** A day in the list: its transactions and what was spent that day (refunds taken off). */
data class DayGroup(val date: LocalDate, val items: List<TxnListItem>) {
    val spent: Long get() = items.sumOf { it.spent }

    companion object {
        /** Groups rows by day, keeping their order. Pure. */
        fun of(items: List<TxnListItem>): List<DayGroup> {
            val out = mutableListOf<DayGroup>()
            var start = 0
            for (i in 1..items.size) {
                if (i == items.size || items[i].date != items[start].date) {
                    out += DayGroup(items[start].date, items.subList(start, i).toList())
                    start = i
                }
            }
            return out
        }
    }
}

/** A plain word for what a transaction was. */
fun kindLabel(kind: TxnKind): String = when (kind) {
    TxnKind.SPEND -> "Spent"
    TxnKind.INCOME -> "Received"
    TxnKind.REFUND -> "Refund"
    TxnKind.TRANSFER -> "Transfer"
    TxnKind.REPAYMENT -> "Paid back"
    TxnKind.OPENING -> "Opening balance"
    TxnKind.ADJUSTMENT -> "Adjustment"
}
