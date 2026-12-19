package com.hisaabkitaab.manage

import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.Reconciliation
import com.hisaabkitaab.data.db.Tag
import com.hisaabkitaab.entry.BucketChoice
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.ledger.RunningBalance
import com.hisaabkitaab.txns.TxnListItem
import java.time.LocalDate

/*
 * What the Accounts, Categories and tags, and People screens show, as plain values. Pure, so
 * the grouping, ordering and wording rules are tested on the JVM.
 */

// --- Accounts -------------------------------------------------------------------------------

/** How each account type is named and drawn. The order is the order the Accounts screen groups them in. */
enum class AccountKind(val type: AccountType, val label: String, val plural: String, val icon: String) {
    BANK(AccountType.BANK, "Bank", "Bank accounts", "bank"),
    CASH(AccountType.CASH, "Cash", "Cash", "cash"),
    WALLET(AccountType.WALLET, "Wallet", "Wallets", "wallet"),
    CARD(AccountType.CARD, "Card", "Cards", "card"),
    LOAN(AccountType.LOAN, "Loan", "Loans", "bills"),
    DEPOSIT(AccountType.DEPOSIT, "Deposit", "Deposits", "bank"),
    INVESTMENT(AccountType.INVESTMENT, "Investment", "Investments", "salary"),
    ;

    /** Cards and loans usually hold what you owe, so their opening balance starts as owed. */
    val usuallyOwed: Boolean get() = type == AccountType.CARD || type == AccountType.LOAN

    /** Bank accounts and cards have a number worth noting the last four digits of. */
    val hasLast4: Boolean get() = type == AccountType.BANK || type == AccountType.CARD

    companion object {
        fun of(type: AccountType): AccountKind = entries.first { it.type == type }
    }
}

data class AccountItem(
    val id: Long,
    val name: String,
    val type: AccountType,
    val inNetWorth: Boolean = true,
    val last4: String? = null,
    val note: String? = null,
    val archived: Boolean = false,
    /** Money in the account; below zero when you owe it (a card, a loan). */
    val balance: Long = 0,
    val txnCount: Int = 0,
    val sortOrder: Int = 0,
    val createdAt: Long = 0,
    /** Shown only while private accounts are shown (decision 0012). */
    val isPrivate: Boolean = false,
) {
    val kind: AccountKind get() = AccountKind.of(type)

    /** "Card · ••4242", or just the type; "private" when it is. */
    val subtitle: String
        get() = listOfNotNull(
            kind.label,
            last4?.let { "••$it" },
            if (isPrivate) "private" else null,
            if (!inNetWorth) "not in net worth" else null,
        ).joinToString(" · ")
}

/** One group on the Accounts screen: all accounts of one type, and what they add up to. */
data class AccountGroup(val kind: AccountKind, val items: List<AccountItem>) {
    val total: Long get() = items.sumOf { it.balance }
}

/** The Accounts screen: open accounts by type, the net worth, and archived ones apart. */
data class AccountsOverview(
    val groups: List<AccountGroup>,
    val archived: List<AccountItem>,
) {
    /** What everything counted in net worth adds up to: money held, less what is owed on cards and loans. */
    val netWorth: Long get() = groups.flatMap { it.items }.filter { it.inNetWorth }.sumOf { it.balance }
    val isEmpty: Boolean get() = groups.isEmpty() && archived.isEmpty()

    companion object {
        fun of(items: List<AccountItem>): AccountsOverview {
            val order = compareBy<AccountItem> { it.sortOrder }.thenBy { it.name.lowercase() }.thenBy { it.id }
            val open = items.filter { !it.archived }
            val groups = AccountKind.entries.mapNotNull { k ->
                open.filter { it.type == k.type }.sortedWith(order).takeIf { it.isNotEmpty() }?.let { AccountGroup(k, it) }
            }
            return AccountsOverview(groups, items.filter { it.archived }.sortedWith(order))
        }
    }
}

/** An opening balance as stored: its day, and its amount (positive: money in, or they owe you). */
data class OpeningInfo(val amount: Long, val onDate: LocalDate)

