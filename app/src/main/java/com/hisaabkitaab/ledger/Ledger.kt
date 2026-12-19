package com.hisaabkitaab.ledger

import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.AccountDetail
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.Bucket
import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.CategoryDetail
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.Line
import com.hisaabkitaab.data.db.LineTag
import com.hisaabkitaab.data.db.PersonDetail
import com.hisaabkitaab.data.db.Tag
import com.hisaabkitaab.data.db.Txn
import com.hisaabkitaab.data.db.TxnPerson
import com.hisaabkitaab.data.db.TxnTag
import androidx.room3.withWriteTransaction
import java.time.Clock

/**
 * The one ledger writer. Every write of money goes through here: it checks the draft against
 * [LedgerRules] and the database's current state inside one write transaction, then saves it.
 * If anything is wrong, nothing is saved and a [LedgerException] lists every problem found.
 *
 * Screens never write to the database directly.
 */
class Ledger(private val db: AppDatabase, private val clock: Clock = Clock.systemUTC()) {
    private val dao = db.ledgerDao()

    // --- Buckets and tags -----------------------------------------------------------------

    suspend fun createAccount(
        name: String,
        type: AccountType,
        isPrivate: Boolean = false,
        inNetWorth: Boolean = true,
        last4: String? = null,
        note: String? = null,
    ): Long = db.withWriteTransaction {
        val cleanName = requireName(name)
        if (last4 != null && !Regex("\\d{4}").matches(last4)) {
            refuse(LedgerProblem.Invalid("Last four digits must be exactly four digits"))
        }
        val id = insertBucket(BucketKind.ACCOUNT, cleanName)
        dao.insertAccount(AccountDetail(id, type, isPrivate, inNetWorth, last4, note.clean()))
        id
    }

    suspend fun createCategory(
        name: String,
        direction: CategoryDirection,
        parentId: Long? = null,
        icon: String? = null,
        colour: String? = null,
    ): Long = db.withWriteTransaction {
        val cleanName = requireName(name)
        if (parentId != null) {
            val parent = dao.category(parentId)
                ?: refuse(LedgerProblem.Invalid("Parent $parentId is not a category"))
            if (dao.bucket(parentId)?.archivedAt != null) refuse(LedgerProblem.ArchivedBucket(parentId))
            if (parent.direction != direction) {
                refuse(LedgerProblem.Invalid("A sub-category must have its parent's direction"))
            }
        }
        val id = insertBucket(BucketKind.CATEGORY, cleanName)
        dao.insertCategory(CategoryDetail(id, parentId, direction, icon, colour))
        id
    }

    suspend fun createPerson(name: String, note: String? = null): Long = db.withWriteTransaction {
        val id = insertBucket(BucketKind.PERSON, requireName(name))
        dao.insertPerson(PersonDetail(id, note.clean()))
        id
    }

    suspend fun createTag(name: String, colour: String? = null): Long = db.withWriteTransaction {
        val cleanName = requireName(name)
        if (dao.tagByName(cleanName) != null) {
            refuse(LedgerProblem.Invalid("A tag named \"$cleanName\" already exists"))
        }
        dao.insertTag(Tag(name = cleanName, colour = colour))
    }

    private suspend fun insertBucket(kind: BucketKind, name: String): Long =
        dao.insertBucket(Bucket(kind = kind, name = name, createdAt = clock.millis()))

    // --- Transactions ---------------------------------------------------------------------

    /** Checks and saves a new transaction. Returns its id. */
    suspend fun create(draft: TxnDraft): Long = db.withWriteTransaction {
        val problems = LedgerRules.check(draft, context(draft, existingId = null))
        if (problems.isNotEmpty()) throw LedgerException(problems)

        val now = clock.millis()
        val txnId = dao.insertTxn(
            Txn(
                kind = draft.kind,
                onDate = draft.onDate,
                atTime = draft.atTime,
                title = draft.title.clean(),
                note = draft.note.clean(),
                createdAt = now,
                updatedAt = now,
            ),
        )
        writeLines(txnId, draft)
        writeTxnTagsAndPeople(txnId, draft)
        txnId
    }

