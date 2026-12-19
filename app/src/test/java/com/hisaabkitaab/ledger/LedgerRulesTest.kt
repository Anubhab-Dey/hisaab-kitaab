package com.hisaabkitaab.ledger

import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.BucketFacts
import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.SystemRole
import com.hisaabkitaab.data.db.Tag
import com.hisaabkitaab.data.db.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

/** The ledger's rules on plain data: fast, no database, no emulator. */
class LedgerRulesTest {
    // Buckets used below. Amounts are paise.
    private val card = 1L
    private val bank = 2L
    private val cash = 3L
    private val shopping = 10L
    private val food = 11L
    private val transport = 12L
    private val oldCategory = 13L // archived
    private val salary = 20L
    private val shantanu = 30L
    private val kaushik = 31L
    private val opening = 40L
    private val adjustment = 41L
    private val valueChange = 42L

    private val buckets = listOf(
        account(card, AccountType.CARD), account(bank, AccountType.BANK), account(cash, AccountType.CASH),
        category(shopping, CategoryDirection.SPENDING), category(food, CategoryDirection.SPENDING),
        category(transport, CategoryDirection.SPENDING),
        category(oldCategory, CategoryDirection.SPENDING, archived = true),
        category(salary, CategoryDirection.INCOME),
        person(shantanu), person(kaushik),
        system(opening, SystemRole.OPENING), system(adjustment, SystemRole.ADJUSTMENT),
        system(valueChange, SystemRole.VALUE_CHANGE),
    ).associateBy { it.id }

    private val tags = mapOf(
        1L to Tag(id = 1, name = "trip"),
        2L to Tag(id = 2, name = "old", archivedAt = 5),
    )

    private val ctx = RuleContext(buckets, tags)

    private fun draft(kind: TxnKind, vararg lines: Pair<Long, Long>, tags: Set<Long> = emptySet()) =
        TxnDraft(
            kind = kind,
            onDate = LocalDate.of(2026, 12, 14),
            lines = lines.map { (bucket, amount) -> LineDraft(bucket, amount) },
            tagIds = tags,
        )

    private fun assertOk(d: TxnDraft, context: RuleContext = ctx) =
        assertEquals(emptyList<LedgerProblem>(), LedgerRules.check(d, context))

    private fun problems(d: TxnDraft, context: RuleContext = ctx) = LedgerRules.check(d, context)

    private fun assertKindRefused(d: TxnDraft) {
        val p = problems(d)
        assertTrue("expected a kind problem, got $p", p.any { it is LedgerProblem.KindMismatch })
    }

    // --- The situations from the data model design that phase 1 can record -------------------

    @Test fun shoppingPartlyForAFriend() = assertOk(
        draft(TxnKind.SPEND, card to -5_000_00, shopping to 3_000_00, shantanu to 2_000_00),
    )

    @Test fun friendRepaysPartByUpiAndPartInCash() {
        assertOk(draft(TxnKind.REPAYMENT, bank to 1_200_00, shantanu to -1_200_00))
        assertOk(draft(TxnKind.REPAYMENT, cash to 500_00, shantanu to -500_00))
    }

    @Test fun friendPaidMyCab() = assertOk(draft(TxnKind.SPEND, kaushik to -300_00, transport to 300_00))

    @Test fun dinnerWithAFriendIPaidAll() = assertOk(
        draft(TxnKind.SPEND, card to -1_800_00, food to 1_800_00).copy(withPersonIds = setOf(kaushik)),
    )

    @Test fun billSplitThreeWays() = assertOk(
        draft(TxnKind.SPEND, card to -3_000_00, food to 1_000_00, shantanu to 1_000_00, kaushik to 1_000_00),
    )

    @Test fun lendingAndBeingRepaid() {
        assertOk(draft(TxnKind.TRANSFER, bank to -10_000_00, shantanu to 10_000_00))
        assertOk(draft(TxnKind.REPAYMENT, bank to 4_000_00, shantanu to -4_000_00))
    }

    @Test fun atmWithdrawalAndCardBill() {
        assertOk(draft(TxnKind.TRANSFER, bank to -2_000_00, cash to 2_000_00))
        assertOk(draft(TxnKind.TRANSFER, bank to -15_000_00, card to 15_000_00))
    }

