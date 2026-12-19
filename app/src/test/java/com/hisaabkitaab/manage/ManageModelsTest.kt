package com.hisaabkitaab.manage

import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.BucketMovement
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.entry.BucketChoice
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.entry.TxnSummary
import com.hisaabkitaab.ledger.LedgerQueries
import com.hisaabkitaab.txns.RowTile
import com.hisaabkitaab.txns.TxnListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ManageModelsTest {
    private fun acc(id: Long, name: String, type: AccountType, balance: Long, net: Boolean = true, archived: Boolean = false) =
        AccountItem(id, name, type, inNetWorth = net, archived = archived, balance = balance)

    @Test fun accountsGroupByTypeInAFixedOrderWithArchivedApart() {
        val o = AccountsOverview.of(
            listOf(
                acc(1, "HDFC card", AccountType.CARD, -5000_00),
                acc(2, "SBI savings", AccountType.BANK, 20000_00),
                acc(3, "Cash", AccountType.CASH, 500_00),
                acc(4, "axis", AccountType.BANK, 100_00),
                acc(5, "Old wallet", AccountType.WALLET, 0, archived = true),
            ),
        )
        assertEquals(listOf(AccountKind.BANK, AccountKind.CASH, AccountKind.CARD), o.groups.map { it.kind })
        assertEquals(listOf("axis", "SBI savings"), o.groups[0].items.map { it.name }) // by name, case ignored
        assertEquals(20100_00L, o.groups[0].total)
        assertEquals(listOf(5L), o.archived.map { it.id })
        // Money held less what is owed on the card; the archived wallet is not a group.
        assertEquals(15600_00L, o.netWorth)
    }

    @Test fun netWorthLeavesOutAccountsTurnedOff() {
        val o = AccountsOverview.of(listOf(acc(1, "Bank", AccountType.BANK, 1000_00), acc(2, "Kept for Ma", AccountType.DEPOSIT, 5000_00, net = false)))
        assertEquals(1000_00L, o.netWorth)
    }

    @Test fun accountSubtitleNamesTypeDigitsAndNetWorth() {
        assertEquals("Card · ••4242", AccountItem(1, "HDFC", AccountType.CARD, last4 = "4242").subtitle)
        assertEquals("Deposit · not in net worth", AccountItem(1, "FD", AccountType.DEPOSIT, inNetWorth = false).subtitle)
        assertEquals("Bank · private", AccountItem(1, "Locker", AccountType.BANK, isPrivate = true).subtitle)
    }

    @Test fun cardsAndLoansStartAsOwedAndHaveTheirOwnIcons() {
        assertTrue(AccountKind.CARD.usuallyOwed)
        assertTrue(AccountKind.LOAN.usuallyOwed)
        assertFalse(AccountKind.BANK.usuallyOwed)
        assertTrue(AccountKind.BANK.hasLast4)
        assertFalse(AccountKind.CASH.hasLast4)
        AccountType.entries.forEach { AccountKind.of(it) } // every stored type has a kind
    }

    @Test fun peopleWithSomethingOpenComeFirstAndTotalsGoEachWay() {
        val o = PeopleOverview.of(
            listOf(
                PersonItem(1, "Zoya", balance = 0, txnCount = 3),
                PersonItem(2, "Shantanu", balance = 400_00),
                PersonItem(3, "Kaushik", balance = -250_00),
                PersonItem(4, "Amit", balance = 0),
                PersonItem(5, "Gone", balance = 100_00, archived = true),
            ),
        )
        assertEquals(listOf("Kaushik", "Shantanu", "Amit", "Zoya"), o.people.map { it.name })
        assertEquals(400_00L, o.owedToYou)
        assertEquals(250_00L, o.youOwe)
        assertEquals(listOf("Gone"), o.archived.map { it.name })
    }

    @Test fun personWordsSayWhereThingsStand() {
        assertEquals("Shantanu owes you", PersonItem(1, "Shantanu", balance = 1).headline)
        assertEquals("You owe Kaushik", PersonItem(1, "Kaushik", balance = -1).headline)
        assertEquals("All settled with Amit", PersonItem(1, "Amit").headline)
        assertEquals("Nothing yet", PersonItem(1, "Amit").rowLine)
        assertEquals("Settled", PersonItem(1, "Amit", txnCount = 2).rowLine)
        assertEquals(Standing.OWES_YOU, standingOf(5))
    }

    private fun cat(id: Long, name: String, parent: Long? = null, income: Boolean = false, archived: Boolean = false) =
        BucketChoice(id, if (income) ChoiceKind.INCOME else ChoiceKind.SPENDING, name, archived = archived, parentId = parent)

    private val cats = listOf(
        cat(1, "Transport"), cat(2, "Cab", parent = 1), cat(3, "Auto", parent = 1), cat(4, "Food"),
        cat(5, "Snacks", parent = 4), cat(6, "Street food", parent = 5), cat(7, "Salary", income = true),
        cat(8, "Old", archived = true), cat(9, "Hidden child", parent = 4, archived = true),
    )

    @Test fun treeListsParentsThenChildrenIndented() {
        val nodes = CategoryTree.flatten(cats, CategoryDirection.SPENDING, mapOf(1L to 300_00, 2L to 200_00))
        assertEquals(listOf("Food", "Snacks", "Street food", "Transport", "Auto", "Cab"), nodes.map { it.choice.name })
        assertEquals(listOf(0, 1, 2, 0, 1, 1), nodes.map { it.depth })
        assertEquals(2, nodes.first { it.choice.name == "Transport" }.children)
        assertEquals(300_00L, nodes.first { it.choice.name == "Transport" }.monthTotal)
    }

    @Test fun incomeTotalsShowAsPositiveAndArchivedListFlat() {
        val income = CategoryTree.flatten(cats, CategoryDirection.INCOME, mapOf(7L to -50000_00))
        assertEquals(50000_00L, income.single().monthTotal)
        val archived = CategoryTree.flatten(cats, CategoryDirection.SPENDING, archived = true)
        assertEquals(listOf("Hidden child", "Old"), archived.map { it.choice.name })
        assertTrue(archived.all { it.depth == 0 })
    }

    @Test fun aLoopInTheParentsDoesNotHang() {
        val loop = listOf(cat(1, "A", parent = 2), cat(2, "B", parent = 1))
        assertEquals(2, CategoryTree.flatten(loop, CategoryDirection.SPENDING).size)
    }

    @Test fun aCategoryCannotMoveIntoItselfOrBelowItselfOrAcrossDirections() {
        val targets = CategoryTree.moveTargets(cats, 4).map { it.id }.toSet()
        assertEquals(setOf(1L, 2L, 3L), targets) // not Food, Snacks, Street food, Salary or archived Old
    }

    private fun item(id: Long) = TxnListItem(
        TxnSummary(id, TxnKind.SPEND, LocalDate.of(2026, 12, id.toInt()), null, 100, "Food", "Cash"),
        RowTile.Bucket(null, null, id), emptyList(), 100, null,
    )

    @Test fun historyIsNewestFirstWithTheBalanceAfterEach() {
        val moves = (1L..5L).map { BucketMovement(it, LocalDate.of(2026, 12, it.toInt()), null, TxnKind.SPEND, null, -100) }
        val running = LedgerQueries.running(1000, moves)
        val (rows, more) = historyOf(running, (1L..5L).associateWith(::item), limit = 3)
        assertEquals(listOf(5L, 4L, 3L), rows.map { it.item.id })
        assertEquals(listOf(500L, 600L, 700L), rows.map { it.balanceAfter })
        assertEquals(-100L, rows.first().change)
        assertTrue(more)
        assertFalse(historyOf(running, (1L..5L).associateWith(::item), limit = 5).second)
    }
}
