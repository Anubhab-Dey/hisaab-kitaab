package com.hisaabkitaab.txns

import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.Attachment
import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.entry.AppEntryData
import com.hisaabkitaab.entry.BucketChoice
import com.hisaabkitaab.entry.EntryChoices
import com.hisaabkitaab.ledger.BulkChange
import com.hisaabkitaab.ledger.HistoryEntry
import com.hisaabkitaab.ledger.Ledger
import com.hisaabkitaab.ledger.LedgerQueries
import com.hisaabkitaab.money.CalendarPrefs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

/** A page of the list: the rows, and whether there are more past them. */
data class TxnPage(val items: List<TxnListItem>, val hasMore: Boolean)

/** One side of a transaction on the detail screen: an account, category or person and its amount. */
data class DetailPart(
    val bucketId: Long,
    val name: String,
    val kind: BucketKind,
    /** Always positive; which side it is on says the direction. */
    val amount: Long,
    val note: String?,
    val tags: List<String>,
    val tile: RowTile,
)

/** Everything the detail screen shows about one transaction. */
data class TxnDetail(
    val id: Long,
    val kind: TxnKind,
    val date: LocalDate,
    val atTime: LocalTime?,
    val title: String?,
    val note: String?,
    val size: Long,
    val deletedAt: Long?,
    /** Where the money came from (lines going out). */
    val from: List<DetailPart>,
    /** Where it went (lines coming in). */
    val to: List<DetailPart>,
    val tags: List<String>,
    val withPeople: List<String>,
    val receipts: List<Attachment>,
    /** The purchase this refunds, and the refunds of this purchase. */
    val refundOf: TxnListItem?,
    val refunds: List<TxnListItem>,
    val history: List<HistoryEntry>,
    val canUndo: Boolean,
    /** Opening balances and adjustments belong to their account, not the add sheet. */
    val canEdit: Boolean,
    /** Names of every bucket and tag, archived ones too, to describe old revisions. */
    val bucketNames: Map<Long, String>,
    val tagNames: Map<Long, String>,
) {
    val inBin: Boolean get() = deletedAt != null
    val headline: String get() = title ?: (to + from).firstOrNull { it.kind == BucketKind.CATEGORY }?.name ?: kindLabel(kind)
}

/**
 * What the Transactions list, search, detail and bin read and change. The app's implementation
 * is [AppTxnData]; screen tests can pass their own.
 */
interface TxnData {
    /** The newest [limit] transactions matching [filter], kept up to date as data changes. */
    fun list(filter: TxnFilter, calendar: CalendarPrefs, today: LocalDate, limit: Int): Flow<TxnPage>

    /** The bin, most recently binned first, kept up to date. */
    fun bin(): Flow<List<TxnListItem>>

    /** One transaction, kept up to date; null once it no longer exists (or is private). */
    fun detail(txnId: Long): Flow<TxnDetail?>

    /** Accounts, categories, people and tags, for filters and "search everywhere". */
    suspend fun choices(): EntryChoices

    suspend fun moveToBin(txnIds: Collection<Long>)
    suspend fun restore(txnIds: Collection<Long>)
    suspend fun deleteForever(txnIds: Collection<Long>)
    suspend fun undoLast(txnIds: Collection<Long>)

    /** Returns the ids that changed. Throws the ledger's refusal if any transaction cannot take it. */
    suspend fun bulkEdit(txnIds: Collection<Long>, change: BulkChange): List<Long>
}

/**
 * The list's data, from whichever database is open now. Lists follow the open database and
 * refresh when the tables they read change. Every write goes through [Ledger].
 */
