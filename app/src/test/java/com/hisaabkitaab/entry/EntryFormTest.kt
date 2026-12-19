package com.hisaabkitaab.entry

import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.RecentLineRow
import com.hisaabkitaab.data.db.Tag
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.LedgerProblem
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.TxnDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class EntryFormTest {
    private val day = LocalDate.of(2026, 12, 14)
    private val card = 1L; private val cash = 2L; private val bank = 3L
    private val shopping = 10L; private val food = 11L; private val salary = 12L
    private val shantanu = 20L; private val kaushik = 21L

    private fun form(mode: EntryMode = EntryMode.SPENT, amount: String = "5000", from: List<Part>, to: List<Part>) =
        EntryForm(mode = mode, date = day, amountText = amount, from = from, to = to)

    private fun ready(f: EntryForm): TxnDraft = (f.toDraft() as DraftResult.Ready).draft

    private fun problems(f: EntryForm): List<FormProblem> = (f.toDraft() as DraftResult.NotReady).problems

    private fun amounts(d: TxnDraft) = d.lines.map { it.bucketId to it.amount }

    // --- The common case -----------------------------------------------------------------------

    @Test fun threeTapSpendBecomesTwoBalancedLines() {
        val d = ready(form(from = listOf(Part(card)), to = listOf(Part(food)), amount = "450+120"))
        assertEquals(TxnKind.SPEND, d.kind)
        assertEquals(listOf(card to -57000L, food to 57000L), amounts(d))
        assertEquals(0L, d.lines.sumOf { it.amount })
        assertEquals(day, d.onDate)
    }

    @Test fun anEmptyFormSaysWhatIsMissing() {
        val p = problems(EntryForm(date = day))
        assertEquals(
            listOf(FormProblem.NoAmount, FormProblem.MissingBucket(Side.FROM), FormProblem.MissingBucket(Side.TO)),
            p,
        )
        assertEquals("Choose what you paid with", p[1].message(EntryMode.SPENT, false) { "" })
        assertEquals("Choose a category", p[2].message(EntryMode.SPENT, false) { "" })
    }

    @Test fun zeroOrUnfinishedAmountIsNoAmount() {
        assertTrue(FormProblem.NoAmount in problems(form(amount = "0", from = listOf(Part(card)), to = listOf(Part(food)))))
        assertTrue(FormProblem.NoAmount in problems(form(amount = "", from = listOf(Part(card)), to = listOf(Part(food)))))
        // A trailing operator is ignored, as the live answer shows.
        assertEquals(45000L, ready(form(amount = "450+", from = listOf(Part(card)), to = listOf(Part(food)))).lines[1].amount)
    }

    // --- Splits ----------------------------------------------------------------------------------

    @Test fun purchasePartlyForAFriendKeepsOnlyYourShareAsSpending() {
        // ₹5,000 by card; ₹2,000 of it was Shantanu's.
        val d = ready(form(from = listOf(Part(card)), to = listOf(Part(shopping), Part(shantanu, "2000"))))
        assertEquals(listOf(card to -500000L, shopping to 300000L, shantanu to 200000L), amounts(d))
    }

    @Test fun blankPartsShareWhatIsLeftEqually() {
        val d = ready(form(amount = "100", from = listOf(Part(card)), to = listOf(Part(food), Part(shantanu), Part(kaushik))))
        assertEquals(listOf(3334L, 3333L, 3333L), d.lines.drop(1).map { it.amount })
        val withOneTyped = ready(form(amount = "100", from = listOf(Part(card)), to = listOf(Part(food, "40"), Part(shantanu), Part(kaushik))))
        assertEquals(listOf(4000L, 3000L, 3000L), withOneTyped.lines.drop(1).map { it.amount })
    }

    @Test fun splitEquallyClearsTypedAmounts() {
        val f = form(amount = "90", from = listOf(Part(card)), to = listOf(Part(food, "60"), Part(shantanu, "30"))).splitEqually(Side.TO)
        assertTrue(f.to.all { it.amountText.isEmpty() })
        assertEquals(listOf(4500L, 4500L), ready(f).lines.drop(1).map { it.amount })
        assertEquals(listOf(3000L, 3000L, 3000L), ready(f.addPart(Side.TO, Part(kaushik))).lines.drop(1).map { it.amount })
    }

    @Test fun paymentSplitAcrossTwoAccounts() {
        val d = ready(form(amount = "1000", from = listOf(Part(card, "600"), Part(cash)), to = listOf(Part(food))))
        assertEquals(listOf(card to -60000L, cash to -40000L, food to 100000L), amounts(d))
    }

    @Test fun typedPartsThatDoNotAddUpAreExplained() {
        val short = problems(form(amount = "100", from = listOf(Part(card)), to = listOf(Part(food, "60"), Part(shantanu, "30"))))
        assertEquals(listOf(FormProblem.Short(Side.TO, 1000L)), short)
        assertEquals("₹10 of the amount is not placed yet", short[0].message(EntryMode.SPENT, false) { "₹${it / 100}" })

        val over = problems(form(amount = "100", from = listOf(Part(card)), to = listOf(Part(food, "80"), Part(shantanu, "30"))))
        assertEquals(listOf(FormProblem.Over(Side.TO, 1000L)), over)

        val nothingLeft = problems(form(amount = "100", from = listOf(Part(card)), to = listOf(Part(food, "100"), Part(shantanu))))
        assertEquals(listOf(FormProblem.NothingLeft(Side.TO)), nothingLeft)

        val bad = problems(form(amount = "100", from = listOf(Part(card)), to = listOf(Part(food, "0"), Part(shantanu))))
        assertEquals(listOf(FormProblem.BadPartAmount(Side.TO, 0)), bad)
    }

    @Test fun partAmountsUseTheCalculator() {
        val d = ready(form(amount = "1000", from = listOf(Part(card)), to = listOf(Part(food), Part(shantanu, "1000/4"))))
        assertEquals(25000L, d.lines.last().amount)
    }

    @Test fun theSameBucketCannotBeOnBothSides() {
        val p = problems(form(mode = EntryMode.TRANSFER, from = listOf(Part(bank)), to = listOf(Part(bank))))
        assertEquals(listOf(FormProblem.SameOnBothSides), p)
        assertEquals("From and To are the same", p[0].message(EntryMode.TRANSFER, false) { "" })
    }

    @Test fun removingTheLastPartLeavesAnEmptyOne() {
        val f = form(from = listOf(Part(card, lineId = 7)), to = listOf(Part(food)))
        assertEquals(listOf(Part(lineId = 7)), f.removePart(Side.FROM, 0).from)
        val two = f.addPart(Side.TO, Part(shantanu))
        assertEquals(listOf(Part(shantanu)), two.removePart(Side.TO, 0).to)
    }

    // --- Kinds -----------------------------------------------------------------------------------

    @Test fun eachModeMakesTheRightKind() {
        val income = form(mode = EntryMode.RECEIVED, from = listOf(Part(salary)), to = listOf(Part(bank)))
        assertEquals(TxnKind.INCOME, ready(income).kind)
        assertEquals(listOf(salary to -500000L, bank to 500000L), amounts(ready(income)))
        assertEquals(TxnKind.REFUND, income.copy(refund = true).kind)
        val transfer = form(mode = EntryMode.TRANSFER, from = listOf(Part(bank)), to = listOf(Part(cash)))
        assertEquals(TxnKind.TRANSFER, ready(transfer).kind)
        assertEquals(TxnKind.REPAYMENT, transfer.copy(payBack = true).kind)
    }

    @Test fun whatEachSideMayHold() {
        assertEquals(setOf(ChoiceKind.ACCOUNT, ChoiceKind.PERSON), EntryForm.allowedKinds(EntryMode.SPENT, false, Side.FROM))
        assertEquals(setOf(ChoiceKind.SPENDING, ChoiceKind.PERSON), EntryForm.allowedKinds(EntryMode.SPENT, false, Side.TO))
        assertEquals(setOf(ChoiceKind.INCOME), EntryForm.allowedKinds(EntryMode.RECEIVED, false, Side.FROM))
        assertEquals(setOf(ChoiceKind.SPENDING), EntryForm.allowedKinds(EntryMode.RECEIVED, true, Side.FROM))
        assertEquals(setOf(ChoiceKind.ACCOUNT, ChoiceKind.PERSON), EntryForm.allowedKinds(EntryMode.RECEIVED, true, Side.TO))
        assertEquals(setOf(ChoiceKind.ACCOUNT, ChoiceKind.PERSON), EntryForm.allowedKinds(EntryMode.TRANSFER, false, Side.TO))
    }

    @Test fun switchingModeKeepsTheAccountAndTheAmount() {
        val spent = form(from = listOf(Part(card)), to = listOf(Part(food)))
        val received = spent.withMode(EntryMode.RECEIVED)
        assertEquals(listOf(Part(card)), received.to)
        assertEquals(listOf(Part()), received.from)
        assertEquals("5000", received.amountText)
        val transfer = received.withRefund(true).copy(refundOf = 9).withMode(EntryMode.TRANSFER)
        assertEquals(listOf(Part(card)), transfer.from)
        assertEquals(listOf(Part()), transfer.to)
        assertFalse(transfer.refund)
        assertNull(transfer.refundOf)
        assertEquals(spent, spent.withMode(EntryMode.SPENT))
    }

    @Test fun refundToggleStartsTheCategoryOver() {
        val f = form(mode = EntryMode.RECEIVED, from = listOf(Part(salary)), to = listOf(Part(bank))).withRefund(true)
        assertTrue(f.refund)
        assertEquals(listOf(Part()), f.from)
        assertEquals(listOf(Part(bank)), f.to)
        assertEquals(f, f.withRefund(true))
        assertEquals(listOf(Part()), f.copy(from = listOf(Part(food))).withRefund(false).from)
        // Refund only makes sense when receiving.
        val spent = form(from = listOf(Part(card)), to = listOf(Part(food)))
        assertEquals(spent, spent.withRefund(true))
    }

    @Test fun payBackIsSuggestedFromTheBalance() {
        // Shantanu owes you ₹2,000 and money comes from him: he is paying back.
        assertTrue(EntryForm.suggestPayBack(personOnFromSide = true, personBalance = 200000))
        assertFalse(EntryForm.suggestPayBack(personOnFromSide = true, personBalance = 0))
        // You owe Kaushik and money goes to him: you are paying back.
        assertTrue(EntryForm.suggestPayBack(personOnFromSide = false, personBalance = -50000))
        assertFalse(EntryForm.suggestPayBack(personOnFromSide = false, personBalance = 10000))
    }

    // --- Editing ---------------------------------------------------------------------------------

    @Test fun aSavedTransactionReadsBackIntoTheSameDraft() {
        val saved = TxnDraft(
            kind = TxnKind.SPEND,
            onDate = day,
            atTime = LocalTime.of(18, 30),
            title = "Mall",
            note = "Phoenix",
            tagIds = setOf(5),
            withPersonIds = setOf(kaushik),
            lines = listOf(
                LineDraft(card, -500000, id = 1),
                LineDraft(shopping, 300000, note = "mine", tagIds = setOf(6), id = 2),
                LineDraft(shantanu, 200000, id = 3),
            ),
        )
        val f = EntryForm.fromDraft(saved, txnId = 42, attachmentIds = listOf(8))!!
        assertEquals(EntryMode.SPENT, f.mode)
        assertEquals("5000", f.amountText)
        assertEquals(42L, f.txnId)
        assertEquals(listOf(8L), f.attachmentIds)
        // The first part of each side takes the rest; the others keep their amounts.
        assertEquals(listOf("", "2000"), f.to.map { it.amountText })
        assertEquals(saved, ready(f))
    }

    @Test fun changingTheTotalOfAnEditMovesTheFirstPart() {
        val saved = TxnDraft(
            kind = TxnKind.SPEND, onDate = day,
            lines = listOf(LineDraft(card, -500000, id = 1), LineDraft(shopping, 300000, id = 2), LineDraft(shantanu, 200000, id = 3)),
        )
        val f = EntryForm.fromDraft(saved, txnId = 1)!!.copy(amountText = "6000")
        assertEquals(listOf(card to -600000L, shopping to 400000L, shantanu to 200000L), amounts(ready(f)))
        assertEquals(listOf(1L, 2L, 3L), ready(f).lines.map { it.id })
    }

    @Test fun refundsRepaymentsAndPaiseReadBack() {
        val refund = TxnDraft(TxnKind.REFUND, day, listOf(LineDraft(shopping, -50050), LineDraft(card, 50050)))
        val f = EntryForm.fromDraft(refund, txnId = 3, refundOf = 2)!!
        assertEquals(EntryMode.RECEIVED, f.mode)
        assertTrue(f.refund)
        assertEquals(2L, f.refundOf)
        assertEquals("500.50", f.amountText)
        assertEquals(refund, ready(f))

        val repay = TxnDraft(TxnKind.REPAYMENT, day, listOf(LineDraft(shantanu, -100000), LineDraft(cash, 100000)))
        val r = EntryForm.fromDraft(repay)!!
        assertEquals(EntryMode.TRANSFER, r.mode)
        assertTrue(r.payBack)
        assertEquals(repay, ready(r))

        // A refund link never sticks to anything that is not a refund.
        assertNull(EntryForm.fromDraft(TxnDraft(TxnKind.INCOME, day, listOf(LineDraft(salary, -1), LineDraft(bank, 1))), refundOf = 2)!!.refundOf)
    }

    @Test fun openingBalancesAndAdjustmentsAreNotEditedHere() {
        assertNull(EntryForm.fromDraft(TxnDraft(TxnKind.OPENING, day, listOf(LineDraft(bank, 100), LineDraft(99, -100)))))
        assertNull(EntryForm.fromDraft(TxnDraft(TxnKind.ADJUSTMENT, day, listOf(LineDraft(bank, 100), LineDraft(98, -100)))))
    }

    @Test fun aCopyIsANewTransaction() {
        val f = EntryForm.fromDraft(
            TxnDraft(TxnKind.REFUND, day, listOf(LineDraft(shopping, -100, id = 4), LineDraft(card, 100, id = 5))),
            txnId = 9, refundOf = 3, attachmentIds = listOf(1),
        )!!
        val copy = f.asCopy(day.plusDays(5))
        assertNull(copy.txnId)
        assertNull(copy.refundOf)
        assertEquals(emptyList<Long>(), copy.attachmentIds)
        assertEquals(day.plusDays(5), copy.date)
        assertTrue((copy.from + copy.to).all { it.lineId == null })
    }

    @Test fun plainAmountIsCalculatorText() {
        assertEquals("0", EntryForm.plainAmount(0))
        assertEquals("1250", EntryForm.plainAmount(125000))
        assertEquals("1250.05", EntryForm.plainAmount(125005))
        assertEquals("0.50", EntryForm.plainAmount(50))
    }

    // --- Saving the form's state -----------------------------------------------------------------

    @Test fun theFormSurvivesBeingWrittenAsText() {
        val f = EntryForm(
            mode = EntryMode.TRANSFER,
            date = day,
            amountText = "450+120",
            from = listOf(Part(shantanu, "", "cash", setOf(1, 2), 11)),
            to = listOf(Part(cash), Part(null, "70")),
            atTime = LocalTime.of(9, 5),
            title = "Back from \"Shantanu\"",
            note = "line1\nline2",
            tagIds = setOf(3),
            withPersonIds = setOf(kaushik),
            payBack = true,
            attachmentIds = listOf(4, 5),
            txnId = 77,
        )
        assertEquals(f, EntryFormCodec.decode(EntryFormCodec.encode(f)))
        val plain = EntryForm(date = day)
        assertEquals(plain, EntryFormCodec.decode(EntryFormCodec.encode(plain)))
        assertNull(EntryFormCodec.decode("not json"))
        assertNull(EntryFormCodec.decode(""))
    }

    @Test fun requestsSurviveBeingWrittenAsText() {
        for (r in listOf(EntryRequest.New, EntryRequest.Edit(12), EntryRequest.RefundOf(5))) {
            assertEquals(r, EntryRequest.decode(r.code))
        }
        assertNull(EntryRequest.decode(null))
        assertNull(EntryRequest.decode("edit:x"))
        assertNull(EntryRequest.decode("other:1"))
    }

    // --- Pickers and lists -----------------------------------------------------------------------

    private val choices = EntryChoices(
        listOf(
            BucketChoice(cash, ChoiceKind.ACCOUNT, "Cash", sortOrder = 1),
            BucketChoice(card, ChoiceKind.ACCOUNT, "HDFC card"),
            BucketChoice(bank, ChoiceKind.ACCOUNT, "Old bank", archived = true),
            BucketChoice(30, ChoiceKind.SPENDING, "Transport"),
            BucketChoice(31, ChoiceKind.SPENDING, "Cab", parentId = 30),
            BucketChoice(food, ChoiceKind.SPENDING, "Food"),
            BucketChoice(salary, ChoiceKind.INCOME, "Salary"),
            BucketChoice(shantanu, ChoiceKind.PERSON, "Shantanu"),
        ),
        listOf(Tag(1, "trip"), Tag(2, "Old", archivedAt = 5)),
    )

    @Test fun pickersListWhatFitsWithoutArchivedOnes() {
        assertEquals(listOf(card, cash, shantanu), choices.pickable(setOf(ChoiceKind.PERSON, ChoiceKind.ACCOUNT)).map { it.id })
        assertEquals(listOf(food, 30L, 31L), choices.pickable(setOf(ChoiceKind.SPENDING)).map { it.id })
        assertEquals("Transport › Cab", choices.label(31))
        assertEquals("Unknown", choices.label(999))
        assertEquals(listOf("trip"), choices.pickableTags().map { it.name })
        assertEquals(cash, choices.findByName(" cash ", setOf(ChoiceKind.ACCOUNT))?.id)
        assertNull(choices.findByName("cash", setOf(ChoiceKind.PERSON)))
        assertEquals(ChoiceKind.PERSON, choices.kindOf(shantanu))
        assertEquals(ChoiceKind.INCOME, BucketChoice.kindOf(BucketKind.CATEGORY, CategoryDirection.INCOME))
        assertNull(BucketChoice.kindOf(BucketKind.SYSTEM, null))
    }

    @Test fun aLoopInCategoryParentsDoesNotHang() {
        val looped = EntryChoices(
            listOf(BucketChoice(1, ChoiceKind.SPENDING, "A", parentId = 2), BucketChoice(2, ChoiceKind.SPENDING, "B", parentId = 1)),
            emptyList(),
        )
        assertEquals("B › A", looped.label(1))
    }

    @Test fun ledgerRefusalsAreWordedWithNames() {
        assertEquals(
            "That gives back more for Food than the purchase spent there",
            EntryMessages.friendly(LedgerProblem.RefundTooLarge(1, food, 100), choices),
        )
        assertEquals("Old bank is archived. Pick another, or bring it back first", EntryMessages.friendly(LedgerProblem.ArchivedBucket(bank), choices))
        assertEquals("Paying back needs a person on one side", EntryMessages.friendly(LedgerProblem.KindMismatch(TxnKind.REPAYMENT, "it needs the person who is paying or being paid"), choices))
    }

    @Test fun recentLinesBecomeOneSummaryEach() {
        fun row(txn: Long, kind: TxnKind, bucket: Long, amount: Long, name: String, bk: BucketKind, title: String? = null) =
            RecentLineRow(txn, kind, day, title, bucket, amount, name, bk, null)
        val rows = listOf(
            row(2, TxnKind.SPEND, card, -500000, "HDFC card", BucketKind.ACCOUNT, "Mall"),
            row(2, TxnKind.SPEND, shopping, 300000, "Shopping", BucketKind.CATEGORY, "Mall"),
            row(2, TxnKind.SPEND, shantanu, 200000, "Shantanu", BucketKind.PERSON, "Mall"),
            row(1, TxnKind.TRANSFER, bank, -100000, "SBI", BucketKind.ACCOUNT),
            row(1, TxnKind.TRANSFER, cash, 100000, "Cash", BucketKind.ACCOUNT),
        )
        val s = TxnSummary.fromLines(rows)
        assertEquals(listOf(2L, 1L), s.map { it.id })
        assertEquals("Mall", s[0].headline)
        assertEquals("Shopping", s[0].what)
        assertEquals("HDFC card", s[0].via)
        assertEquals(500000L, s[0].size)
        assertEquals("SBI → Cash", s[1].headline)
        assertEquals(100000L, s[1].size)
    }
}