    @Test fun refund() = assertOk(draft(TxnKind.REFUND, bank to 500_00, shopping to -500_00))

    @Test fun salary() = assertOk(draft(TxnKind.INCOME, bank to 60_000_00, salary to -60_000_00))

    @Test fun openingBalanceForAnAccountOrAPerson() {
        assertOk(draft(TxnKind.OPENING, bank to 12_000_00, opening to -12_000_00))
        assertOk(draft(TxnKind.OPENING, card to -2_500_00, opening to 2_500_00))
        assertOk(draft(TxnKind.OPENING, shantanu to 700_00, opening to -700_00))
    }

    @Test fun reconcileAdjustment() = assertOk(draft(TxnKind.ADJUSTMENT, cash to -150_00, adjustment to 150_00))

    // --- Line rules --------------------------------------------------------------------------

    @Test fun unbalancedIsRefused() {
        val p = problems(draft(TxnKind.SPEND, card to -5_000_00, shopping to 4_999_00))
        assertTrue(LedgerProblem.Unbalanced(-100) in p)
    }

    @Test fun zeroLineIsRefused() {
        val p = problems(draft(TxnKind.SPEND, card to -100, shopping to 100, food to 0))
        assertTrue(LedgerProblem.ZeroLine(2) in p)
    }

    @Test fun fewerThanTwoLinesIsRefused() {
        assertTrue(LedgerProblem.TooFewLines in problems(draft(TxnKind.SPEND)))
        assertTrue(LedgerProblem.TooFewLines in problems(draft(TxnKind.SPEND, shopping to 100)))
    }

    @Test fun overflowingAmountsAreRefusedNotWrapped() {
        val p = problems(draft(TxnKind.TRANSFER, bank to Long.MAX_VALUE, cash to Long.MAX_VALUE, card to 2))
        assertTrue(LedgerProblem.AmountTooLarge in p)
    }

    @Test fun everyProblemIsReportedAtOnce() {
        val p = problems(draft(TxnKind.SPEND, card to 0, 999L to 5, tags = setOf(77)))
        assertTrue(LedgerProblem.ZeroLine(0) in p)
        assertTrue(LedgerProblem.Unbalanced(5) in p)
        assertTrue(LedgerProblem.UnknownBucket(999) in p)
        assertTrue(LedgerProblem.UnknownTag(77) in p)
    }

    // --- References --------------------------------------------------------------------------

    @Test fun archivedBucketsAndTagsAreRefusedOnNewTransactions() {
        val p = problems(draft(TxnKind.SPEND, card to -100, oldCategory to 100, tags = setOf(2)))
        assertTrue(LedgerProblem.ArchivedBucket(oldCategory) in p)
        assertTrue(LedgerProblem.ArchivedTag(2) in p)
    }

    @Test fun archivedBucketsAndTagsAlreadyOnTheTransactionMayStayWhenEditing() {
        val editing = ctx.copy(keptBucketIds = setOf(card, oldCategory), keptTagIds = setOf(2))
        assertOk(draft(TxnKind.SPEND, card to -100, oldCategory to 100, tags = setOf(2)), editing)
    }

    @Test fun withPeopleMustBePeople() {
        val p = problems(draft(TxnKind.SPEND, card to -100, food to 100).copy(withPersonIds = setOf(food, 555)))
        assertTrue(LedgerProblem.NotAPerson(food) in p)
        assertTrue(LedgerProblem.UnknownBucket(555) in p)
    }

    @Test fun lineIdsMustBelongToTheTransactionAndAppearOnce() {
        val d = TxnDraft(
            TxnKind.TRANSFER, LocalDate.of(2026, 1, 1),
            listOf(LineDraft(bank, -100, id = 7), LineDraft(cash, 50, id = 7), LineDraft(card, 50, id = 9)),
        )
        val p = problems(d, ctx.copy(existingLineIds = setOf(7, 8)))
        assertTrue(LedgerProblem.DuplicateLineId(7) in p)
        assertTrue(LedgerProblem.LineNotInTxn(9) in p)
    }

    // --- Kind fits lines ---------------------------------------------------------------------

