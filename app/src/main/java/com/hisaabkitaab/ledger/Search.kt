package com.hisaabkitaab.ledger

import com.hisaabkitaab.data.Money
import com.hisaabkitaab.data.db.TxnKind
import java.time.LocalDate

/**
 * What to look for. Every part is optional and they all have to match (AND). Inside one part,
 * any value matches (OR): `bucketIds = {Food, Cab}` finds transactions touching either.
 *
 * - [text]: each word must appear somewhere: title, note, a line's note, the name of an
 *   account, category or person on a line, a tag, or a "with" person. A word that reads as an
 *   amount ("1,200" or "450.50") also matches a transaction of that size or with a line of it.
 * - [bucketIds]: any line in one of these buckets. [includeSubcategories] widens categories to
 *   everything under them.
 * - [alsoBucketSets]: more groups of buckets, each of which must also match the same way. A
 *   filter of "paid from HDFC" and "on Food or Travel" is two groups: HDFC, and Food + Travel.
 * - [tagIds]: tagged on the transaction or on one of its lines.
 * - [withPersonIds]: listed as "with", or has a line in that person's bucket.
 * - [minAmount] / [maxAmount]: the transaction's size (money going in, which equals money going
 *   out), in paise, both ends included.
 * - The bin and private accounts are left out unless [includeBin] / [unlocked] say otherwise.
 */
data class SearchQuery(
    val text: String = "",
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val kinds: Set<TxnKind> = emptySet(),
    val bucketIds: Set<Long> = emptySet(),
    val includeSubcategories: Boolean = true,
    val tagIds: Set<Long> = emptySet(),
    val withPersonIds: Set<Long> = emptySet(),
    val minAmount: Long? = null,
    val maxAmount: Long? = null,
    val includeBin: Boolean = false,
    val unlocked: Boolean = false,
    val limit: Int = 200,
    val offset: Int = 0,
    val alsoBucketSets: List<Set<Long>> = emptyList(),
) {
    init {
        require(limit in 1..10_000) { "Limit must be 1 to 10000" }
        require(offset >= 0) { "Offset cannot be negative" }
    }
}

/** SQL text and its arguments, in order. Arguments are only Long or String. */
data class BoundSql(val sql: String, val args: List<Any>)

/**
 * Builds the search SQL. Pure (no database), so its shape is tested on the JVM; the device
 * tests run it against real data. User text only ever reaches SQLite as a bound argument.
 */
object SearchSql {
    const val SIZE = "(SELECT COALESCE(SUM(sl.amount), 0) FROM line AS sl WHERE sl.txn_id = t.id AND sl.amount > 0)"

    private const val PRIVATE_FREE =
        "(EXISTS (SELECT 1 FROM private_shown) OR NOT EXISTS (SELECT 1 FROM line AS pl " +
            "JOIN account AS pa ON pa.bucket_id = pl.bucket_id WHERE pl.txn_id = t.id AND pa.is_private = 1))"