    /**
     * Replaces a transaction's content with [draft]. Lines whose [LineDraft.id] matches an
     * existing line are updated in place and keep their id; lines without an id are added;
     * existing lines left out of the draft are removed.
     */
    suspend fun update(txnId: Long, draft: TxnDraft): Unit = db.withWriteTransaction {
        val existing = dao.txn(txnId) ?: refuse(LedgerProblem.TxnNotFound(txnId))
        if (existing.deletedAt != null) refuse(LedgerProblem.TxnInBin(txnId))

        val problems = LedgerRules.check(draft, context(draft, existingId = txnId))
        if (problems.isNotEmpty()) throw LedgerException(problems)

        dao.updateTxn(
            existing.copy(
                kind = draft.kind,
                onDate = draft.onDate,
                atTime = draft.atTime,
                title = draft.title.clean(),
                note = draft.note.clean(),
                updatedAt = clock.millis(),
            ),
        )
        val keptIds = draft.lines.mapNotNull { it.id }.toSet()
        val removed = dao.lines(txnId).map { it.id }.filter { it !in keptIds }
        if (removed.isNotEmpty()) dao.deleteLines(removed)
        writeLines(txnId, draft)
        dao.clearTxnTags(txnId)
        dao.clearTxnPeople(txnId)
        writeTxnTagsAndPeople(txnId, draft)
    }

    private suspend fun writeLines(txnId: Long, draft: TxnDraft) {
        draft.lines.forEachIndexed { position, l ->
            val row = Line(
                id = l.id ?: 0,
                txnId = txnId,
                bucketId = l.bucketId,
                amount = l.amount,
                // Phase 1 is INR only; foreign currency fills these in phase 4.
                origAmount = l.amount,
                origCurrency = INR,
                rate = "1",
                note = l.note.clean(),
                position = position,
            )
            val lineId = if (l.id != null) {
                dao.updateLine(row)
                dao.clearLineTags(l.id)
                l.id
            } else {
                dao.insertLine(row)
            }
            if (l.tagIds.isNotEmpty()) dao.insertLineTags(l.tagIds.sorted().map { LineTag(lineId, it) })
        }
    }

    private suspend fun writeTxnTagsAndPeople(txnId: Long, draft: TxnDraft) {
        if (draft.tagIds.isNotEmpty()) dao.insertTxnTags(draft.tagIds.sorted().map { TxnTag(txnId, it) })
        if (draft.withPersonIds.isNotEmpty()) {
            dao.insertTxnPeople(draft.withPersonIds.sorted().map { TxnPerson(txnId, it) })
        }
    }

    /** Reads what the rules need to know, inside the same write transaction. */
    private suspend fun context(draft: TxnDraft, existingId: Long?): RuleContext {
        val existingLines = if (existingId != null) dao.lines(existingId) else emptyList()
        val keptBuckets = existingLines.map { it.bucketId }.toSet() +
            (if (existingId != null) dao.txnPersonIds(existingId) else emptyList())
        val keptTags = if (existingId != null) {
            dao.txnTagIds(existingId) + existingLines.flatMap { dao.lineTagIds(it.id) }
        } else {
            emptyList()
        }
        val bucketIds = draft.lines.map { it.bucketId } + draft.withPersonIds
        val tagIds = draft.tagIds + draft.lines.flatMap { it.tagIds }
        return RuleContext(
            buckets = dao.bucketFacts(bucketIds.toSet()).associateBy { it.id },
            tags = dao.tags(tagIds).associateBy { it.id },
            keptBucketIds = keptBuckets,
            keptTagIds = keptTags.toSet(),
            existingLineIds = existingLines.map { it.id }.toSet(),
        )
    }

    private fun requireName(name: String): String =
        name.trim().ifEmpty { refuse(LedgerProblem.Invalid("A name cannot be empty")) }

    private fun String?.clean(): String? = this?.trim()?.ifEmpty { null }

    private fun refuse(problem: LedgerProblem): Nothing = throw LedgerException(listOf(problem))

    companion object {
        const val INR = "INR"
    }
}
