package com.hisaabkitaab.ledger

import com.hisaabkitaab.data.db.BucketFacts
import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.SystemRole
import com.hisaabkitaab.data.db.Tag
import com.hisaabkitaab.data.db.TxnKind

/** Why the ledger refused a write. Each problem says plainly what is wrong. */
sealed interface LedgerProblem {
    val message: String

    data object TooFewLines : LedgerProblem {
        override val message = "A transaction needs at least two lines"
    }

    data class ZeroLine(val index: Int) : LedgerProblem {
        override val message get() = "Line ${index + 1} has a zero amount"
    }

    data class Unbalanced(val total: Long) : LedgerProblem {
        override val message get() = "Lines add up to $total paise instead of zero"
    }

    data object AmountTooLarge : LedgerProblem {
        override val message = "The amounts are too large to add up"
    }

    data class UnknownBucket(val bucketId: Long) : LedgerProblem {
        override val message get() = "Bucket $bucketId does not exist"
    }

    data class ArchivedBucket(val bucketId: Long) : LedgerProblem {
        override val message get() = "Bucket $bucketId is archived"
    }

    data class UnknownTag(val tagId: Long) : LedgerProblem {
        override val message get() = "Tag $tagId does not exist"
    }

    data class ArchivedTag(val tagId: Long) : LedgerProblem {
        override val message get() = "Tag $tagId is archived"
    }

    data class NotAPerson(val bucketId: Long) : LedgerProblem {
        override val message get() = "Bucket $bucketId is not a person"
    }

    data class LineNotInTxn(val lineId: Long) : LedgerProblem {
        override val message get() = "Line $lineId does not belong to this transaction"
    }

    data class DuplicateLineId(val lineId: Long) : LedgerProblem {
        override val message get() = "Line $lineId appears twice"
    }

    data class TxnNotFound(val txnId: Long) : LedgerProblem {
        override val message get() = "Transaction $txnId does not exist"
    }

    data class TxnInBin(val txnId: Long) : LedgerProblem {
        override val message get() = "Transaction $txnId is in the bin; restore it before editing"
    }

    data class Invalid(val reason: String) : LedgerProblem {
        override val message get() = reason
    }

    data class KindMismatch(val kind: TxnKind, val reason: String) : LedgerProblem {
        override val message get() = "Not a valid ${kind.code}: $reason"
    }

    // --- Added in thread 2 (money operations) ---------------------------------------------

    data class TxnNotInBin(val txnId: Long) : LedgerProblem {
        override val message get() = "Transaction $txnId is not in the bin"
    }

    data class NothingToUndo(val txnId: Long) : LedgerProblem {
        override val message get() = "Transaction $txnId has nothing left to undo"
    }

    data class ChangedSince(val txnId: Long) : LedgerProblem {
        override val message get() =
            "Transaction $txnId was changed by something else (a merge or split) since its last edit, so that edit cannot be undone"
    }

    data class RefundTooLarge(val purchaseId: Long, val categoryId: Long, val overBy: Long) : LedgerProblem {
        override val message get() =
            "Refunds of transaction $purchaseId return $overBy paise more to category $categoryId than was spent there"
    }

    data class RefundCategoryNotOnPurchase(val purchaseId: Long, val categoryId: Long) : LedgerProblem {
        override val message get() = "Category $categoryId is not part of purchase $purchaseId, so it cannot be refunded"
    }

    /** A problem with one transaction of a bulk change. */
    data class ForTxn(val txnId: Long, val problem: LedgerProblem) : LedgerProblem {
        override val message get() = "Transaction $txnId: ${problem.message}"
    }
}

class LedgerException(val problems: List<LedgerProblem>) :
    IllegalArgumentException(problems.joinToString("; ") { it.message })

/**
 * Everything the rules need to know about the database, gathered before checking a draft.
 *
 * @param buckets facts for every bucket the draft mentions (missing = does not exist).
 * @param tags every tag the draft mentions (missing = does not exist).
 * @param keptBucketIds buckets already on the transaction being edited; these may be archived.
 * @param keptTagIds tags already on the transaction being edited; these may be archived.
 * @param existingLineIds line ids of the transaction being edited (empty for a new one).
 */
data class RuleContext(
    val buckets: Map<Long, BucketFacts>,
    val tags: Map<Long, Tag>,
    val keptBucketIds: Set<Long> = emptySet(),
    val keptTagIds: Set<Long> = emptySet(),
    val existingLineIds: Set<Long> = emptySet(),
)

/**
 * The ledger's rules, as plain functions with no database, so they are tested fast on the JVM.
 * [com.hisaabkitaab.ledger.Ledger] gathers a [RuleContext] and refuses any draft that breaks one.
 */
object LedgerRules {

    fun check(draft: TxnDraft, ctx: RuleContext): List<LedgerProblem> = buildList {
        addAll(lineProblems(draft))
        addAll(referenceProblems(draft, ctx))
        // Kind rules only make sense once every bucket is known.
        if (none { it is LedgerProblem.UnknownBucket }) addAll(kindProblems(draft, ctx.buckets))
    }

    private fun lineProblems(draft: TxnDraft): List<LedgerProblem> = buildList {
        if (draft.lines.size < 2) add(LedgerProblem.TooFewLines)
        draft.lines.forEachIndexed { i, line -> if (line.amount == 0L) add(LedgerProblem.ZeroLine(i)) }
        try {
            val total = draft.lines.fold(0L) { acc, l -> Math.addExact(acc, l.amount) }
            if (total != 0L) add(LedgerProblem.Unbalanced(total))
        } catch (_: ArithmeticException) {
            add(LedgerProblem.AmountTooLarge)
        }
        val seen = mutableSetOf<Long>()
        draft.lines.mapNotNull { it.id }.forEach { id ->
            if (!seen.add(id)) add(LedgerProblem.DuplicateLineId(id))
        }
    }

