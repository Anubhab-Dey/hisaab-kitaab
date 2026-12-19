package com.hisaabkitaab.entry

import com.hisaabkitaab.data.Money
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.TxnDraft
import com.hisaabkitaab.money.Calculator
import java.time.LocalDate
import java.time.LocalTime

/** The three choices at the top of the add sheet. Refund and paying back are options inside them. */
enum class EntryMode { SPENT, RECEIVED, TRANSFER }

/** Money leaves the [FROM] buckets (negative lines) and goes into the [TO] buckets (positive lines). */
enum class Side { FROM, TO }

/** What a bucket is, as far as the add sheet cares. */
enum class ChoiceKind { ACCOUNT, PERSON, SPENDING, INCOME }

/**
 * One line of the form on one side. A blank [amountText] means "a share of what is left": the
 * blank parts of a side share the rest of the total equally, so one blank part takes the rest
 * and clearing every amount splits equally. [lineId] is the line this part edits, if any.
 */
data class Part(
    val bucketId: Long? = null,
    val amountText: String = "",
    val note: String? = null,
    val tagIds: Set<Long> = emptySet(),
    val lineId: Long? = null,
)

/** Something that stops the form from becoming a transaction. Screens word it with [message]. */
sealed interface FormProblem {
    /** [money] writes an amount in the user's number style. */
    fun message(mode: EntryMode, refund: Boolean, money: (Long) -> String): String

    data object NoAmount : FormProblem {
        override fun message(mode: EntryMode, refund: Boolean, money: (Long) -> String) = "Enter an amount"
    }

    data class MissingBucket(val side: Side) : FormProblem {
        override fun message(mode: EntryMode, refund: Boolean, money: (Long) -> String) = when (mode) {
            EntryMode.SPENT -> if (side == Side.FROM) "Choose what you paid with" else "Choose a category"
            EntryMode.RECEIVED -> when {
                side == Side.TO -> "Choose where the money went"
                refund -> "Choose the category being refunded"
                else -> "Choose an income category"
            }
            EntryMode.TRANSFER -> if (side == Side.FROM) "Choose where the money came from" else "Choose where the money went"
        }
    }

    data class BadPartAmount(val side: Side, val index: Int) : FormProblem {
        override fun message(mode: EntryMode, refund: Boolean, money: (Long) -> String) =
            "One of the split amounts is not a number above zero"
    }

    /** The typed parts of a side add up to less than the total, and no part is left blank to take the rest. */
    data class Short(val side: Side, val by: Long) : FormProblem {
        override fun message(mode: EntryMode, refund: Boolean, money: (Long) -> String) =
            "${money(by)} of the amount is not placed yet"
    }

    /** The typed parts of a side add up to more than the total. */
    data class Over(val side: Side, val by: Long) : FormProblem {
        override fun message(mode: EntryMode, refund: Boolean, money: (Long) -> String) =
            "The split adds up to ${money(by)} more than the amount"
    }

    /** Blank parts are left with nothing (or less than a paisa each) to share. */
    data class NothingLeft(val side: Side) : FormProblem {
        override fun message(mode: EntryMode, refund: Boolean, money: (Long) -> String) =
            "The typed amounts use up the whole amount, so a part without an amount gets nothing. Remove it or lower the others"
    }

    data object SameOnBothSides : FormProblem {
        override fun message(mode: EntryMode, refund: Boolean, money: (Long) -> String) =
            if (mode == EntryMode.TRANSFER) "From and To are the same" else "The same thing is on both sides"
    }
}

/** The form as a transaction, or why it cannot be one yet. */
sealed interface DraftResult {
    data class Ready(val draft: TxnDraft) : DraftResult
    data class NotReady(val problems: List<FormProblem>) : DraftResult
}

/** How one side's total is shared between its parts. */
sealed interface SideAmounts {
    data class Shared(val amounts: List<Long>) : SideAmounts
    data class Problem(val problem: FormProblem) : SideAmounts
}

