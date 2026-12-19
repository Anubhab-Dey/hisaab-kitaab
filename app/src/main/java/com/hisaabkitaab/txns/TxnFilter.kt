package com.hisaabkitaab.txns

import com.hisaabkitaab.data.db.Coded
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.data.db.codeOf
import com.hisaabkitaab.ledger.SearchQuery
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.PeriodKind
import com.hisaabkitaab.money.Periods
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.LocalDate

/** Which days a list covers. "This month" and "This year" follow the user's calendar. */
enum class PeriodFilter(override val code: String, val label: String) : Coded {
    ALL("all", "All time"),
    THIS_MONTH("this_month", "This month"),
    LAST_MONTH("last_month", "Last month"),
    THIS_YEAR("this_year", "This year"),
    CUSTOM("custom", "Pick dates"),
}

/** What kind of transaction, in the words the add sheet uses. */
enum class KindFilter(override val code: String, val label: String, val kinds: Set<TxnKind>) : Coded {
    SPENT("spent", "Spent", setOf(TxnKind.SPEND)),
    RECEIVED("received", "Received", setOf(TxnKind.INCOME)),
    REFUNDS("refunds", "Refunds", setOf(TxnKind.REFUND)),
    TRANSFERS("transfers", "Transfers", setOf(TxnKind.TRANSFER, TxnKind.REPAYMENT)),
    BALANCES("balances", "Opening balances and adjustments", setOf(TxnKind.OPENING, TxnKind.ADJUSTMENT)),
}

/**
 * What the Transactions list and search show. Pure and saved as text, so it survives rotation
 * and is tested on the JVM.
 *
 * Inside one group any value matches (Food or Travel); the groups must all match (paid from
 * HDFC, and on Food or Travel, and with Kaushik). Amounts are paise, both ends included.
 */
data class TxnFilter(
    val text: String = "",
    val period: PeriodFilter = PeriodFilter.ALL,
    /** Only for [PeriodFilter.CUSTOM]; either end may be open. */
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val kinds: Set<KindFilter> = emptySet(),
    val accounts: Set<Long> = emptySet(),
    val categories: Set<Long> = emptySet(),
    val people: Set<Long> = emptySet(),
    val tags: Set<Long> = emptySet(),
    val minAmount: Long? = null,
    val maxAmount: Long? = null,
) {
    /** True when nothing narrows the list (search text aside). */
    val isEmpty: Boolean get() = copy(text = "") == TxnFilter()

    /** How many filters are set, for the badge on the filter button. Text is not counted. */
    val count: Int
        get() = listOf(
            period != PeriodFilter.ALL,
            kinds.isNotEmpty(),
            accounts.isNotEmpty(),
            categories.isNotEmpty(),
            people.isNotEmpty(),
            tags.isNotEmpty(),
            minAmount != null || maxAmount != null,
        ).count { it }

    /** The first and last day covered, or nulls for no limit. */
    fun dates(today: LocalDate, calendar: CalendarPrefs): Pair<LocalDate?, LocalDate?> = when (period) {
        PeriodFilter.ALL -> null to null
        PeriodFilter.THIS_MONTH -> Periods.containing(today, PeriodKind.MONTH, calendar).let { it.start to it.end }
        PeriodFilter.LAST_MONTH -> Periods.previous(Periods.containing(today, PeriodKind.MONTH, calendar), calendar)
            .let { it.start to it.end }
        PeriodFilter.THIS_YEAR -> Periods.containing(today, PeriodKind.YEAR, calendar).let { it.start to it.end }
        PeriodFilter.CUSTOM -> from to to
    }

    /** The ledger search for this filter, newest first. The bin and private accounts stay out. */
    fun toQuery(today: LocalDate, calendar: CalendarPrefs, limit: Int): SearchQuery {
        val (start, end) = dates(today, calendar)
        // Typed the wrong way round ("5,000 to 500")? Read it the way it was meant.
        val swap = minAmount != null && maxAmount != null && minAmount > maxAmount
        val low = if (swap) maxAmount else minAmount
        val high = if (swap) minAmount else maxAmount
        return SearchQuery(
            text = text.trim(),
            from = start,
            to = end,
            kinds = kinds.flatMap { it.kinds }.toSet(),
            bucketIds = accounts,
            alsoBucketSets = listOf(categories),
            withPersonIds = people,
            tagIds = tags,
            minAmount = low,
            maxAmount = high,
            limit = limit,
        )
    }

    /** Drops ids that no longer exist (merged away, or a restore replaced the data). */
    fun keepOnly(accountIds: Set<Long>, categoryIds: Set<Long>, personIds: Set<Long>, tagIds: Set<Long>): TxnFilter =
        copy(
            accounts = accounts intersect accountIds,
            categories = categories intersect categoryIds,
            people = people intersect personIds,
            tags = tags intersect tagIds,
        )

    fun encode(): String = buildJsonObject {
        put("v", 1)
        put("text", text)
        put("period", period.code)
        from?.let { put("from", it.toString()) }
        to?.let { put("to", it.toString()) }
        put("kinds", JsonArray(kinds.map { JsonPrimitive(it.code) }))
        put("accounts", ids(accounts))
        put("categories", ids(categories))
        put("people", ids(people))
        put("tags", ids(tags))
        minAmount?.let { put("min", it) }
        maxAmount?.let { put("max", it) }
    }.toString()

    companion object {
        /** Reads [encode]'s text; anything unreadable gives the empty filter, never a crash. */
        fun decode(text: String?): TxnFilter {
            if (text.isNullOrBlank()) return TxnFilter()
            return runCatching {
                val o = Json.parseToJsonElement(text).jsonObject
                TxnFilter(
                    text = o.str("text").orEmpty(),
                    period = o.str("period")?.let { codeOf<PeriodFilter>(it) } ?: PeriodFilter.ALL,
                    from = o.str("from")?.let(LocalDate::parse),
                    to = o.str("to")?.let(LocalDate::parse),
                    kinds = o.list("kinds").mapNotNull { codeOf<KindFilter>(it.jsonPrimitive.content) }.toSet(),
                    accounts = o.idSet("accounts"),
                    categories = o.idSet("categories"),
                    people = o.idSet("people"),
                    tags = o.idSet("tags"),
                    minAmount = o["min"]?.jsonPrimitive?.longOrNull,
                    maxAmount = o["max"]?.jsonPrimitive?.longOrNull,
                )
            }.getOrDefault(TxnFilter())
        }

        private fun ids(values: Set<Long>) = JsonArray(values.sorted().map { JsonPrimitive(it) })
        private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.content
        private fun JsonObject.list(key: String) = this[key]?.jsonArray.orEmpty()
        private fun JsonObject.idSet(key: String): Set<Long> = list(key).mapNotNull { it.jsonPrimitive.longOrNull }.toSet()
    }
}
