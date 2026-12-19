package com.hisaabkitaab.txns

import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.ListLineRow
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.entry.BucketChoice
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.entry.EntryChoices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TxnListTest {
    private val d1 = LocalDate.of(2026, 12, 18)
    private val d2 = LocalDate.of(2026, 12, 16)
    private var lineId = 0L

    private fun line(
        txn: Long, kind: TxnKind, date: LocalDate, bucket: Long, name: String, bk: BucketKind, amount: Long,
        dir: CategoryDirection? = null, icon: String? = null, type: AccountType? = null, title: String? = null,
    ) = ListLineRow(txn, kind, date, title, null, ++lineId, bucket, amount, null, name, bk, dir, icon, null, type)

    private val hdfc = 1L
    private val cash = 2L
    private val shopping = 10L
    private val salary = 11L
    private val shantanu = 20L

    private val rows = listOf(
        // 3,000 at the mall: 1,800 mine, 1,200 for Shantanu.
        line(100, TxnKind.SPEND, d2, hdfc, "HDFC", BucketKind.ACCOUNT, -3000_00, type = AccountType.BANK, title = "Phoenix Mall"),
        line(100, TxnKind.SPEND, d2, shopping, "Shopping", BucketKind.CATEGORY, 1800_00, CategoryDirection.SPENDING, "bag"),
        line(100, TxnKind.SPEND, d2, shantanu, "Shantanu", BucketKind.PERSON, 1200_00),
        // A 300 refund on the same day.
        line(101, TxnKind.REFUND, d2, shopping, "Shopping", BucketKind.CATEGORY, -300_00, CategoryDirection.SPENDING, "bag"),
        line(101, TxnKind.REFUND, d2, hdfc, "HDFC", BucketKind.ACCOUNT, 300_00, type = AccountType.BANK),
        // Salary, and a cash withdrawal.
        line(102, TxnKind.INCOME, d1, salary, "Salary", BucketKind.CATEGORY, -50000_00, CategoryDirection.INCOME),
        line(102, TxnKind.INCOME, d1, hdfc, "HDFC", BucketKind.ACCOUNT, 50000_00, type = AccountType.BANK),
        line(103, TxnKind.TRANSFER, d1, hdfc, "HDFC", BucketKind.ACCOUNT, -2000_00, type = AccountType.BANK),
        line(103, TxnKind.TRANSFER, d1, cash, "Cash", BucketKind.ACCOUNT, 2000_00, type = AccountType.CASH),
        // Shantanu pays back 500.
        line(104, TxnKind.REPAYMENT, d1, shantanu, "Shantanu", BucketKind.PERSON, -500_00),
        line(104, TxnKind.REPAYMENT, d1, hdfc, "HDFC", BucketKind.ACCOUNT, 500_00, type = AccountType.BANK),
    )

    private val items = TxnListItem.build(listOf(102, 103, 104, 100, 101, 999), rows, mapOf(102L to listOf("Kaushik")))

    @Test fun keepsTheSearchOrderAndDropsMissingIds() {
        assertEquals(listOf(102L, 103L, 104L, 100L, 101L), items.map { it.id })
    }

    @Test fun spentCountsOnlyMySpendingNetOfRefunds() {
        val byId = items.associateBy { it.id }
        assertEquals(1800_00L, byId.getValue(100).spent) // the friend's share is not mine
        assertEquals(-300_00L, byId.getValue(101).spent)
        assertEquals(0L, byId.getValue(102).spent)
        assertEquals(0L, byId.getValue(103).spent)
        val days = DayGroup.of(items)
        assertEquals(listOf(d1, d2), days.map { it.date })
        assertEquals(0L, days[0].spent)
        assertEquals(1500_00L, days[1].spent)
        assertEquals(listOf(100L, 101L), days[1].items.map { it.id })
        assertEquals(emptyList<DayGroup>(), DayGroup.of(emptyList()))
    }

    @Test fun tilesPreferTheCategoryThenPersonThenAccount() {
        val byId = items.associateBy { it.id }
        assertEquals(RowTile.Bucket("bag", null, shopping), byId.getValue(100).tile)
        assertEquals(RowTile.Bucket("bank", null, hdfc), byId.getValue(103).tile) // the account it left
        assertEquals(RowTile.Person("Shantanu", shantanu), byId.getValue(104).tile)
    }

    @Test fun rowsNameWhatAndWhere() {
        val byId = items.associateBy { it.id }
        val mall = byId.getValue(100)
        assertEquals("Phoenix Mall", mall.summary.headline)
        assertEquals("Shopping · HDFC", mall.detailLine)
        assertEquals(listOf("Shantanu"), mall.people)
        assertEquals("Refund · HDFC", byId.getValue(101).detailLine)
        assertTrue(byId.getValue(101).isIncoming)
        assertEquals("Transfer", byId.getValue(103).detailLine)
        assertEquals("HDFC → Cash", byId.getValue(103).summary.headline)
        assertEquals(listOf("Kaushik"), byId.getValue(102).people) // "with" people show too
        assertEquals("Paid back", byId.getValue(104).detailLine)
    }

    @Test fun searchEverywhereFindsNamesByAnyWord() {
        val choices = EntryChoices(
            listOf(
                BucketChoice(1, ChoiceKind.ACCOUNT, "HDFC Savings"),
                BucketChoice(2, ChoiceKind.SPENDING, "Food"),
                BucketChoice(3, ChoiceKind.SPENDING, "Fast food", parentId = 2),
                BucketChoice(4, ChoiceKind.PERSON, "Kaushik"),
                BucketChoice(5, ChoiceKind.PERSON, "Old friend", archived = true),
            ),
            emptyList(),
        )
        assertEquals(listOf(2L, 3L), matchingNames(choices, "food").map { it.id })
        assertEquals(listOf(3L), matchingNames(choices, "food fast").map { it.id })
        assertEquals(listOf(1L), matchingNames(choices, "sav").map { it.id })
        assertEquals(emptyList<Long>(), matchingNames(choices, "friend").map { it.id }) // archived stays out
        assertEquals(emptyList<Long>(), matchingNames(choices, "  ").map { it.id })
    }
}
