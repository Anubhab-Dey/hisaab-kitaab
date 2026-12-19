package com.hisaabkitaab.home

import com.hisaabkitaab.data.db.Coded
import com.hisaabkitaab.data.db.HomeCard
import com.hisaabkitaab.data.db.codeOf
import com.hisaabkitaab.entry.BucketChoice
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.manage.AccountItem
import com.hisaabkitaab.manage.AccountsOverview
import com.hisaabkitaab.manage.PeopleOverview
import com.hisaabkitaab.manage.PersonItem
import com.hisaabkitaab.money.Period

/*
 * What Home shows, as plain values. Pure, so the layout rules and the month's sums are tested
 * on the JVM.
 */

// --- Layout ---------------------------------------------------------------------------------

/**
 * The cards Home can show in phase 1. Stored in `home_card.kind` by [code]: fixed words, so
 * renaming code never changes what a stored row means. Phase 3 adds fixed costs, the mini
 * calendar and goals as new codes.
 */
enum class HomeCardKind(override val code: String, val title: String, val subtitle: String) : Coded {
    THIS_MONTH("this_month", "This month", "Spent, came in, categories"),
    ACCOUNTS("accounts", "Accounts", "Balances"),
    PEOPLE("people", "Between you and others", "Who owes whom"),
}

/** One stored card: its kind word, whether it shows, and its settings (none in phase 1). */
data class HomeSlot(val code: String, val enabled: Boolean = true, val config: String? = null) {
    val kind: HomeCardKind? get() = codeOf<HomeCardKind>(code)
}

/**
 * Which cards Home shows, in what order. Kept in the `home_card` table, so a backup brings it
 * back.
 *
 * Rows this version does not know (a later phase's cards) are kept where they are and written
 * back unchanged, so changing the layout never loses them. A known card with no row is added at
 * the end, switched on, so a card a new version adds appears without the user doing anything.
 */
data class HomeLayout(val slots: List<HomeSlot>) {

    /** The cards this version knows, in order, with whether each is on. */
    val cards: List<Pair<HomeCardKind, Boolean>>
        get() = slots.mapNotNull { s -> s.kind?.let { it to s.enabled } }

    /** The cards Home draws, in order. */
    val shown: List<HomeCardKind> get() = cards.filter { it.second }.map { it.first }

    fun isShown(kind: HomeCardKind): Boolean = kind in shown

    fun setShown(kind: HomeCardKind, on: Boolean): HomeLayout =
        copy(slots = slots.map { if (it.kind == kind) it.copy(enabled = on) else it })

    /** Whether [kind] can move [by] places (-1 up, +1 down) among the known cards. */
    fun canMove(kind: HomeCardKind, by: Int): Boolean {
        val order = cards.map { it.first }
        val at = order.indexOf(kind)
        return at >= 0 && (at + by) in order.indices
    }

    /**
     * Moves [kind] one place up (-1) or down (+1) among the known cards, swapping it with its
     * neighbour. Unknown rows keep their slots. Anything else returns the layout unchanged.
     */
    fun move(kind: HomeCardKind, by: Int): HomeLayout {
        if (by != -1 && by != 1 || !canMove(kind, by)) return this
        val known = slots.indices.filter { slots[it].kind != null }
        val at = known.first { slots[it].kind == kind }
        val pos = known.indexOf(at)
        val other = known[pos + by]
        val out = slots.toMutableList()
        out[at] = slots[other]
        out[other] = slots[at]
        return copy(slots = out)
    }

    /** The rows to store: positions 0, 1, 2... in this order. */
    fun toRows(): List<HomeCard> = slots.mapIndexed { i, s ->
        HomeCard(position = i, kind = s.code, enabled = s.enabled, config = s.config)
    }

    companion object {
        /** A new user's Home: every phase 1 card, in the mockup's order. */
        val DEFAULT = HomeLayout(HomeCardKind.entries.map { HomeSlot(it.code) })

        /**
         * The layout from stored rows: by position (then id), the first row of each kind word
         * kept, then any known card without a row added at the end, switched on.
         */
        fun fromRows(rows: List<HomeCard>): HomeLayout {
            val seen = mutableSetOf<String>()
            val stored = rows.sortedWith(compareBy({ it.position }, { it.id }))
                .filter { seen.add(it.kind) }
                .map { HomeSlot(it.kind, it.enabled, it.config) }
            val missing = HomeCardKind.entries.filter { it.code !in seen }.map { HomeSlot(it.code) }
            return HomeLayout(stored + missing)
        }
    }
}