/** One row of an account's or person's history: the transaction, what it did here, and the balance after it. */
data class HistoryRow(val item: TxnListItem, val change: Long, val balanceAfter: Long)

/** The history newest first, at most [limit] rows, from a running balance and the rows to draw. Pure. */
fun historyOf(running: RunningBalance, rows: Map<Long, TxnListItem>, limit: Int): Pair<List<HistoryRow>, Boolean> {
    val newestFirst = running.rows.asReversed()
    val shown = newestFirst.asSequence().mapNotNull { r ->
        rows[r.movement.txnId]?.let { HistoryRow(it, r.movement.amount, r.balance) }
    }.take(limit).toList()
    return shown to (newestFirst.size > limit)
}

/** Everything the account screen shows. */
data class AccountPage(
    val item: AccountItem,
    val opening: OpeningInfo?,
    val history: List<HistoryRow>,
    val hasMore: Boolean,
    val lastCheck: Reconciliation?,
    /** Nothing has ever used it, so it can be deleted rather than archived. */
    val canDelete: Boolean,
)

// --- People ---------------------------------------------------------------------------------

/** Where things stand with someone. */
enum class Standing { OWES_YOU, YOU_OWE, SETTLED }

fun standingOf(balance: Long): Standing = when {
    balance > 0 -> Standing.OWES_YOU
    balance < 0 -> Standing.YOU_OWE
    else -> Standing.SETTLED
}

data class PersonItem(
    val id: Long,
    val name: String,
    val note: String? = null,
    val archived: Boolean = false,
    /** Positive: they owe you. Negative: you owe them. */
    val balance: Long = 0,
    /** Live transactions with money between you, or marked "with" them. */
    val txnCount: Int = 0,
    val sortOrder: Int = 0,
) {
    val standing: Standing get() = standingOf(balance)

    /** "Kaushik owes you", "You owe Kaushik", or "All settled with Kaushik". */
    val headline: String
        get() = when (standing) {
            Standing.OWES_YOU -> "$name owes you"
            Standing.YOU_OWE -> "You owe $name"
            Standing.SETTLED -> "All settled with $name"
        }

    /** The second line of a row in the People list. */
    val rowLine: String
        get() = when (standing) {
            Standing.OWES_YOU -> "Owes you"
            Standing.YOU_OWE -> "You owe"
            Standing.SETTLED -> if (txnCount == 0) "Nothing yet" else "Settled"
        }
}

/** The People tab: open people (those with something owed first), archived apart, and the totals each way. */
data class PeopleOverview(val people: List<PersonItem>, val archived: List<PersonItem>) {
    val owedToYou: Long get() = people.filter { it.balance > 0 }.sumOf { it.balance }
    val youOwe: Long get() = -people.filter { it.balance < 0 }.sumOf { it.balance }
    val isEmpty: Boolean get() = people.isEmpty() && archived.isEmpty()

    companion object {
        fun of(items: List<PersonItem>): PeopleOverview {
            val byName = compareBy<PersonItem> { it.sortOrder }.thenBy { it.name.lowercase() }.thenBy { it.id }
            val open = items.filter { !it.archived }
            // Unsettled first, so what is still open is on top; then everyone else by name.
            val sorted = open.filter { it.balance != 0L }.sortedWith(byName) + open.filter { it.balance == 0L }.sortedWith(byName)
            return PeopleOverview(sorted, items.filter { it.archived }.sortedWith(byName))
        }
    }
}

data class PersonPage(
    val item: PersonItem,
    val opening: OpeningInfo?,
    val history: List<HistoryRow>,
    val hasMore: Boolean,
    val canDelete: Boolean,
)

// --- Categories and tags --------------------------------------------------------------------

/** One category in the indented list: its depth (0 for top level) and what it holds. */
data class CategoryNode(
    val choice: BucketChoice,
    val depth: Int,
    val children: Int,
    /** This month, with everything under it. Spending is positive; income too (shown as received). */
    val monthTotal: Long,
)

