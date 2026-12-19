package com.hisaabkitaab.entry

import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.Tag
import com.hisaabkitaab.ledger.LedgerProblem

/** A bucket as the add sheet shows it: its name, what it is, and how to draw its tile. */
data class BucketChoice(
    val id: Long,
    val kind: ChoiceKind,
    val name: String,
    val archived: Boolean = false,
    val accountType: AccountType? = null,
    val parentId: Long? = null,
    val icon: String? = null,
    val colour: String? = null,
    val sortOrder: Int = 0,
) {
    companion object {
        /** The add sheet's kind for a stored bucket, or null for bookkeeping buckets it never shows. */
        fun kindOf(kind: BucketKind, direction: CategoryDirection?): ChoiceKind? = when (kind) {
            BucketKind.ACCOUNT -> ChoiceKind.ACCOUNT
            BucketKind.PERSON -> ChoiceKind.PERSON
            BucketKind.CATEGORY -> if (direction == CategoryDirection.INCOME) ChoiceKind.INCOME else ChoiceKind.SPENDING
            BucketKind.SYSTEM -> null
        }
    }
}

/**
 * Everything the pickers can offer, read once when the sheet opens (and again after something
 * is created from a picker). Pure, so its ordering and labels are tested on the JVM.
 */
class EntryChoices(buckets: List<BucketChoice>, val tags: List<Tag>) {
    val buckets: List<BucketChoice> = buckets
    private val byId = buckets.associateBy { it.id }
    private val tagsById = tags.associateBy { it.id }

    operator fun get(id: Long): BucketChoice? = byId[id]

    fun tag(id: Long): Tag? = tagsById[id]

    fun kindOf(id: Long?): ChoiceKind? = id?.let { byId[it]?.kind }

    /**
     * The full name: a sub-category reads "Transport › Cab". A loop in the parents (which the
     * health check reports) stops the walk instead of hanging.
     */
    fun label(id: Long): String {
        val b = byId[id] ?: return "Unknown"
        val names = mutableListOf(b.name)
        val seen = mutableSetOf(id)
        var parent = b.parentId
        while (parent != null && seen.add(parent)) {
            val p = byId[parent] ?: break
            names += p.name
            parent = p.parentId
        }
        return names.asReversed().joinToString(" › ")
    }

    /**
     * What a picker offers for [kinds]: never archived buckets, in the order the kinds are given
     * (accounts before people), each kind by sort order then full name.
     */
    fun pickable(kinds: Set<ChoiceKind>): List<BucketChoice> =
        ChoiceKind.entries.filter { it in kinds }.flatMap { k ->
            buckets.filter { it.kind == k && !it.archived }
                .sortedWith(compareBy<BucketChoice> { it.sortOrder }.thenBy { label(it.id).lowercase() })
        }

    /** Tags that can still be added (not archived), by name. */
    fun pickableTags(): List<Tag> = tags.filter { it.archivedAt == null }.sortedBy { it.name.lowercase() }

    /** People who can be added as "with". */
    fun people(): List<BucketChoice> = pickable(setOf(ChoiceKind.PERSON))

    /** An existing bucket of one of [kinds] with this exact name (letter case ignored). */
    fun findByName(name: String, kinds: Set<ChoiceKind>): BucketChoice? =
        buckets.firstOrNull { it.kind in kinds && !it.archived && it.name.equals(name.trim(), ignoreCase = true) }

    companion object {
        val EMPTY = EntryChoices(emptyList(), emptyList())
    }
}

/**
 * The ledger's refusals in words a person can act on, naming buckets instead of ids. Problems the
 * sheet already prevents (unbalanced lines, unknown ids) fall back to the ledger's own wording.
 */
object EntryMessages {
    fun friendly(problem: LedgerProblem, choices: EntryChoices): String = when (problem) {
        is LedgerProblem.ArchivedBucket -> "${choices.label(problem.bucketId)} is archived. Pick another, or bring it back first"
        is LedgerProblem.ArchivedTag -> "The tag ${choices.tag(problem.tagId)?.name ?: ""} is archived".replace("  ", " ")
        is LedgerProblem.KindMismatch -> kindMessage(problem)
        is LedgerProblem.RefundTooLarge ->
            "That gives back more for ${choices.label(problem.categoryId)} than the purchase spent there"
        is LedgerProblem.RefundCategoryNotOnPurchase ->
            "${choices.label(problem.categoryId)} is not part of that purchase. Pick one of its categories"
        is LedgerProblem.TxnInBin -> "This transaction is in the bin. Restore it to edit it"
        is LedgerProblem.TxnNotFound -> "This transaction no longer exists"
        is LedgerProblem.ForTxn -> friendly(problem.problem, choices)
        else -> problem.message
    }

    private fun kindMessage(p: LedgerProblem.KindMismatch): String = when {
        "needs a spending category" in p.reason -> "Choose a spending category"
        "must add up to more than zero" in p.reason -> "The categories must add up to more than zero"
        "needs the person" in p.reason -> "Paying back needs a person on one side"
        "needs at least one account" in p.reason -> "A transfer needs one of your accounts on a side"
        else -> p.message
    }
}
