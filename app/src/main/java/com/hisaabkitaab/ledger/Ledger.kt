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
import com.hisaabkitaab.data.db.TxnAttachment
import com.hisaabkitaab.data.db.TxnPerson
import com.hisaabkitaab.data.db.TxnTag
import com.hisaabkitaab.data.db.Reconciliation
import com.hisaabkitaab.data.db.SystemRole
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.data.db.TxnLink
import com.hisaabkitaab.data.db.TxnLinkKind
import com.hisaabkitaab.data.db.TxnRevision
import com.hisaabkitaab.data.db.codeOf
import androidx.room3.withWriteTransaction
import java.time.Clock
import java.time.LocalDate

/**
 * The one ledger writer. Every write of money goes through here: it checks the draft against
 * [LedgerRules] and the database's current state inside one write transaction, then saves it.
 * If anything is wrong, nothing is saved and a [LedgerException] lists every problem found.
 *
 * Screens never write to the database directly.
 */
class Ledger(private val db: AppDatabase, private val clock: Clock = Clock.systemUTC()) {
    private val dao = db.ledgerDao()
    private val ops = db.operationsDao()

    // --- Buckets and tags -----------------------------------------------------------------

    suspend fun createAccount(
        name: String,
        type: AccountType,
        isPrivate: Boolean = false,
        inNetWorth: Boolean = true,
        last4: String? = null,
        note: String? = null,
    ): Long = db.withWriteTransaction {
        if (last4 != null && !LAST4.matches(last4)) refuse(LedgerProblem.Invalid(LAST4_PROBLEM))
        createAccountInTx(name, type, isPrivate, inNetWorth, last4, note)
    }