    /** [bucketIds] and [alsoBucketSets] must already include sub-categories when wanted. */
    fun build(
        q: SearchQuery,
        bucketIds: Set<Long> = q.bucketIds,
        alsoBucketSets: List<Set<Long>> = q.alsoBucketSets,
    ): BoundSql {
        val where = mutableListOf<String>()
        val args = mutableListOf<Any>()
        val source = when {
            !q.includeBin && !q.unlocked -> "live_txn"
            !q.includeBin && q.unlocked -> "live_txn_all"
            else -> "txn"
        }
        if (q.includeBin && !q.unlocked) where += PRIVATE_FREE

        q.from?.let { where += "t.on_date >= ?"; args += it.toString() }
        q.to?.let { where += "t.on_date <= ?"; args += it.toString() }
        if (q.kinds.isNotEmpty()) {
            where += "t.kind IN (${marks(q.kinds.size)})"
            args.addAll(q.kinds.map { it.code }.sorted())
        }
        for (set in listOf(bucketIds) + alsoBucketSets) {
            if (set.isEmpty()) continue
            where += "EXISTS (SELECT 1 FROM line AS bl WHERE bl.txn_id = t.id AND bl.bucket_id IN (${marks(set.size)}))"
            args.addAll(set.sorted())
        }
        if (q.tagIds.isNotEmpty()) {
            val m = marks(q.tagIds.size)
            where += "(EXISTS (SELECT 1 FROM txn_tag AS tt WHERE tt.txn_id = t.id AND tt.tag_id IN ($m))" +
                " OR EXISTS (SELECT 1 FROM line AS tl JOIN line_tag AS lt ON lt.line_id = tl.id" +
                " WHERE tl.txn_id = t.id AND lt.tag_id IN ($m)))"
            args.addAll(q.tagIds.sorted())
            args.addAll(q.tagIds.sorted())
        }
        if (q.withPersonIds.isNotEmpty()) {
            val m = marks(q.withPersonIds.size)
            where += "(EXISTS (SELECT 1 FROM txn_person AS tp WHERE tp.txn_id = t.id AND tp.person_id IN ($m))" +
                " OR EXISTS (SELECT 1 FROM line AS wl WHERE wl.txn_id = t.id AND wl.bucket_id IN ($m)))"
            args.addAll(q.withPersonIds.sorted())
            args.addAll(q.withPersonIds.sorted())
        }
        q.minAmount?.let { where += "$SIZE >= ?"; args += it }
        q.maxAmount?.let { where += "$SIZE <= ?"; args += it }

        for (word in words(q.text)) {
            val like = "%${escape(word)}%"
            val parts = mutableListOf(
                "t.title LIKE ? ESCAPE '\\'",
                "t.note LIKE ? ESCAPE '\\'",
                "EXISTS (SELECT 1 FROM line AS xl JOIN bucket AS xb ON xb.id = xl.bucket_id WHERE xl.txn_id = t.id" +
                    " AND (xl.note LIKE ? ESCAPE '\\' OR xb.name LIKE ? ESCAPE '\\'))",
                "EXISTS (SELECT 1 FROM txn_tag AS xt JOIN tag AS xg ON xg.id = xt.tag_id WHERE xt.txn_id = t.id" +
                    " AND xg.name LIKE ? ESCAPE '\\')",
                "EXISTS (SELECT 1 FROM line AS yl JOIN line_tag AS yt ON yt.line_id = yl.id JOIN tag AS yg ON yg.id = yt.tag_id" +
                    " WHERE yl.txn_id = t.id AND yg.name LIKE ? ESCAPE '\\')",
                "EXISTS (SELECT 1 FROM txn_person AS xp JOIN bucket AS pb ON pb.id = xp.person_id WHERE xp.txn_id = t.id" +
                    " AND pb.name LIKE ? ESCAPE '\\')",
            )
            repeat(7) { args += like }
            amountOf(word)?.let { paise ->
                parts += "$SIZE = ?"
                parts += "EXISTS (SELECT 1 FROM line AS al WHERE al.txn_id = t.id AND abs(al.amount) = ?)"
                args += paise
                args += paise
            }
            where += parts.joinToString(" OR ", "(", ")")
        }

        val sql = buildString {
            append("SELECT t.id, t.kind, t.on_date, t.at_time, t.title, t.note, t.created_at, t.updated_at, t.deleted_at, ")
            append(SIZE).append(" AS size FROM ").append(source).append(" AS t")
            if (where.isNotEmpty()) append(" WHERE ").append(where.joinToString(" AND "))
            append(" ORDER BY t.on_date DESC, t.at_time IS NULL, t.at_time DESC, t.id DESC LIMIT ? OFFSET ?")
        }
        args += q.limit.toLong()
        args += q.offset.toLong()
        return BoundSql(sql, args)
    }

    /** Words of the search text; quotes keep a phrase together: `"cab ride" goa`. */
    fun words(text: String): List<String> =
        Regex("\"([^\"]+)\"|(\\S+)").findAll(text).map { (it.groupValues[1].ifEmpty { it.groupValues[2] }).trim() }
            .filter { it.isNotEmpty() }.toList()

    /** A word that reads as a positive rupee amount, in paise; otherwise null. */
    fun amountOf(word: String): Long? {
        if (!Regex("₹?[0-9][0-9,]*(\\.[0-9]{1,2})?").matches(word)) return null
        return runCatching { Money.parseInr(word) }.getOrNull()?.takeIf { it > 0 }
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private fun marks(n: Int) = List(n) { "?" }.joinToString(", ")
}
