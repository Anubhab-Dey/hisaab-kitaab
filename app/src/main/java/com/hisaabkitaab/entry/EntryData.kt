package com.hisaabkitaab.entry

import com.hisaabkitaab.backup.Receipts
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.Attachment
import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.RecentLineRow
import com.hisaabkitaab.data.db.Template
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.EntrySave
import com.hisaabkitaab.ledger.Ledger
import com.hisaabkitaab.ledger.LedgerException
import com.hisaabkitaab.ledger.LedgerProblem
import com.hisaabkitaab.ledger.LedgerQueries
import com.hisaabkitaab.ledger.Templates
import com.hisaabkitaab.ledger.TxnDraft
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.io.InputStream
import java.time.Clock
import java.time.LocalDate

/** A transaction in a list or picker: what it was, what it went through, and its size. */
data class TxnSummary(
    val id: Long,
    val kind: TxnKind,
    val date: LocalDate,
    val title: String?,
    /** Money going in, which equals money going out. */
    val size: Long,
    /** Categories ("Shopping, Food"), or "Cash → SBI savings" for a transfer. */
    val what: String,
    /** The accounts and people the money went through. */
    val via: String,
) {
    /** The line a list shows first: the title, or what it was. */
    val headline: String get() = title ?: what

    companion object {
        /** Groups recent lines into one summary per transaction, keeping their order. Pure. */
        fun fromLines(rows: List<RecentLineRow>): List<TxnSummary> =
            rows.groupBy { it.txnId }.map { (id, lines) ->
                val first = lines.first()
                val categories = lines.filter { it.bucketKind == BucketKind.CATEGORY }.map { it.bucketName }.distinct()
                val money = lines.filter { it.bucketKind == BucketKind.ACCOUNT || it.bucketKind == BucketKind.PERSON }
                val outs = money.filter { it.amount < 0 }.map { it.bucketName }.distinct()
                val ins = money.filter { it.amount > 0 }.map { it.bucketName }.distinct()
                val what = when {
                    categories.isNotEmpty() -> categories.joinToString(", ")
                    outs.isNotEmpty() && ins.isNotEmpty() -> outs.joinToString(", ") + " → " + ins.joinToString(", ")
                    else -> lines.map { it.bucketName }.distinct().joinToString(", ")
                }
                val via = when (first.kind) {
                    TxnKind.SPEND -> outs
                    TxnKind.INCOME, TxnKind.REFUND -> ins
                    else -> emptyList()
                }.joinToString(", ")
                TxnSummary(
                    id = id,
                    kind = first.kind,
                    date = first.onDate,
                    title = first.title,
                    size = lines.filter { it.amount > 0 }.sumOf { it.amount },
                    what = what,
                    via = via,
                )
            }
    }
}

/** What the sheet fills in for a new entry: the account used last time and recent categories. */
data class Suggestions(val account: Long? = null, val categories: List<Long> = emptyList())

/** A purchase as a refund needs it: the categories it spent on and the accounts that paid. */
data class PurchaseFacts(val id: Long, val categories: List<Long>, val paidWith: List<Long>)

/**
 * Everything the add and edit sheet reads and writes. The app's implementation is
 * [AppEntryData]; the shell's own tests run without one.
 */
interface EntryData {
    suspend fun choices(): EntryChoices
    suspend fun suggestions(mode: EntryMode, refund: Boolean): Suggestions
    suspend fun balances(): Map<Long, Long>

    /** The saved transaction as a form, or null if the sheet does not edit its kind. */
    suspend fun formFor(txnId: Long): EntryForm?
    suspend fun copyOf(txnId: Long, date: LocalDate): EntryForm?
    suspend fun purchase(txnId: Long): PurchaseFacts?

    /** Checks and saves; throws [LedgerException] with every problem if the ledger refuses. */
    suspend fun save(form: EntryForm): Long
    suspend fun undoLast(txnId: Long)

    suspend fun templates(): List<Template>
    suspend fun formFromTemplate(templateId: Long, date: LocalDate): EntryForm?
    suspend fun saveTemplate(name: String, draft: TxnDraft): Long
    suspend fun deleteTemplate(templateId: Long)

    suspend fun createAccount(name: String, type: AccountType): Long
    suspend fun createCategory(name: String, direction: CategoryDirection): Long
    suspend fun createPerson(name: String): Long
    suspend fun createTag(name: String): Long

    suspend fun recent(kinds: Set<TxnKind>, limit: Int = 200): List<TxnSummary>
    fun recentFlow(limit: Int = 200): Flow<List<TxnSummary>>

    /** Null when receipts cannot be stored here. */
    val canAttach: Boolean
    suspend fun addReceipt(source: InputStream, fileName: String, mime: String): Attachment
    suspend fun receipts(ids: Collection<Long>): List<Attachment>
}

/**
 * The add sheet's data, read from whichever database is open now ([db] is asked on every call,
 * because a restore replaces it). Every write goes through [Ledger] or [Templates].
 */