    private suspend fun createAccountInTx(
        name: String,
        type: AccountType,
        isPrivate: Boolean,
        inNetWorth: Boolean,
        last4: String?,
        note: String?,
    ): Long {
        val cleanName = requireName(name)
        val id = insertBucket(BucketKind.ACCOUNT, cleanName)
        dao.insertAccount(AccountDetail(id, type, isPrivate, inNetWorth, last4, note.clean()))
        return id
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

    suspend fun createPerson(name: String, note: String? = null): Long = db.withWriteTransaction { createPersonInTx(name, note) }

    private suspend fun createPersonInTx(name: String, note: String?): Long {
        val id = insertBucket(BucketKind.PERSON, requireName(name))
        dao.insertPerson(PersonDetail(id, note.clean()))
        return id
    }

    suspend fun createTag(name: String, colour: String? = null): Long = db.withWriteTransaction {
        val cleanName = requireName(name)
        if (dao.tagByName(cleanName) != null) {
            refuse(LedgerProblem.Invalid("A tag named \"$cleanName\" already exists"))
        }
        dao.insertTag(Tag(name = cleanName, colour = colour))
    }

    // --- Editing accounts, categories, people and tags (thread 7) -------------------------
    //
    // None of these touch a line, so every balance and every transaction stays exactly as it
    // was. A category's direction and parent are not changed here: moving goes through
    // Organiser.moveCategory, which checks the tree, and direction never changes once lines use it.

    /**
     * Adds or changes an account and, when [AccountSave.opening] is given, its opening balance,
     * all in one write. [AccountSave.isPrivate] null leaves privacy as it is. An account can be
     * made private only while a PIN is set, or nothing could ever show it again (decision 0012).
     */
    suspend fun saveAccount(save: AccountSave): Long = db.withWriteTransaction {
        if (save.isPrivate == true && !ops.hasPin()) {
            refuse(LedgerProblem.Invalid("Set a PIN in App lock before making an account private"))
        }
        val id = if (save.id == null) {
            createAccountInTx(save.name, save.type, save.isPrivate == true, save.inNetWorth, checkLast4(save.last4), save.note)
        } else {
            val facts = dao.bucketFacts(listOf(save.id)).singleOrNull() ?: refuse(LedgerProblem.UnknownBucket(save.id))
            if (facts.kind != BucketKind.ACCOUNT) refuse(LedgerProblem.Invalid("${save.id} is not an account"))
            val cleanName = requireName(save.name)
            ops.renameBucket(save.id, cleanName)
            ops.updateAccount(save.id, save.type, save.inNetWorth, checkLast4(save.last4), save.note.clean())
            save.isPrivate?.let { ops.setAccountPrivate(save.id, it) }
            save.id
        }
        save.opening?.let { setOpeningInTx(id, it.amount, it.onDate) }
        id
    }

    /** Adds or changes a person and, when given, what was between you before the app. */
    suspend fun savePerson(save: PersonSave): Long = db.withWriteTransaction {
        val id = if (save.id == null) {
            createPersonInTx(save.name, save.note)
        } else {
            val facts = dao.bucketFacts(listOf(save.id)).singleOrNull() ?: refuse(LedgerProblem.UnknownBucket(save.id))
            if (facts.kind != BucketKind.PERSON) refuse(LedgerProblem.Invalid("${save.id} is not a person"))
            ops.renameBucket(save.id, requireName(save.name))
            ops.updatePersonNote(save.id, save.note.clean())
            save.id
        }
        save.opening?.let { setOpeningInTx(id, it.amount, it.onDate) }
        id
    }

    /** Renames a category and sets its icon key and colour (null for the automatic tint). */
    suspend fun updateCategory(categoryId: Long, name: String, icon: String?, colour: String?): Unit = db.withWriteTransaction {
        dao.category(categoryId) ?: refuse(LedgerProblem.Invalid("$categoryId is not a category"))
        ops.renameBucket(categoryId, requireName(name))
        ops.updateCategoryLook(categoryId, icon.clean(), colour.clean())
    }

    /** Renames a tag. Tag names stay unique, letter case ignored. */
    suspend fun renameTag(tagId: Long, name: String): Unit = db.withWriteTransaction {
        ops.tag(tagId) ?: refuse(LedgerProblem.UnknownTag(tagId))
        val cleanName = requireName(name)
        val other = dao.tagByName(cleanName)
        if (other != null && other.id != tagId) {
            refuse(LedgerProblem.Invalid("A tag named \"$cleanName\" already exists"))
        }
        ops.renameTag(tagId, cleanName)
    }

    private fun checkLast4(last4: String?): String? {
        val clean = last4.clean() ?: return null
        if (!LAST4.matches(clean)) refuse(LedgerProblem.Invalid(LAST4_PROBLEM))
        return clean
    }

    private suspend fun insertBucket(kind: BucketKind, name: String): Long =
        dao.insertBucket(Bucket(kind = kind, name = name, createdAt = clock.millis()))

    // --- Transactions ---------------------------------------------------------------------

    /** Checks and saves a new transaction. Returns its id. */
    suspend fun create(draft: TxnDraft): Long = db.withWriteTransaction { createInTx(draft) }

    /**
     * Replaces a transaction's content with [draft]. Lines whose [LineDraft.id] matches an
     * existing line are updated in place and keep their id; lines without an id are added;
     * existing lines left out of the draft are removed.
     */
    suspend fun update(txnId: Long, draft: TxnDraft): Unit = db.withWriteTransaction { updateInTx(txnId, draft) }

    internal suspend fun createInTx(draft: TxnDraft): Long {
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
        record(txnId, RevisionAction.CREATED)
        return txnId
    }

    internal suspend fun updateInTx(txnId: Long, draft: TxnDraft) {
        val existing = dao.txn(txnId) ?: refuse(LedgerProblem.TxnNotFound(txnId))
        if (existing.deletedAt != null) refuse(LedgerProblem.TxnInBin(txnId))
        writeContent(existing, draft)
        record(txnId, RevisionAction.EDITED)
        checkRefunds(txnId)
    }

    /** Validates [draft] and writes it over [existing]. No revision; callers record one. */
    private suspend fun writeContent(
        existing: Txn,
        draft: TxnDraft,
        extraKeptBuckets: Set<Long> = emptySet(),
        extraKeptTags: Set<Long> = emptySet(),
    ) {
        val txnId = existing.id
        val ctx = context(draft, existingId = txnId).let {
            it.copy(keptBucketIds = it.keptBucketIds + extraKeptBuckets, keptTagIds = it.keptTagIds + extraKeptTags)
        }
        val problems = LedgerRules.check(draft, ctx)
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

    /** The problems [create] would find with [draft], without saving anything. */
    suspend fun check(draft: TxnDraft): List<LedgerProblem> = db.withWriteTransaction {
        LedgerRules.check(draft, context(draft, existingId = null))
    }

    // --- Reading a transaction back -------------------------------------------------------

    /** The transaction as it stands, or null if it does not exist (purged). */
    suspend fun snapshot(txnId: Long): TxnSnapshot? {
        val txn = dao.txn(txnId) ?: return null
        return TxnSnapshot(
            kind = txn.kind,
            onDate = txn.onDate,
            atTime = txn.atTime,
            title = txn.title,
            note = txn.note,
            deletedAt = txn.deletedAt,
            tagIds = dao.txnTagIds(txnId),
            personIds = dao.txnPersonIds(txnId),
            lines = dao.lines(txnId).map {
                LineSnapshot(it.id, it.bucketId, it.amount, it.origAmount, it.origCurrency, it.rate, it.note, dao.lineTagIds(it.id))
            },
        )
    }

    /** A draft of the transaction as it stands, with line ids, ready to change and [update]. */
    suspend fun draftOf(txnId: Long): TxnDraft {
        val s = snapshot(txnId) ?: refuse(LedgerProblem.TxnNotFound(txnId))
        return s.toDraft(keepLineIds = s.lines.map { it.id }.toSet())
    }

    /**
     * A copy of a transaction as a new draft on [onDate]: same lines, amounts, tags and people,
     * no line ids. Save it with [create], or let the add screen change it first.
     */
    suspend fun copyDraft(txnId: Long, onDate: LocalDate): TxnDraft =
        draftOf(txnId).let { d -> d.copy(onDate = onDate, lines = d.lines.map { it.copy(id = null) }) }

    /** Copies a transaction to [onDate] and saves the copy. Returns the new id. */
    suspend fun duplicate(txnId: Long, onDate: LocalDate): Long = db.withWriteTransaction {
        createInTx(copyDraft(txnId, onDate))
    }

    // --- Edit history and undo ------------------------------------------------------------

    /** Every saved state of a transaction, oldest first. */
    suspend fun history(txnId: Long): List<HistoryEntry> = ops.revisions(txnId).map {
        HistoryEntry(it.id, it.at, codeOf<RevisionAction>(it.action), SnapshotCodec.decode(it.snapshot))
    }

    private suspend fun record(txnId: Long, action: RevisionAction, undoes: Long? = null) {
        val snapshot = snapshot(txnId)!!.copy(undoes = undoes)
        ops.insertRevision(TxnRevision(txnId = txnId, at = clock.millis(), action = action.code, snapshot = SnapshotCodec.encode(snapshot)))
    }

    /**
     * Reverses the last change to a transaction that has not been undone yet. Undoing again
     * steps further back. Undoing its creation moves it to the bin.
     *
     * Refused when something other than the ledger's own edits (a merge or split of categories)
     * changed the transaction after that edit: the old state might no longer make sense.
     */
    suspend fun undoLast(txnId: Long): Unit = db.withWriteTransaction { undoInTx(txnId) }

    /** Undoes the last change to each transaction, all or nothing (for bulk edits). */
    suspend fun undoLast(txnIds: Collection<Long>): Unit = db.withWriteTransaction {
        forEach(txnIds) { undoInTx(it) }
    }

    /** Whether [undoLast] would do something for this transaction. */
    suspend fun canUndo(txnId: Long): Boolean = db.withWriteTransaction {
        val stack = undoStack(txnId)
        val current = snapshot(txnId)
        stack.isNotEmpty() && current != null &&
            current.comparable() == SnapshotCodec.decode(stack.last().snapshot).comparable()
    }

    private suspend fun undoStack(txnId: Long): List<TxnRevision> {
        val stack = ArrayDeque<TxnRevision>()
        for (r in ops.revisions(txnId)) {
            if (r.action == RevisionAction.UNDONE.code) {
                val undid = SnapshotCodec.decode(r.snapshot).undoes
                stack.removeAll { it.id == undid }
            } else {
                stack.addLast(r)
            }
        }
        return stack
    }

    private suspend fun undoInTx(txnId: Long) {
        val existing = dao.txn(txnId) ?: refuse(LedgerProblem.TxnNotFound(txnId))
        val stack = undoStack(txnId)
        val top = stack.lastOrNull() ?: refuse(LedgerProblem.NothingToUndo(txnId))
        val current = snapshot(txnId)!!
        if (current.comparable() != SnapshotCodec.decode(top.snapshot).comparable()) {
            refuse(LedgerProblem.ChangedSince(txnId))
        }
        if (stack.size == 1) {
            // Undoing the creation: the transaction goes to the bin, where it can be restored.
            ops.setDeletedAt(txnId, clock.millis(), clock.millis())
        } else {
            val target = SnapshotCodec.decode(stack[stack.size - 2].snapshot)
            if (target.copy(deletedAt = null).comparable() != current.copy(deletedAt = null).comparable()) {
                val draft = target.toDraft(keepLineIds = current.lines.map { it.id }.toSet())
                writeContent(
                    existing,
                    draft,
                    extraKeptBuckets = target.lines.map { it.bucketId }.toSet() + target.personIds,
                    extraKeptTags = (target.tagIds + target.lines.flatMap { it.tagIds }).toSet(),
                )
            }
            if (target.deletedAt != existing.deletedAt) ops.setDeletedAt(txnId, target.deletedAt, clock.millis())
        }
        record(txnId, RevisionAction.UNDONE, undoes = top.id)
        checkRefunds(txnId)
    }

    /** Line ids are not shown to anyone, and an undo may recreate a line under a new id. */
    private fun TxnSnapshot.comparable() = state().copy(lines = lines.map { it.copy(id = 0) })

    // --- Bin ------------------------------------------------------------------------------

    /** Moves a transaction to the bin. It stops counting everywhere, and can be restored for 30 days. */
    suspend fun moveToBin(txnId: Long): Unit = db.withWriteTransaction { binInTx(txnId) }

    suspend fun moveToBin(txnIds: Collection<Long>): Unit = db.withWriteTransaction {
        forEach(txnIds) { binInTx(it) }
    }

    internal suspend fun binInTx(txnId: Long) {
        val txn = dao.txn(txnId) ?: refuse(LedgerProblem.TxnNotFound(txnId))
        if (txn.deletedAt != null) refuse(LedgerProblem.TxnInBin(txnId))
        ops.setDeletedAt(txnId, clock.millis(), clock.millis())
        record(txnId, RevisionAction.BINNED)
    }

    /** Brings a transaction back from the bin, as it was. */
    suspend fun restore(txnId: Long): Unit = db.withWriteTransaction { restoreInTx(txnId) }

    suspend fun restore(txnIds: Collection<Long>): Unit = db.withWriteTransaction {
        forEach(txnIds) { restoreInTx(it) }
    }

    private suspend fun restoreInTx(txnId: Long) {
        val txn = dao.txn(txnId) ?: refuse(LedgerProblem.TxnNotFound(txnId))
        if (txn.deletedAt == null) refuse(LedgerProblem.TxnNotInBin(txnId))
        ops.setDeletedAt(txnId, null, clock.millis())
        record(txnId, RevisionAction.RESTORED)
        checkRefunds(txnId)
    }

    /** Deletes one binned transaction for good, with its lines, history and links. */
    suspend fun deleteForever(txnId: Long): Unit = db.withWriteTransaction {
        val txn = dao.txn(txnId) ?: refuse(LedgerProblem.TxnNotFound(txnId))
        if (txn.deletedAt == null) refuse(LedgerProblem.TxnNotInBin(txnId))
        ops.deleteTxns(listOf(txnId))
    }

    /** Deletes binned transactions for good, all or nothing. */
    suspend fun deleteForever(txnIds: Collection<Long>): Unit = db.withWriteTransaction {
        forEach(txnIds) { id ->
            val txn = dao.txn(id) ?: refuse(LedgerProblem.TxnNotFound(id))
            if (txn.deletedAt == null) refuse(LedgerProblem.TxnNotInBin(id))
            ops.deleteTxns(listOf(id))
        }
    }

    /**
     * Deletes for good every transaction that has been in the bin for [BIN_DAYS] days or more.
     * Run daily (scheduled by the app shell) and safe to run any number of times. Returns how
     * many were deleted.
     */
    suspend fun emptyBin(): Int = db.withWriteTransaction {
        val cutoff = clock.millis() - BIN_DAYS * DAY_MILLIS
        val ids = ops.binnedAtOrBefore(cutoff)
        ids.chunked(CHUNK).forEach { ops.deleteTxns(it) }
        ids.size
    }

    // --- Bulk edit ------------------------------------------------------------------------

    /**
     * Applies one change to many transactions, all or nothing. Each changed transaction gets
     * its own revision, so [undoLast] with the same ids reverses the whole bulk edit.
     * Transactions the change does not affect are left alone. Returns the ids that changed.
     */
    suspend fun bulkEdit(txnIds: Collection<Long>, change: BulkChange): List<Long> = db.withWriteTransaction {
        val changed = mutableListOf<Long>()
        forEach(txnIds) { id ->
            val before = draftOf(id)
            val after = change.applyTo(before)
            if (after != before) {
                updateInTx(id, after)
                changed += id
            }
        }
        changed
    }

    // --- Saving from the add and edit sheet -------------------------------------------------

    /**
     * Saves what the add or edit sheet holds, all or nothing: the transaction itself (new when
     * [EntrySave.txnId] is null), which purchase it refunds, and exactly which receipts it has.
     * Returns the transaction id.
     *
     * The refund link is part of the entry: a refund may point at one purchase, any other kind at
     * none. Receipts and the link are not part of the edit history, so undoing an edit leaves them
     * as they are (see docs/decisions/0007).
     */
    suspend fun saveEntry(entry: EntrySave): Long = db.withWriteTransaction {
        val draft = entry.draft
        val refundOf = entry.refundOf
        if (refundOf != null && draft.kind != TxnKind.REFUND) {
            refuse(LedgerProblem.Invalid("Only a refund can be linked to a purchase"))
        }
        if (refundOf != null && refundOf == entry.txnId) {
            refuse(LedgerProblem.Invalid("A transaction cannot refund itself"))
        }
        val id = if (entry.txnId == null) {
            createInTx(draft)
        } else {
            // Drop a link that is going away first, so the new amounts are not checked against it.
            val old = ops.purchaseOf(entry.txnId)
            if (old != null && old != refundOf) ops.deleteLink(entry.txnId, old, TxnLinkKind.REFUND_OF)
            updateInTx(entry.txnId, draft)
            entry.txnId
        }
        if (refundOf != null && ops.purchaseOf(id) != refundOf) {
            requireRefundable(refundOf)
            ops.insertLink(TxnLink(fromTxnId = id, toTxnId = refundOf, kind = TxnLinkKind.REFUND_OF))
            checkRefunds(id)
        }
        val receipts = db.receiptsDao()
        val had = receipts.forTxn(id).map { it.id }.toSet()
        val wanted = entry.attachmentIds
        (had - wanted).forEach { receipts.unlink(id, it) }
        (wanted - had).forEach {
            receipts.byId(it) ?: refuse(LedgerProblem.Invalid("Receipt $it does not exist"))
            receipts.link(TxnAttachment(id, it))
        }
        id
    }

    // --- Refunds --------------------------------------------------------------------------

    /**
     * Saves a refund (or cashback) of [purchaseId] and links the two. The refund's categories
     * must be ones the purchase spent on, and all live refunds together can never return more
     * to a category than the purchase spent there.
     */
    suspend fun createRefund(purchaseId: Long, draft: TxnDraft): Long = db.withWriteTransaction {
        if (draft.kind != TxnKind.REFUND) refuse(LedgerProblem.Invalid("A refund must have the kind refund"))
        requireRefundable(purchaseId)
        val id = createInTx(draft)
        ops.insertLink(TxnLink(fromTxnId = id, toTxnId = purchaseId, kind = TxnLinkKind.REFUND_OF))
        checkRefunds(id)
        id
    }

    /** Links an existing refund to the purchase it refunds. */
    suspend fun linkRefund(refundId: Long, purchaseId: Long): Unit = db.withWriteTransaction {
        val refund = dao.txn(refundId) ?: refuse(LedgerProblem.TxnNotFound(refundId))
        if (refund.kind != TxnKind.REFUND) refuse(LedgerProblem.Invalid("Transaction $refundId is not a refund"))
        if (ops.purchaseOf(refundId) != null) refuse(LedgerProblem.Invalid("Refund $refundId is already linked to a purchase"))
        requireRefundable(purchaseId)
        ops.insertLink(TxnLink(fromTxnId = refundId, toTxnId = purchaseId, kind = TxnLinkKind.REFUND_OF))
        checkRefunds(refundId)
    }

    suspend fun unlinkRefund(refundId: Long): Unit = db.withWriteTransaction {
        val purchase = ops.purchaseOf(refundId) ?: refuse(LedgerProblem.Invalid("Refund $refundId is not linked"))
        ops.deleteLink(refundId, purchase, TxnLinkKind.REFUND_OF)
    }

    /** What a purchase cost, what came back, and what it cost in the end. */
    suspend fun refundSummary(purchaseId: Long): RefundSummary = db.withWriteTransaction {
        val spent = spendingTotals(purchaseId).values.sum()
        val refunds = ops.liveRefundsOf(purchaseId)
        val returned = -refunds.sumOf { spendingTotals(it).values.sum() }
        RefundSummary(purchaseId, spent, returned, refunds)
    }

    private suspend fun requireRefundable(purchaseId: Long) {
        val purchase = dao.txn(purchaseId) ?: refuse(LedgerProblem.TxnNotFound(purchaseId))
        if (purchase.deletedAt != null) refuse(LedgerProblem.TxnInBin(purchaseId))
        if (purchase.kind != TxnKind.SPEND) refuse(LedgerProblem.Invalid("Only a purchase (spend) can be refunded"))
    }

    /** Re-checks refund limits for a purchase and its refunds after [txnId] changed. */
    private suspend fun checkRefunds(txnId: Long) {
        val purchaseId = ops.purchaseOf(txnId) ?: txnId
        val refunds = ops.liveRefundsOf(purchaseId)
        if (refunds.isEmpty()) return
        val spent = spendingTotals(purchaseId)
        val returned = mutableMapOf<Long, Long>()
        refunds.forEach { r -> spendingTotals(r).forEach { (c, v) -> returned[c] = (returned[c] ?: 0) - v } }
        val problems = returned.mapNotNull { (category, back) ->
            val paid = spent[category]
            when {
                paid == null || paid <= 0 -> LedgerProblem.RefundCategoryNotOnPurchase(purchaseId, category)
                back > paid -> LedgerProblem.RefundTooLarge(purchaseId, category, back - paid)
                else -> null
            }
        }
        if (problems.isNotEmpty()) throw LedgerException(problems)
    }

    /** Net amount per spending category in one transaction. */
    private suspend fun spendingTotals(txnId: Long): Map<Long, Long> {
        val lines = dao.lines(txnId)
        val facts = dao.bucketFacts(lines.map { it.bucketId }.toSet()).associateBy { it.id }
        return lines
            .filter { facts[it.bucketId]?.direction == CategoryDirection.SPENDING }
            .groupBy { it.bucketId }
            .mapValues { (_, ls) -> ls.sumOf { it.amount } }
    }

    // --- Opening balance and reconcile ----------------------------------------------------

    /**
     * Sets what an account had (or what a person owed) before you started using the app.
     * Positive: money in the account, or the person owes you. Changing it edits the same
     * opening transaction; setting zero moves it to the bin. Returns the transaction id, or null.
     */
    suspend fun setOpeningBalance(bucketId: Long, amount: Long, onDate: LocalDate): Long? =
        db.withWriteTransaction { setOpeningInTx(bucketId, amount, onDate) }

    private suspend fun setOpeningInTx(bucketId: Long, amount: Long, onDate: LocalDate): Long? {
        val facts = dao.bucketFacts(listOf(bucketId)).singleOrNull() ?: refuse(LedgerProblem.UnknownBucket(bucketId))
        if (facts.kind != BucketKind.ACCOUNT && facts.kind != BucketKind.PERSON) {
            refuse(LedgerProblem.Invalid("Only an account or a person has an opening balance"))
        }
        val opening = dao.systemBucketId(SystemRole.OPENING)!!
        val existingId = ops.openingTxnFor(bucketId)
        if (amount == 0L) {
            existingId?.let { binInTx(it) }
            return null
        }
        val old = existingId?.let { dao.lines(it) }.orEmpty()
        val draft = TxnDraft(
            kind = TxnKind.OPENING,
            onDate = onDate,
            title = OPENING_TITLE,
            lines = listOf(
                LineDraft(bucketId, amount, id = old.firstOrNull { it.bucketId == bucketId }?.id),
                LineDraft(opening, -amount, id = old.firstOrNull { it.bucketId == opening }?.id),
            ),
        )
        return if (existingId == null) createInTx(draft) else updateInTx(existingId, draft).let { existingId }
    }

    /**
     * Records that [accountId] really held [realBalance] paise at the end of [onDate]. If the
     * app's figure differs, an adjustment transaction makes up the difference (against the
     * Adjustments bookkeeping bucket, so it never counts as spending or income).
     */
    suspend fun reconcile(accountId: Long, onDate: LocalDate, realBalance: Long): ReconcileResult =
        db.withWriteTransaction {
            val facts = dao.bucketFacts(listOf(accountId)).singleOrNull() ?: refuse(LedgerProblem.UnknownBucket(accountId))
            if (facts.kind != BucketKind.ACCOUNT) refuse(LedgerProblem.Invalid("Only an account can be reconciled"))
            if (facts.archivedAt != null) refuse(LedgerProblem.ArchivedBucket(accountId))
            val appBalance = ops.balanceAsOf(accountId, onDate)
            val difference = Math.subtractExact(realBalance, appBalance)
            val adjustId = if (difference != 0L) {
                val adjustments = dao.systemBucketId(SystemRole.ADJUSTMENT)!!
                createInTx(
                    TxnDraft(
                        kind = TxnKind.ADJUSTMENT,
                        onDate = onDate,
                        title = ADJUSTMENT_TITLE,
                        lines = listOf(LineDraft(accountId, difference), LineDraft(adjustments, -difference)),
                    ),
                )
            } else {
                null
            }
            val id = ops.insertReconciliation(
                Reconciliation(
                    accountId = accountId,
                    onDate = onDate,
                    realBalance = realBalance,
                    adjustTxnId = adjustId,
                    createdAt = clock.millis(),
                ),
            )
            ReconcileResult(id, appBalance, realBalance, difference, adjustId)
        }

    // --- Helpers --------------------------------------------------------------------------

    /** Runs [block] for each id, gathering every problem (tagged with its id) before failing. */
    private suspend fun forEach(ids: Collection<Long>, block: suspend (Long) -> Unit) {
        val problems = mutableListOf<LedgerProblem>()
        for (id in ids.distinct()) {
            try {
                block(id)
            } catch (e: LedgerException) {
                problems += e.problems.map { LedgerProblem.ForTxn(id, it) }
            }
        }
        if (problems.isNotEmpty()) throw LedgerException(problems)
    }

    private fun requireName(name: String): String =
        name.trim().ifEmpty { refuse(LedgerProblem.Invalid("A name cannot be empty")) }

    private fun String?.clean(): String? = this?.trim()?.ifEmpty { null }

    private fun refuse(problem: LedgerProblem): Nothing = throw LedgerException(listOf(problem))

    companion object {
        const val INR = "INR"
        private val LAST4 = Regex("\\d{4}")
        private const val LAST4_PROBLEM = "Last four digits must be exactly four digits"
        const val BIN_DAYS = 30L
        const val OPENING_TITLE = "Opening balance"
        const val ADJUSTMENT_TITLE = "Balance adjustment"
        private const val DAY_MILLIS = 24L * 60 * 60 * 1000
        private const val CHUNK = 500
    }
}