// --- This month -----------------------------------------------------------------------------

/** One band of the month's category ribbon. [id] is null for "Other". */
data class RibbonPart(
    val id: Long?,
    val name: String,
    val amount: Long,
    val icon: String? = null,
    val colour: String? = null,
) {
    val isOther: Boolean get() = id == null
}

/**
 * The month so far: what was spent (spending categories net of refunds, so a friend's share is
 * not counted), what came in (income categories), and the top spending categories for the
 * ribbon. Private accounts are left out, as everywhere until the app is unlocked.
 */
data class MonthSummary(
    val period: Period,
    val spent: Long,
    val cameIn: Long,
    val parts: List<RibbonPart>,
) {
    val isEmpty: Boolean get() = spent == 0L && cameIn == 0L

    /** What the ribbon's bands add up to (only categories with spending above zero). */
    val ribbonTotal: Long get() = parts.sumOf { it.amount }

    companion object {
        /** Bands named on the ribbon before the rest joins "Other". */
        const val NAMED_PARTS = 4

        /**
         * @param totals each category's own net total for [period], as
         *   [com.hisaabkitaab.ledger.LedgerQueries.categoryTotals] gives it without roll-up:
         *   spending positive, income negative.
         * @param categories every category, archived ones too (their money still counts).
         */
        fun of(period: Period, totals: Map<Long, Long>, categories: List<BucketChoice>, named: Int = NAMED_PARTS): MonthSummary {
            val byId = categories.associateBy { it.id }
            var spent = 0L
            var cameIn = 0L
            // Each top-level spending category with everything under it.
            val byTop = mutableMapOf<Long, Long>()
            for ((id, total) in totals) {
                val c = byId[id] ?: continue
                when (c.kind) {
                    ChoiceKind.SPENDING -> {
                        spent = Math.addExact(spent, total)
                        val top = topOf(id, byId)
                        byTop[top] = Math.addExact(byTop[top] ?: 0L, total)
                    }
                    ChoiceKind.INCOME -> cameIn = Math.subtractExact(cameIn, total)
                    else -> Unit
                }
            }
            val positive = byTop.filter { it.value > 0 }.entries
                .sortedWith(compareByDescending<Map.Entry<Long, Long>> { it.value }.thenBy { byId[it.key]?.name?.lowercase() })
            val parts = positive.take(named).map { (id, amount) ->
                val c = byId.getValue(id)
                RibbonPart(id, c.name, amount, c.icon, c.colour)
            }
            val rest = positive.drop(named).sumOf { it.value }
            return MonthSummary(period, spent, cameIn, if (rest > 0) parts + RibbonPart(null, "Other", rest) else parts)
        }

        /** The top-level category above [id]; a loop in the parents stops at the last one seen. */
        private fun topOf(id: Long, byId: Map<Long, BucketChoice>): Long {
            var at = id
            val seen = mutableSetOf(id)
            while (true) {
                val parent = byId[at]?.parentId ?: return at
                if (!seen.add(parent) || byId[parent] == null) return at
                at = parent
            }
        }
    }
}

// --- Home ------------------------------------------------------------------------------------

/** Everything Home draws. */
data class HomeOverview(
    val layout: HomeLayout,
    val month: MonthSummary,
    val accounts: AccountsOverview,
    val people: PeopleOverview,
) {
    /** Open accounts, in the Accounts screen's order (by type, then the user's order). */
    val accountList: List<AccountItem> get() = accounts.groups.flatMap { it.items }

    /** People with something still open between you, most owed first either way. */
    val openPeople: List<PersonItem>
        get() = people.people.filter { it.balance != 0L }
            .sortedWith(compareByDescending<PersonItem> { kotlin.math.abs(it.balance) }.thenBy { it.name.lowercase() })

    /** Nothing at all yet: no transaction this month, no account, no person. */
    val isBrandNew: Boolean get() = month.isEmpty && accounts.isEmpty && people.isEmpty

    companion object {
        /** Most people shown on Home; the rest are one tap away on the People tab. */
        const val PEOPLE_ON_HOME = 5
    }
}