class AppEntryData(
    private val db: () -> AppDatabase,
    private val databases: Flow<AppDatabase>,
    private val receiptStore: Receipts?,
    private val clock: Clock = Clock.systemUTC(),
) : EntryData {
    private fun ledger() = Ledger(db(), clock)

    override suspend fun choices(): EntryChoices {
        val d = db().entryDao()
        val buckets = d.bucketRows().mapNotNull { r ->
            val kind = BucketChoice.kindOf(r.kind, r.direction) ?: return@mapNotNull null
            BucketChoice(
                id = r.id,
                kind = kind,
                name = r.name,
                archived = r.archivedAt != null,
                accountType = r.accountType,
                parentId = r.parentId,
                icon = r.icon,
                colour = r.colour,
                sortOrder = r.sortOrder,
            )
        }
        return EntryChoices(buckets, d.allTags())
    }

    override suspend fun suggestions(mode: EntryMode, refund: Boolean): Suggestions {
        val d = db().entryDao()
        val account = when (mode) {
            EntryMode.SPENT -> d.lastAccount(TxnKind.SPEND, outgoing = true)
            EntryMode.RECEIVED -> d.lastAccount(if (refund) TxnKind.REFUND else TxnKind.INCOME, outgoing = false)
                ?: d.lastAccount(TxnKind.SPEND, outgoing = true)
            EntryMode.TRANSFER -> d.lastAccount(TxnKind.TRANSFER, outgoing = true)
                ?: d.lastAccount(TxnKind.SPEND, outgoing = true)
        }
        val direction = when {
            mode == EntryMode.SPENT -> CategoryDirection.SPENDING
            mode == EntryMode.RECEIVED && refund -> CategoryDirection.SPENDING
            mode == EntryMode.RECEIVED -> CategoryDirection.INCOME
            else -> null
        }
        val categories = direction?.let { d.recentCategories(it, RECENT_CATEGORIES) }.orEmpty()
        return Suggestions(account, categories)
    }

    override suspend fun balances(): Map<Long, Long> = LedgerQueries(db()).balances()

    override suspend fun formFor(txnId: Long): EntryForm? {
        val database = db()
        val draft = try {
            Ledger(database, clock).draftOf(txnId)
        } catch (_: LedgerException) {
            return null
        }
        val refundOf = database.operationsDao().purchaseOf(txnId)
        val receipts = database.receiptsDao().forTxn(txnId).map { it.id }
        return EntryForm.fromDraft(draft, txnId = txnId, refundOf = refundOf, attachmentIds = receipts)
    }

    override suspend fun copyOf(txnId: Long, date: LocalDate): EntryForm? = try {
        EntryForm.fromDraft(ledger().copyDraft(txnId, date))
    } catch (_: LedgerException) {
        null
    }

    override suspend fun purchase(txnId: Long): PurchaseFacts? {
        val database = db()
        val draft = try {
            Ledger(database, clock).draftOf(txnId)
        } catch (_: LedgerException) {
            return null
        }
        if (draft.kind != TxnKind.SPEND) return null
        val facts = database.ledgerDao().bucketFacts(draft.lines.map { it.bucketId }.toSet()).associateBy { it.id }
        val categories = draft.lines.filter { facts[it.bucketId]?.direction == CategoryDirection.SPENDING && it.amount > 0 }
            .map { it.bucketId }.distinct()
        val paidWith = draft.lines.filter { facts[it.bucketId]?.kind == BucketKind.ACCOUNT && it.amount < 0 }
            .map { it.bucketId }.distinct()
        return PurchaseFacts(txnId, categories, paidWith)
    }

    override suspend fun save(form: EntryForm): Long {
        val draft = when (val r = form.toDraft()) {
            is DraftResult.Ready -> r.draft
            is DraftResult.NotReady -> throw LedgerException(
                r.problems.map { LedgerProblem.Invalid(it.message(form.mode, form.refund) { p -> p.toString() }) },
            )
        }
        return ledger().saveEntry(
            EntrySave(
                draft = draft,
                txnId = form.txnId,
                refundOf = form.refundOf.takeIf { form.kind == TxnKind.REFUND },
                attachmentIds = form.attachmentIds.toSet(),
            ),
        )
    }

    override suspend fun undoLast(txnId: Long) = ledger().undoLast(txnId)

    override suspend fun templates(): List<Template> = Templates(db(), ledger()).list()

    override suspend fun formFromTemplate(templateId: Long, date: LocalDate): EntryForm? = try {
        EntryForm.fromDraft(Templates(db(), ledger()).draft(templateId, date))
    } catch (_: LedgerException) {
        null
    }

    override suspend fun saveTemplate(name: String, draft: TxnDraft): Long {
        val t = Templates(db(), ledger())
        return t.save(name, draft, position = t.list().size)
    }

    override suspend fun deleteTemplate(templateId: Long) = Templates(db(), ledger()).delete(templateId)

    override suspend fun createAccount(name: String, type: AccountType): Long = ledger().createAccount(name, type)

    override suspend fun createCategory(name: String, direction: CategoryDirection): Long =
        ledger().createCategory(name, direction)

    override suspend fun createPerson(name: String): Long = ledger().createPerson(name)

    override suspend fun createTag(name: String): Long = ledger().createTag(name)

    override suspend fun recent(kinds: Set<TxnKind>, limit: Int): List<TxnSummary> =
        TxnSummary.fromLines(db().entryDao().recentLinesOfKinds(kinds.map { it.code }, limit))

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun recentFlow(limit: Int): Flow<List<TxnSummary>> =
        databases.flatMapLatest { it.entryDao().recentLines(limit) }.map { TxnSummary.fromLines(it) }

    override val canAttach: Boolean get() = receiptStore != null

    override suspend fun addReceipt(source: InputStream, fileName: String, mime: String): Attachment =
        requireNotNull(receiptStore) { "Receipts cannot be stored here" }.add(source, fileName, mime)

    override suspend fun receipts(ids: Collection<Long>): List<Attachment> {
        val dao = db().receiptsDao()
        return ids.mapNotNull { dao.byId(it) }
    }

    private companion object {
        const val RECENT_CATEGORIES = 6
    }
}