class AppTxnData(
    private val db: () -> AppDatabase,
    private val databases: Flow<AppDatabase>,
    private val clock: Clock = Clock.systemUTC(),
) : TxnData {
    private fun ledger() = Ledger(db(), clock)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> watch(read: suspend (AppDatabase) -> T): Flow<T> =
        databases.flatMapLatest { d -> d.invalidationTracker.createFlow(*TABLES).mapLatest { read(d) } }

    override fun list(filter: TxnFilter, calendar: CalendarPrefs, today: LocalDate, limit: Int): Flow<TxnPage> =
        watch { d ->
            val hits = LedgerQueries(d).search(filter.toQuery(today, calendar, limit + 1))
            val ids = hits.take(limit).map { it.txn.id }
            TxnPage(rows(d, ids), hasMore = hits.size > limit)
        }

    override fun bin(): Flow<List<TxnListItem>> = watch { d -> rows(d, d.operationsDao().bin().map { it.id }) }

    override fun detail(txnId: Long): Flow<TxnDetail?> = watch { d -> readDetail(d, txnId) }

    override suspend fun choices(): EntryChoices = AppEntryData({ db() }, databases, null, clock).choices()

    override suspend fun moveToBin(txnIds: Collection<Long>) = ledger().moveToBin(txnIds)
    override suspend fun restore(txnIds: Collection<Long>) = ledger().restore(txnIds)
    override suspend fun deleteForever(txnIds: Collection<Long>) = ledger().deleteForever(txnIds)
    override suspend fun undoLast(txnIds: Collection<Long>) = ledger().undoLast(txnIds)
    override suspend fun bulkEdit(txnIds: Collection<Long>, change: BulkChange): List<Long> =
        ledger().bulkEdit(txnIds, change)

    companion object {
        /** Tables whose changes can change a row, a detail or the bin. */
        val TABLES = arrayOf(
            "txn", "line", "bucket", "account", "category", "tag", "txn_tag", "line_tag", "txn_person",
            "txn_link", "txn_revision", "txn_attachment", "private_shown",
        )

        /** SQLite on older phones takes at most 999 arguments in one statement. */
        private const val CHUNK = 500

        /** The rows for [ids], in that order. */
        suspend fun rows(d: AppDatabase, ids: List<Long>): List<TxnListItem> {
            if (ids.isEmpty()) return emptyList()
            val dao = d.txnListDao()
            val chunks = ids.chunked(CHUNK)
            val lines = chunks.flatMap { dao.linesOf(it) }
            val with = chunks.flatMap { dao.withPeopleOf(it) }.groupBy({ it.txnId }, { it.name })
            return TxnListItem.build(ids, lines, with)
        }

        suspend fun readDetail(d: AppDatabase, txnId: Long, clock: Clock = Clock.systemUTC()): TxnDetail? {
            val dao = d.txnListDao()
            val txn = dao.txn(txnId) ?: return null
            if (dao.hiddenAsPrivate(txnId)) return null // only while private accounts are shown
            val lines = dao.linesOf(listOf(txnId))
            val lineTags = dao.lineTagsOf(txnId).groupBy({ it.lineId }, { it.name })
            fun part(row: com.hisaabkitaab.data.db.ListLineRow) = DetailPart(
                bucketId = row.bucketId,
                name = row.bucketName,
                kind = row.bucketKind,
                amount = kotlin.math.abs(row.amount),
                note = row.note,
                tags = lineTags[row.lineId].orEmpty(),
                tile = TxnListItem.tileFor(listOf(row)),
            )
            val ops = d.operationsDao()
            val ledger = Ledger(d, clock)
            val purchase = ops.purchaseOf(txnId)
            val refunds = if (txn.kind == TxnKind.SPEND) ops.liveRefundsOf(txnId) else emptyList()
            return TxnDetail(
                id = txn.id,
                kind = txn.kind,
                date = txn.onDate,
                atTime = txn.atTime,
                title = txn.title,
                note = txn.note,
                size = lines.filter { it.amount > 0 }.sumOf { it.amount },
                deletedAt = txn.deletedAt,
                from = lines.filter { it.amount < 0 }.map(::part),
                to = lines.filter { it.amount > 0 }.map(::part),
                tags = dao.tagsOf(listOf(txnId)).map { it.name },
                withPeople = dao.withPeopleOf(listOf(txnId)).map { it.name },
                receipts = d.receiptsDao().forTxn(txnId),
                refundOf = purchase?.let { rows(d, listOf(it)).firstOrNull() },
                refunds = rows(d, refunds),
                history = ledger.history(txnId),
                canUndo = txn.deletedAt == null && ledger.canUndo(txnId),
                canEdit = txn.kind != TxnKind.OPENING && txn.kind != TxnKind.ADJUSTMENT,
                bucketNames = dao.bucketNames().associate { it.id to it.name },
                tagNames = dao.tagNames().associate { it.id to it.name },
            )
        }
    }
}

/** Accounts, categories, people and tags whose name contains [text], for "search everywhere". Pure. */
fun matchingNames(choices: EntryChoices, text: String, limit: Int = 12): List<BucketChoice> {
    val words = text.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return choices.buckets.filter { b -> !b.archived && words.all { choices.label(b.id).lowercase().contains(it) } }
        .sortedWith(compareBy<BucketChoice> { !it.name.lowercase().startsWith(words.first()) }.thenBy { it.kind.ordinal }.thenBy { it.name.lowercase() })
        .take(limit)
}