    @Test fun spendNeedsASpendingCategoryAndNoIncomeOrBookkeeping() {
        assertKindRefused(draft(TxnKind.SPEND, bank to -100, cash to 100))
        assertKindRefused(draft(TxnKind.SPEND, bank to -100, salary to 100))
        assertKindRefused(draft(TxnKind.SPEND, bank to -100, food to 200, adjustment to -100))
        assertKindRefused(draft(TxnKind.SPEND, bank to 100, food to -100)) // that is a refund
    }

    @Test fun refundMustReduceSpending() {
        assertKindRefused(draft(TxnKind.REFUND, bank to -100, food to 100))
        assertKindRefused(draft(TxnKind.REFUND, bank to 100, salary to -100))
    }

    @Test fun incomeNeedsAnIncomeCategoryBringingMoneyIn() {
        assertKindRefused(draft(TxnKind.INCOME, bank to 100, food to -100))
        assertKindRefused(draft(TxnKind.INCOME, bank to -100, salary to 100))
    }

    @Test fun transfersAndRepaymentsHaveNoCategories() {
        assertKindRefused(draft(TxnKind.TRANSFER, bank to -100, food to 100))
        assertKindRefused(draft(TxnKind.TRANSFER, shantanu to -100, kaushik to 100))
        assertKindRefused(draft(TxnKind.REPAYMENT, bank to -100, cash to 100))
        assertKindRefused(draft(TxnKind.REPAYMENT, bank to 100, shantanu to -50, food to -50))
    }

    @Test fun openingAndAdjustmentAreExactPairsWithTheRightBookkeepingBucket() {
        assertKindRefused(draft(TxnKind.OPENING, bank to 100, adjustment to -100))
        assertKindRefused(draft(TxnKind.OPENING, bank to 100, food to -100))
        assertKindRefused(draft(TxnKind.OPENING, bank to 100, cash to 100, opening to -200))
        assertKindRefused(draft(TxnKind.OPENING, food to 100, opening to -100))
        assertKindRefused(draft(TxnKind.ADJUSTMENT, shantanu to 100, adjustment to -100))
        assertKindRefused(draft(TxnKind.ADJUSTMENT, bank to 100, valueChange to -100))
    }

    @Test fun valueChangesAreNotUsableInPhaseOne() {
        for (kind in TxnKind.entries) {
            val p = problems(draft(kind, bank to 100, valueChange to -100))
            assertTrue("$kind accepted a value change", p.any { it is LedgerProblem.KindMismatch })
        }
    }

    // --- Random drafts -----------------------------------------------------------------------

    @Test fun randomBalancedDraftsPassTheLineRulesAndUnbalancedOnesNeverDo() {
        val random = Random(42)
        val ids = buckets.values.filter { it.archivedAt == null }.map { it.id }
        repeat(3_000) {
            val count = random.nextInt(2, 8)
            val amounts = MutableList(count - 1) { random.nextLong(1, 1_00_000_00) * if (random.nextBoolean()) 1 else -1 }
            val last = -amounts.sum()
            if (last == 0L) return@repeat
            amounts += last
            val lines = amounts.map { ids.random(random) to it }.toTypedArray()
            val balanced = problems(draft(TxnKind.TRANSFER, *lines))
            assertTrue(balanced.none { it is LedgerProblem.Unbalanced || it is LedgerProblem.ZeroLine })

            val skew = random.nextLong(1, 100)
            val broken = lines.copyOf().also { it[0] = it[0].first to it[0].second + skew }
            assertTrue(problems(draft(TxnKind.TRANSFER, *broken)).any { it is LedgerProblem.Unbalanced })
        }
    }

    // --- Helpers -----------------------------------------------------------------------------

    private fun account(id: Long, type: AccountType) =
        BucketFacts(id, BucketKind.ACCOUNT, null, type, false, null, null)

    private fun category(id: Long, direction: CategoryDirection, archived: Boolean = false) =
        BucketFacts(id, BucketKind.CATEGORY, if (archived) 1L else null, null, null, direction, null)

    private fun person(id: Long) = BucketFacts(id, BucketKind.PERSON, null, null, null, null, null)

    private fun system(id: Long, role: SystemRole) =
        BucketFacts(id, BucketKind.SYSTEM, null, null, null, null, role)
}
