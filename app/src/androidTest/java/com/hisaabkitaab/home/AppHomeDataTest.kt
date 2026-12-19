package com.hisaabkitaab.home

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.LedgerFixture
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.TxnDraft
import com.hisaabkitaab.manage.AppManageData
import com.hisaabkitaab.money.CalendarPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Home's data against a real (in-memory) database: the month's sums, accounts, people and layout. */
@RunWith(AndroidJUnit4::class)
class AppHomeDataTest {
    private lateinit var f: LedgerFixture
    private lateinit var databases: MutableStateFlow<AppDatabase>
    private lateinit var data: AppHomeData
    private val today = LocalDate.of(2026, 12, 19)
    private val cal = CalendarPrefs()

    @Before fun setUp() = runBlocking {
        f = LedgerFixture().seedBuckets()
        databases = MutableStateFlow(f.db)
        data = AppHomeData({ databases.value }, databases, AppManageData({ databases.value }, databases, f.clock))
    }

    @After fun tearDown() = f.close()

    private suspend fun txn(kind: TxnKind, day: Int, month: Int = 12, vararg lines: Pair<Long, Long>): Long =
        f.ledger.create(TxnDraft(kind, LocalDate.of(2026, month, day), lines.map { LineDraft(it.first, it.second) }))

    @Test fun theMonthCountsOwnSpendingNetOfRefundsAndLeavesOutAFriendsShare() = runBlocking<Unit> {
        // 1,000 on the card for shopping, 400 of it Shantanu's share.
        txn(TxnKind.SPEND, 5, 12, f.card to -1000_00, f.shopping to 600_00, f.shantanu to 400_00)
        txn(TxnKind.SPEND, 6, 12, f.cash to -250_00, f.transport to 250_00)
        txn(TxnKind.REFUND, 8, 12, f.card to 100_00, f.shopping to -100_00)
        txn(TxnKind.INCOME, 1, 12, f.bank to 50_000_00, f.salary to -50_000_00)
        // Not counted: last month, the bin, and a private account.
        txn(TxnKind.SPEND, 28, 11, f.cash to -999_00, f.food to 999_00)
        f.ledger.moveToBin(listOf(txn(TxnKind.SPEND, 9, 12, f.cash to -777_00, f.food to 777_00)))
        txn(TxnKind.SPEND, 10, 12, f.secret to -5000_00, f.food to 5000_00)

        val o = data.overview(today, cal).first()
        assertEquals(750_00L, o.month.spent)
        assertEquals(50_000_00L, o.month.cameIn)
        // Cab rolls up into Transport on the ribbon.
        assertEquals(listOf("Shopping" to 500_00L, "Transport" to 250_00L), o.month.parts.map { it.name to it.amount })
        assertEquals(LocalDate.of(2026, 12, 1), o.month.period.start)
    }

    @Test fun theMonthFollowsTheMonthStartDay() = runBlocking<Unit> {
        txn(TxnKind.SPEND, 20, 12, f.cash to -100_00, f.food to 100_00)
        txn(TxnKind.SPEND, 26, 11, f.cash to -40_00, f.food to 40_00)
        val o = data.overview(today, CalendarPrefs(monthStartDay = 25)).first()
        // 25 Nov to 24 Dec.
        assertEquals(140_00L, o.month.spent)
    }

    @Test fun accountsAndPeopleAreAsTheirScreensShowThem() = runBlocking<Unit> {
        txn(TxnKind.SPEND, 5, 12, f.card to -1000_00, f.shopping to 600_00, f.shantanu to 400_00)
        txn(TxnKind.SPEND, 6, 12, f.kaushik to -750_00, f.food to 750_00)
        val o = data.overview(today, cal).first()
        assertFalse(o.accountList.any { it.id == f.secret })
        assertEquals(-1000_00L, o.accountList.first { it.id == f.card }.balance)
        assertEquals(listOf("Kaushik" to -750_00L, "Shantanu" to 400_00L), o.openPeople.map { it.name to it.balance })
        assertFalse(o.isBrandNew)
    }

    @Test fun theLayoutIsSavedAndSeenAndFollowsARestoredDatabase() = runBlocking<Unit> {
        assertEquals(HomeLayout.DEFAULT, data.layout().first())
        val mine = HomeLayout.DEFAULT.move(HomeCardKind.PEOPLE, -1).setShown(HomeCardKind.THIS_MONTH, false)
        data.saveLayout(mine)
        assertEquals(mine, withTimeout(5_000) { data.layout().first { it == mine } })
        assertEquals(listOf(HomeCardKind.PEOPLE, HomeCardKind.ACCOUNTS), data.overview(today, cal).first().layout.shown)

        // A restore swaps the database: Home follows the new one's layout without a restart.
        val other = AppDatabase.inMemory(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            databases.value = other
            assertEquals(HomeLayout.DEFAULT, withTimeout(5_000) { data.layout().first { it == HomeLayout.DEFAULT } })
            assertTrue(data.overview(today, cal).first().isBrandNew)
        } finally {
            other.close()
        }
    }
}