object CategoryTree {
    /**
     * The categories of one [direction] as an indented list: each parent followed by its
     * children, each level by sort order then name. Archived ones are left out unless
     * [archived] is true, in which case only archived ones are listed, flat. A loop in the
     * parents (which the health check reports) cannot hang it: anything not reached from the
     * top is listed at the top level.
     */
    fun flatten(
        all: List<BucketChoice>,
        direction: CategoryDirection,
        monthTotals: Map<Long, Long> = emptyMap(),
        archived: Boolean = false,
    ): List<CategoryNode> {
        val kind = if (direction == CategoryDirection.INCOME) ChoiceKind.INCOME else ChoiceKind.SPENDING
        val order = compareBy<BucketChoice> { it.sortOrder }.thenBy { it.name.lowercase() }.thenBy { it.id }
        val mine = all.filter { it.kind == kind && it.archived == archived }
        val sign = if (direction == CategoryDirection.INCOME) -1 else 1
        fun total(id: Long) = (monthTotals[id] ?: 0L) * sign
        if (archived) return mine.sortedWith(order).map { CategoryNode(it, 0, 0, total(it.id)) }
        val ids = mine.map { it.id }.toSet()
        val children = mine.filter { it.parentId != null && it.parentId in ids }.groupBy { it.parentId!! }
        val out = mutableListOf<CategoryNode>()
        val seen = mutableSetOf<Long>()
        fun walk(c: BucketChoice, depth: Int) {
            if (!seen.add(c.id)) return
            val kids = children[c.id].orEmpty().sortedWith(order)
            out += CategoryNode(c, depth, kids.size, total(c.id))
            kids.forEach { walk(it, depth + 1) }
        }
        mine.filter { it.parentId == null || it.parentId !in ids }.sortedWith(order).forEach { walk(it, 0) }
        mine.filter { it.id !in seen }.sortedWith(order).forEach { walk(it, 0) }
        return out
    }

    /** [id] and everything under it. */
    fun subtree(all: List<BucketChoice>, id: Long): Set<Long> {
        val children = all.groupBy { it.parentId }
        val out = mutableSetOf(id)
        val queue = ArrayDeque(listOf(id))
        while (queue.isNotEmpty()) children[queue.removeFirst()].orEmpty().forEach { if (out.add(it.id)) queue += it.id }
        return out
    }

    /** Where a category may move: open categories of its direction, never itself or anything under it. */
    fun moveTargets(all: List<BucketChoice>, id: Long): List<BucketChoice> {
        val me = all.firstOrNull { it.id == id } ?: return emptyList()
        val blocked = subtree(all, id)
        return all.filter { it.kind == me.kind && !it.archived && it.id !in blocked }
    }

    /** What a category may merge into: the same, but its own parent is allowed (merging a sub-category up). */
    fun mergeTargets(all: List<BucketChoice>, id: Long): List<BucketChoice> = moveTargets(all, id)
}

data class TagItem(val tag: Tag, val txnCount: Int) {
    val archived: Boolean get() = tag.archivedAt != null
}

/** Both category lists and the tags, for the Categories and tags screen. */
data class CategoriesOverview(
    val spending: List<CategoryNode>,
    val income: List<CategoryNode>,
    val archived: List<CategoryNode>,
    val tags: List<TagItem>,
    val archivedTags: List<TagItem>,
)

data class CategoryPage(
    val choice: BucketChoice,
    val direction: CategoryDirection,
    /** "Transport › Cab". */
    val label: String,
    val parent: BucketChoice?,
    val children: List<BucketChoice>,
    val monthTotal: Long,
    val txnCount: Int,
    val canDelete: Boolean,
)

data class TagPage(val item: TagItem, val canDelete: Boolean)

/** A line (or transaction) that can be chosen to move to another category (or tag). */
data class PickRow(val id: Long, val item: TxnListItem, val amount: Long)

// --- Icons and colours ----------------------------------------------------------------------

/** The icon keys offered for a category, one per picture (the stored keys "home" and "bag" are kept readable but not offered twice). */
val CATEGORY_ICON_KEYS = listOf(
    "food", "groceries", "household", "clothes", "shopping", "travel", "transport", "fuel", "bills", "health",
    "hobby", "entertainment", "education", "gift", "salary", "phone", "card", "bank", "cash", "wallet", "person", "tag",
)