/**
 * Everything the add and edit sheet holds, as plain values. Pure: no database, no Android, so
 * every rule here is tested on the JVM. [toDraft] turns it into what the ledger saves; [fromDraft]
 * turns a saved transaction (or a template or a copy) back into a form.
 *
 * The total is typed once ([amountText], calculator text). Each side lists where the money came
 * from and where it went; with one part per side the sheet shows two plain pickers, and the
 * split editor shows the parts when there are more.
 */
data class EntryForm(
    val mode: EntryMode = EntryMode.SPENT,
    val date: LocalDate,
    val amountText: String = "",
    val from: List<Part> = listOf(Part()),
    val to: List<Part> = listOf(Part()),
    val atTime: LocalTime? = null,
    val title: String = "",
    val note: String = "",
    val tagIds: Set<Long> = emptySet(),
    val withPersonIds: Set<Long> = emptySet(),
    /** Received only: money coming back for a purchase, so it reduces spending. */
    val refund: Boolean = false,
    /** Refund only: the purchase it belongs to. */
    val refundOf: Long? = null,
    /** Transfer only, with a person on a side: someone paying back (repayment) rather than lending. */
    val payBack: Boolean = false,
    val attachmentIds: List<Long> = emptyList(),
    /** The transaction being edited, or null for a new one. */
    val txnId: Long? = null,
) {
    val kind: TxnKind
        get() = when (mode) {
            EntryMode.SPENT -> TxnKind.SPEND
            EntryMode.RECEIVED -> if (refund) TxnKind.REFUND else TxnKind.INCOME
            EntryMode.TRANSFER -> if (payBack) TxnKind.REPAYMENT else TxnKind.TRANSFER
        }

    /** The side that holds accounts (and people paying or being paid). */
    val moneySide: Side get() = moneySideOf(mode)

    fun parts(side: Side): List<Part> = if (side == Side.FROM) from else to

    /** One part on each side: the sheet shows two plain pickers instead of the split editor. */
    val isSimple: Boolean get() = from.size == 1 && to.size == 1

    /** What may be picked on [side] in this mode. */
    fun allowed(side: Side): Set<ChoiceKind> = allowedKinds(mode, refund, side)

    /** The total in paise, or null while the amount is empty, unfinished or not above zero. */
    val total: Long? get() = Calculator.preview(amountText)?.takeIf { it > 0 }

    /** How [side]'s parts share the total. */
    fun amounts(side: Side): SideAmounts {
        val total = total ?: return SideAmounts.Problem(FormProblem.NoAmount)
        return shareOut(total, parts(side), side)
    }

    /** The form as a draft the ledger can check and save, or every problem in the way. */
    fun toDraft(): DraftResult {
        val problems = mutableListOf<FormProblem>()
        if (total == null) problems += FormProblem.NoAmount
        for (side in Side.entries) {
            if (parts(side).any { it.bucketId == null }) problems += FormProblem.MissingBucket(side)
        }
        val fromIds = from.mapNotNull { it.bucketId }.toSet()
        if (to.any { it.bucketId in fromIds }) problems += FormProblem.SameOnBothSides
        val shares = if (total != null) {
            Side.entries.associateWith { side ->
                when (val a = amounts(side)) {
                    is SideAmounts.Shared -> a.amounts
                    is SideAmounts.Problem -> { problems += a.problem; null }
                }
            }
        } else {
            emptyMap()
        }
        if (problems.isNotEmpty()) return DraftResult.NotReady(problems.distinct())

        val outs = from.zip(shares.getValue(Side.FROM)!!) { p, a -> p.toLine(-a) }
        val ins = to.zip(shares.getValue(Side.TO)!!) { p, a -> p.toLine(a) }
        return DraftResult.Ready(
            TxnDraft(
                kind = kind,
                onDate = date,
                lines = outs + ins,
                atTime = atTime,
                title = title.trim().ifEmpty { null },
                note = note.trim().ifEmpty { null },
                tagIds = tagIds,
                withPersonIds = withPersonIds,
            ),
        )
    }

    private fun Part.toLine(amount: Long) = LineDraft(bucketId!!, amount, note?.trim()?.ifEmpty { null }, tagIds, lineId)

    // --- Changes the sheet makes ------------------------------------------------------------

    /**
     * Switches between Spent, Received and Transfer. The accounts already chosen stay on the
     * money side; the other side starts empty, since a category of one kind never fits another.
     */
    fun withMode(next: EntryMode): EntryForm {
        if (next == mode) return this
        val keep = parts(moneySide)
        val fresh = listOf(Part())
        val (newFrom, newTo) = when (moneySideOf(next)) {
            Side.FROM -> keep to fresh
            Side.TO -> fresh to keep
        }
        return copy(mode = next, from = newFrom, to = newTo, refund = false, refundOf = null, payBack = false)
    }

    /** Turns "this is a refund" on or off (Received only). The category side starts over. */
    fun withRefund(on: Boolean): EntryForm {
        if (mode != EntryMode.RECEIVED || on == refund) return this
        return copy(refund = on, refundOf = null, from = listOf(Part()))
    }

    fun withPart(side: Side, index: Int, part: Part): EntryForm = replaceSide(side) { it.toMutableList().also { l -> l[index] = part } }

    fun addPart(side: Side, part: Part = Part()): EntryForm = replaceSide(side) { it + part }

    /** Removes a part. A side always keeps one part. */
    fun removePart(side: Side, index: Int): EntryForm = replaceSide(side) {
        if (it.size <= 1) listOf(Part(lineId = it.firstOrNull()?.lineId)) else it.filterIndexed { i, _ -> i != index }
    }

    /** Clears every amount on [side], so its parts share the total equally. */
    fun splitEqually(side: Side): EntryForm = replaceSide(side) { parts -> parts.map { it.copy(amountText = "") } }

    private fun replaceSide(side: Side, change: (List<Part>) -> List<Part>): EntryForm =
        if (side == Side.FROM) copy(from = change(from)) else copy(to = change(to))

    /**
     * The same transaction as a new one on [date]: no line ids, no refund link, no receipts.
     * Used by "Copy" and "Copy as new".
     */
    fun asCopy(date: LocalDate): EntryForm = copy(
        date = date,
        txnId = null,
        refundOf = null,
        attachmentIds = emptyList(),
        from = from.map { it.copy(lineId = null) },
        to = to.map { it.copy(lineId = null) },
    )

    companion object {
        fun moneySideOf(mode: EntryMode): Side = if (mode == EntryMode.RECEIVED) Side.TO else Side.FROM

        fun allowedKinds(mode: EntryMode, refund: Boolean, side: Side): Set<ChoiceKind> {
            val money = setOf(ChoiceKind.ACCOUNT, ChoiceKind.PERSON)
            return when (mode) {
                EntryMode.SPENT -> if (side == Side.FROM) money else setOf(ChoiceKind.SPENDING, ChoiceKind.PERSON)
                EntryMode.RECEIVED -> when {
                    side == Side.TO -> money
                    refund -> setOf(ChoiceKind.SPENDING)
                    else -> setOf(ChoiceKind.INCOME)
                }
                EntryMode.TRANSFER -> money
            }
        }

        /**
         * Shares [total] between [parts]: typed amounts stay as typed, and the blank parts share
         * what is left equally (leftover paise to the earlier parts).
         */
        fun shareOut(total: Long, parts: List<Part>, side: Side): SideAmounts {
            val typed = arrayOfNulls<Long>(parts.size)
            parts.forEachIndexed { i, p ->
                if (p.amountText.isNotBlank()) {
                    val v = Calculator.preview(p.amountText)
                    if (v == null || v <= 0) return SideAmounts.Problem(FormProblem.BadPartAmount(side, i))
                    typed[i] = v
                }
            }
            val typedSum = try {
                Money.sum(typed.filterNotNull())
            } catch (_: ArithmeticException) {
                return SideAmounts.Problem(FormProblem.Over(side, Long.MAX_VALUE))
            }
            val blanks = typed.count { it == null }
            val rest = total - typedSum
            if (blanks == 0) {
                return when {
                    rest > 0 -> SideAmounts.Problem(FormProblem.Short(side, rest))
                    rest < 0 -> SideAmounts.Problem(FormProblem.Over(side, -rest))
                    else -> SideAmounts.Shared(typed.map { it!! })
                }
            }
            if (rest < 0) return SideAmounts.Problem(FormProblem.Over(side, -rest))
            if (rest < blanks) return SideAmounts.Problem(FormProblem.NothingLeft(side))
            val shares = ArrayDeque(Money.splitEqually(rest, blanks))
            return SideAmounts.Shared(typed.map { it ?: shares.removeFirst() })
        }

        /**
         * A form showing a saved transaction (or a template's or a copy's draft). Returns null for
         * kinds the sheet does not edit (opening balances and adjustments have their own screens).
         * On each side the first part is left blank (it takes the rest), the others keep their
         * amounts, so changing the total moves the first part.
         */
        fun fromDraft(
            draft: TxnDraft,
            txnId: Long? = null,
            refundOf: Long? = null,
            attachmentIds: List<Long> = emptyList(),
        ): EntryForm? {
            val mode = when (draft.kind) {
                TxnKind.SPEND -> EntryMode.SPENT
                TxnKind.INCOME, TxnKind.REFUND -> EntryMode.RECEIVED
                TxnKind.TRANSFER, TxnKind.REPAYMENT -> EntryMode.TRANSFER
                TxnKind.OPENING, TxnKind.ADJUSTMENT -> return null
            }
            fun side(lines: List<LineDraft>) = lines.mapIndexed { i, l ->
                Part(
                    bucketId = l.bucketId,
                    amountText = if (i == 0) "" else plainAmount(kotlin.math.abs(l.amount)),
                    note = l.note,
                    tagIds = l.tagIds,
                    lineId = l.id,
                )
            }.ifEmpty { listOf(Part()) }
            val total = draft.lines.filter { it.amount > 0 }.sumOf { it.amount }
            return EntryForm(
                mode = mode,
                date = draft.onDate,
                amountText = if (total > 0) plainAmount(total) else "",
                from = side(draft.lines.filter { it.amount < 0 }),
                to = side(draft.lines.filter { it.amount > 0 }),
                atTime = draft.atTime,
                title = draft.title.orEmpty(),
                note = draft.note.orEmpty(),
                tagIds = draft.tagIds,
                withPersonIds = draft.withPersonIds,
                refund = draft.kind == TxnKind.REFUND,
                refundOf = refundOf.takeIf { draft.kind == TxnKind.REFUND },
                payBack = draft.kind == TxnKind.REPAYMENT,
                attachmentIds = attachmentIds,
                txnId = txnId,
            )
        }

        /**
         * A repayment with [personId], started from their page: when they owe you (or nothing is
         * owed) the money comes from them into [accountId]; when you owe them it goes from
         * [accountId] to them. The amount starts as what is owed, and can be changed.
         */
        fun payBackFor(personId: Long, personBalance: Long, accountId: Long?, date: LocalDate): EntryForm {
            val theyPay = personBalance >= 0
            val person = Part(personId)
            val account = Part(accountId)
            return EntryForm(
                mode = EntryMode.TRANSFER,
                date = date,
                amountText = if (personBalance != 0L) plainAmount(kotlin.math.abs(personBalance)) else "",
                from = listOf(if (theyPay) person else account),
                to = listOf(if (theyPay) account else person),
                payBack = true,
            )
        }

        /** Paise as calculator text: 125000 is "1250", 125050 is "1250.50". */
        fun plainAmount(paise: Long): String {
            require(paise >= 0) { "Amount text is never negative" }
            val rupees = paise / 100
            val p = paise % 100
            return if (p == 0L) rupees.toString() else "$rupees.${p.toString().padStart(2, '0')}"
        }

        /**
         * Whether a transfer with a person is most likely someone paying back: money coming from
         * a person who owes you, or going to a person you owe. [personBalance] is the person's
         * balance (positive: they owe you).
         */
        fun suggestPayBack(personOnFromSide: Boolean, personBalance: Long): Boolean =
            if (personOnFromSide) personBalance > 0 else personBalance < 0
    }
}
