package com.hisaabkitaab.home

import com.hisaabkitaab.data.db.HomeCard
import com.hisaabkitaab.home.HomeCardKind.ACCOUNTS
import com.hisaabkitaab.home.HomeCardKind.PEOPLE
import com.hisaabkitaab.home.HomeCardKind.THIS_MONTH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    private fun row(position: Int, kind: String, enabled: Boolean = true, config: String? = null, id: Long = 0) =
        HomeCard(id = id, position = position, kind = kind, enabled = enabled, config = config)

    @Test fun noRowsGivesEveryCardOnInTheMockupOrder() {
        assertEquals(HomeLayout.DEFAULT, HomeLayout.fromRows(emptyList()))
        assertEquals(listOf(THIS_MONTH, ACCOUNTS, PEOPLE), HomeLayout.DEFAULT.shown)
    }

    @Test fun storedWordsAreFixed() {
        // These words are in users' backups; changing one would lose their layout.
        assertEquals(listOf("this_month", "accounts", "people"), HomeCardKind.entries.map { it.code })
    }

    @Test fun rowsAreReadByPositionAndSwitchedOffCardsStayListed() {
        val l = HomeLayout.fromRows(listOf(row(2, "this_month"), row(0, "people", enabled = false), row(1, "accounts")))
        assertEquals(listOf(PEOPLE to false, ACCOUNTS to true, THIS_MONTH to true), l.cards)
        assertEquals(listOf(ACCOUNTS, THIS_MONTH), l.shown)
        assertFalse(l.isShown(PEOPLE))
    }

    @Test fun aKnownCardWithoutARowIsAddedAtTheEndSwitchedOn() {
        val l = HomeLayout.fromRows(listOf(row(0, "people", enabled = false), row(1, "this_month")))
        assertEquals(listOf(PEOPLE to false, THIS_MONTH to true, ACCOUNTS to true), l.cards)
    }

    @Test fun aRepeatedKindKeepsOnlyItsFirstRow() {
        val l = HomeLayout.fromRows(listOf(row(0, "accounts", enabled = false, id = 1), row(1, "accounts", id = 2), row(1, "people", id = 3)))
        assertEquals(listOf(ACCOUNTS to false, PEOPLE to true, THIS_MONTH to true), l.cards)
    }

    @Test fun unknownCardsAreKeptInPlaceAndWrittenBackUnchanged() {
        val rows = listOf(row(0, "this_month"), row(1, "fixed_costs", config = "{\"v\":1}"), row(2, "accounts"), row(3, "people"))
        val l = HomeLayout.fromRows(rows)
        assertEquals(listOf(THIS_MONTH, ACCOUNTS, PEOPLE), l.shown)
        val moved = l.move(ACCOUNTS, -1)
        // Accounts swaps with This month, its known neighbour; the unknown card keeps slot 1.
        assertEquals(
            listOf("accounts", "fixed_costs", "this_month", "people"),
            moved.toRows().map { it.kind },
        )
        assertEquals("{\"v\":1}", moved.toRows()[1].config)
    }

    @Test fun movingSwapsWithTheNeighbourAndStopsAtTheEnds() {
        val l = HomeLayout.DEFAULT
        assertFalse(l.canMove(THIS_MONTH, -1))
        assertTrue(l.canMove(THIS_MONTH, 1))
        assertFalse(l.canMove(PEOPLE, 1))
        assertSame(l, l.move(THIS_MONTH, -1))
        assertSame(l, l.move(ACCOUNTS, 2))
        assertEquals(listOf(ACCOUNTS, THIS_MONTH, PEOPLE), l.move(THIS_MONTH, 1).shown)
        assertEquals(listOf(THIS_MONTH, PEOPLE, ACCOUNTS), l.move(PEOPLE, -1).shown)
    }

    @Test fun switchingACardOffKeepsItsPlace() {
        val l = HomeLayout.DEFAULT.setShown(ACCOUNTS, false)
        assertEquals(listOf(THIS_MONTH, PEOPLE), l.shown)
        assertEquals(listOf(THIS_MONTH to true, ACCOUNTS to false, PEOPLE to true), l.cards)
        assertEquals(HomeLayout.DEFAULT, l.setShown(ACCOUNTS, true))
    }

    @Test fun rowsAreNumberedFromZeroAndReadBackTheSame() {
        val l = HomeLayout.DEFAULT.move(PEOPLE, -1).setShown(THIS_MONTH, false)
        val rows = l.toRows()
        assertEquals(listOf(0, 1, 2), rows.map { it.position })
        assertEquals(listOf(false, true, true), rows.map { it.enabled })
        assertEquals(l, HomeLayout.fromRows(rows))
    }
}
