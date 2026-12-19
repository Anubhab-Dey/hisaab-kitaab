package com.hisaabkitaab.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.TxnKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Search, balances and running balance against real data. */
@RunWith(AndroidJUnit4::class)
class QueriesTest {
    private lateinit var f: LedgerFixture
    private lateinit var q: LedgerQueries
    private var mall = 0L; private var dinner = 0L; private var cab = 0L; private var hidden = 0L; private var binned = 0L
    private var goa = 0L

    @Before fun open() = runTest {
        f = LedgerFixture().seedBuckets()
        q = LedgerQueries(f.db)
        with(f) {
            goa = ledger.createTag("Goa trip")
            mall = ledger.create(draft(TxnKind.SPEND, card to -5_000_00, shopping to 3_000_00, shantanu to 2_000_00, day = 10).copy(title = "Mall 50% sale"))
            dinner = ledger.create(
                draft(TxnKind.SPEND, card to -1_800_00, food to 1_800_00, day = 12).copy(title = "Dinner", withPersonIds = setOf(kaushik), tagIds = setOf(goa)),
            )
            cab = ledger.create(
                draft(TxnKind.SPEND, kaushik to -300_00, transport to 300_00, day = 13).copy(
                    lines = listOf(LineDraft(kaushik, -300_00), LineDraft(transport, 300_00, note = "airport", tagIds = setOf(goa))),
                ),
            )
            hidden = ledger.create(draft(TxnKind.SPEND, secret to -999_00, food to 999_00, day = 14).copy(title = "Dinner secret"))
            binned = ledger.create(draft(TxnKind.SPEND, cash to -40_00, food to 40_00, day = 14).copy(title = "Dinner snack"))
            ledger.moveToBin(binned)
        }
    }

    @After fun close() = f.close()

    private suspend fun ids(query: SearchQuery) = q.search(query).map { it.txn.id }

    @Test fun textSearchLooksEverywhere() = runTest {
        assertEquals(listOf(dinner), ids(SearchQuery("dinner")))
        assertEquals(listOf(mall), ids(SearchQuery("shantanu"))) // bucket name on a line
        assertEquals(listOf(cab, dinner), ids(SearchQuery("kaushik"))) // line, and "with"
        assertEquals(listOf(cab), ids(SearchQuery("airport"))) // line note
        assertEquals(listOf(cab, dinner), ids(SearchQuery("\"goa trip\""))) // line tag and txn tag
        assertEquals(listOf(mall), ids(SearchQuery("50%"))) // % is literal, not a wildcard
        assertTrue(ids(SearchQuery("5_%")).isEmpty())
        assertEquals(listOf(dinner), ids(SearchQuery("DINNER kaushik"))) // all words, any case
        assertEquals(listOf(dinner), ids(SearchQuery("1,800"))) // amount
        assertEquals(listOf(mall), ids(SearchQuery("2000"))) // a line's amount
    }

    @Test fun binAndPrivateAreLeftOutUnlessAsked() = runTest {
        assertEquals(listOf(dinner), ids(SearchQuery("dinner")))
        assertEquals(listOf(hidden, dinner), ids(SearchQuery("dinner", unlocked = true)))
        assertEquals(listOf(binned, dinner), ids(SearchQuery("dinner", includeBin = true)))
        assertEquals(listOf(binned, hidden, dinner), ids(SearchQuery("dinner", includeBin = true, unlocked = true)))
    }

    @Test fun filtersCombine() = runTest {
        with(f) {
            val parent = dao.category(transport)!!.parentId!!
            assertEquals(listOf(cab), ids(SearchQuery(bucketIds = setOf(parent)))) // sub-categories included
            assertTrue(ids(SearchQuery(bucketIds = setOf(parent), includeSubcategories = false)).isEmpty())
            assertEquals(listOf(cab, dinner), ids(SearchQuery(withPersonIds = setOf(kaushik))))
            assertEquals(listOf(cab, dinner), ids(SearchQuery(tagIds = setOf(goa))))
            assertEquals(listOf(dinner, mall), ids(SearchQuery(minAmount = 1_000_00)))
            assertEquals(listOf(dinner), ids(SearchQuery(minAmount = 1_000_00, maxAmount = 1_800_00)))
            assertEquals(listOf(cab, dinner), ids(SearchQuery(from = LocalDate.of(2026, 12, 11))))
            assertEquals(listOf(mall), ids(SearchQuery(to = LocalDate.of(2026, 12, 10))))
            assertEquals(emptyList<Long>(), ids(SearchQuery(kinds = setOf(TxnKind.REFUND))))
            assertEquals(listOf(dinner), ids(SearchQuery(limit = 1, offset = 1)))
            val hit = q.search(SearchQuery("mall")).single()
            assertEquals(5_000_00L, hit.size)
            assertEquals("Mall 50% sale", hit.txn.title)
        }
    }

    @Test fun runningBalanceAndBalances() = runTest {
        with(f) {
            ledger.setOpeningBalance(card, 10_000_00, LocalDate.of(2026, 12, 1))
            val all = q.runningBalance(card)
            assertEquals(listOf(10_000_00L, 5_000_00L, 3_200_00L), all.rows.map { it.balance })
            val fromMid = q.runningBalance(card, from = LocalDate.of(2026, 12, 11))
            assertEquals(5_000_00L, fromMid.opening)
            assertEquals(3_200_00L, fromMid.closing)
            assertEquals(5_000_00L, q.balanceAsOf(card, LocalDate.of(2026, 12, 11)))
            val balances = q.balances()
            assertEquals(3_200_00L, balances[card])
            assertEquals(2_000_00L + 1_800_00L, balances[food]!! + balances[shantanu]!!) // locked: no secret food
            assertEquals(null, balances[secret])
            assertEquals(-999_00L, q.balances(unlocked = true)[secret])
            assertEquals(-300_00L, q.runningBalance(kaushik).closing) // you owe Kaushik
        }
    }
}