    private fun referenceProblems(draft: TxnDraft, ctx: RuleContext): List<LedgerProblem> =
        buildList {
            for (bucketId in draft.lines.map { it.bucketId }.distinct()) {
                val facts = ctx.buckets[bucketId]
                when {
                    facts == null -> add(LedgerProblem.UnknownBucket(bucketId))
                    facts.archivedAt != null && bucketId !in ctx.keptBucketIds ->
                        add(LedgerProblem.ArchivedBucket(bucketId))
                }
            }
            for (personId in draft.withPersonIds) {
                val facts = ctx.buckets[personId]
                when {
                    facts == null -> add(LedgerProblem.UnknownBucket(personId))
                    facts.kind != BucketKind.PERSON -> add(LedgerProblem.NotAPerson(personId))
                    facts.archivedAt != null && personId !in ctx.keptBucketIds ->
                        add(LedgerProblem.ArchivedBucket(personId))
                }
            }
            val tagIds = draft.tagIds + draft.lines.flatMap { it.tagIds }
            for (tagId in tagIds) {
                val tag = ctx.tags[tagId]
                when {
                    tag == null -> add(LedgerProblem.UnknownTag(tagId))
                    tag.archivedAt != null && tagId !in ctx.keptTagIds ->
                        add(LedgerProblem.ArchivedTag(tagId))
                }
            }
            for (lineId in draft.lines.mapNotNull { it.id }.distinct()) {
                if (lineId !in ctx.existingLineIds) add(LedgerProblem.LineNotInTxn(lineId))
            }
        }

    /** Checks that what the user meant (the kind) fits where the money went (the lines). */
    fun kindProblems(draft: TxnDraft, buckets: Map<Long, BucketFacts>): List<LedgerProblem> {
        val kind = draft.kind
        val lines = draft.lines.map { it to buckets.getValue(it.bucketId) }
        fun ofKind(k: BucketKind) = lines.filter { it.second.kind == k }
        fun categories(d: CategoryDirection) = ofKind(BucketKind.CATEGORY).filter { it.second.direction == d }
        fun total(ls: List<Pair<LineDraft, BucketFacts>>) = ls.sumOf { it.first.amount }

        val accounts = ofKind(BucketKind.ACCOUNT)
        val people = ofKind(BucketKind.PERSON)
        val systems = ofKind(BucketKind.SYSTEM)
        val spending = categories(CategoryDirection.SPENDING)
        val income = categories(CategoryDirection.INCOME)

        val reasons = buildList {
            fun noSystem() {
                if (systems.isNotEmpty()) add("bookkeeping buckets cannot be used here")
            }
            when (kind) {
                TxnKind.SPEND -> {
                    noSystem()
                    if (income.isNotEmpty()) add("it uses an income category")
                    if (spending.isEmpty()) add("it needs a spending category")
                    else if (total(spending) <= 0) add("its spending categories must add up to more than zero")
                }
                TxnKind.REFUND -> {
                    noSystem()
                    if (income.isNotEmpty()) add("it uses an income category")
                    if (spending.isEmpty()) add("it needs the spending category being refunded")
                    else if (total(spending) >= 0) add("its spending categories must add up to less than zero")
                }
                TxnKind.INCOME -> {
                    noSystem()
                    if (spending.isNotEmpty()) add("it uses a spending category")
                    if (income.isEmpty()) add("it needs an income category")
                    else if (total(income) >= 0) add("its income categories must add up to less than zero")
                }
                TxnKind.TRANSFER -> {
                    noSystem()
                    if (spending.isNotEmpty() || income.isNotEmpty()) add("a transfer has no categories")
                    if (accounts.isEmpty()) add("it needs at least one account")
                }
                TxnKind.REPAYMENT -> {
                    noSystem()
                    if (spending.isNotEmpty() || income.isNotEmpty()) add("a repayment has no categories")
                    if (people.isEmpty()) add("it needs the person who is paying or being paid")
                }
                TxnKind.OPENING -> exactPair(
                    lines, SystemRole.OPENING, setOf(BucketKind.ACCOUNT, BucketKind.PERSON),
                    "an account or person",
                )
                TxnKind.ADJUSTMENT -> exactPair(
                    lines, SystemRole.ADJUSTMENT, setOf(BucketKind.ACCOUNT), "an account",
                )
            }
        }
        return reasons.map { LedgerProblem.KindMismatch(kind, it) }
    }

    /** Opening and adjustment: exactly one real bucket against exactly one bookkeeping bucket. */
    private fun MutableList<String>.exactPair(
        lines: List<Pair<LineDraft, BucketFacts>>,
        role: SystemRole,
        allowed: Set<BucketKind>,
        allowedName: String,
    ) {
        val system = lines.filter { it.second.kind == BucketKind.SYSTEM }
        val other = lines.filter { it.second.kind != BucketKind.SYSTEM }
        if (lines.size != 2 || system.size != 1 || other.size != 1) {
            add("it needs exactly one line for $allowedName and one for ${role.defaultName}")
            return
        }
        if (system.single().second.systemRole != role) add("its bookkeeping line must be ${role.defaultName}")
        if (other.single().second.kind !in allowed) add("its other line must be $allowedName")
    }
}
