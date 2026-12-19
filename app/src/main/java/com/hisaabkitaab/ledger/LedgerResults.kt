package com.hisaabkitaab.ledger

import java.time.LocalDate

/** One saved state in a transaction's edit history. */
data class HistoryEntry(
    val revisionId: Long,
    val at: Long,
    val action: RevisionAction?,
    val snapshot: TxnSnapshot,
)

/** A purchase and its refunds: [spent] − [returned] = what it cost in the end. */
data class RefundSummary(
    val purchaseId: Long,
    val spent: Long,
    val returned: Long,
    val refundIds: List<Long>,
) {
    val netSpent: Long get() = spent - returned
}

/** What a reconcile found and did. [difference] = real − app; an adjustment exists when it is not zero. */
data class ReconcileResult(
    val reconciliationId: Long,
    val appBalance: Long,
    val realBalance: Long,
    val difference: Long,
    val adjustTxnId: Long?,
)

/**
 * One change applied to many transactions by [Ledger.bulkEdit]. Every field is optional; the
 * ledger checks each changed transaction with the same rules as a single edit.
 */
data class BulkChange(
    val onDate: LocalDate? = null,
    val addTagIds: Set<Long> = emptySet(),
    /** Removed from the transaction and from each of its lines. */
    val removeTagIds: Set<Long> = emptySet(),
    /** Moves lines from one bucket to another, e.g. Food to Groceries. */
    val replaceBuckets: Map<Long, Long> = emptyMap(),
    val addPersonIds: Set<Long> = emptySet(),
    val removePersonIds: Set<Long> = emptySet(),
) {
    init {
        require((addTagIds intersect removeTagIds).isEmpty()) { "A tag cannot be added and removed at once" }
        require((addPersonIds intersect removePersonIds).isEmpty()) { "A person cannot be added and removed at once" }
    }

    /** The draft after this change. Pure, so it is tested on the JVM. */
    fun applyTo(draft: TxnDraft): TxnDraft = draft.copy(
        onDate = onDate ?: draft.onDate,
        tagIds = draft.tagIds - removeTagIds + addTagIds,
        withPersonIds = draft.withPersonIds - removePersonIds + addPersonIds,
        lines = draft.lines.map { l ->
            l.copy(bucketId = replaceBuckets[l.bucketId] ?: l.bucketId, tagIds = l.tagIds - removeTagIds)
        },
    )
}

/**
 * What the add and edit sheet saves in one go ([Ledger.saveEntry]): the transaction (new when
 * [txnId] is null), the purchase it refunds (refunds only), and the receipts it should have.
 */
data class EntrySave(
    val draft: TxnDraft,
    val txnId: Long? = null,
    val refundOf: Long? = null,
    val attachmentIds: Set<Long> = emptySet(),
)

/** An opening balance to set: positive is money in the account, or a person owing you. Zero removes it. */
data class OpeningChange(val amount: Long, val onDate: LocalDate)

/**
 * An account to add ([id] null) or change, for [Ledger.saveAccount]. [opening] null leaves the
 * opening balance as it is.
 */
data class AccountSave(
    val id: Long? = null,
    val name: String,
    val type: com.hisaabkitaab.data.db.AccountType,
    val inNetWorth: Boolean = true,
    val last4: String? = null,
    val note: String? = null,
    val opening: OpeningChange? = null,
    /** Make it private (true) or not (false); null leaves it as it is. Private needs a PIN set. */
    val isPrivate: Boolean? = null,
)

/** A person to add ([id] null) or change, for [Ledger.savePerson]. */
data class PersonSave(
    val id: Long? = null,
    val name: String,
    val note: String? = null,
    val opening: OpeningChange? = null,
)
