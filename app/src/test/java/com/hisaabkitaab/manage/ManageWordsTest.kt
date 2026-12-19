package com.hisaabkitaab.manage

import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.entry.EntryForm
import com.hisaabkitaab.entry.EntryMode
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ui.components.timeLabel
import com.hisaabkitaab.ui.manage.filterFor
import com.hisaabkitaab.ui.icons.BucketIcons
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.nav.NavState
import com.hisaabkitaab.ui.nav.Route
import com.hisaabkitaab.ui.nav.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** Thread 7's small pure pieces: routes, filters, the repayment form, time words, icon keys. */
class ManageWordsTest {
    @Test fun everyNewRouteReadsBackFromItsKey() {
        val routes = listOf(
            Route.Accounts, Route.Account(3), Route.AccountEdit(null), Route.AccountEdit(4), Route.Categories,
            Route.Category(5), Route.TagPage(6), Route.Person(7), Route.PersonEdit(null), Route.PersonEdit(8),
            Route.MoveSome(false, 9), Route.MoveSome(true, 10), Route.TxnsOf(false, 11), Route.TxnsOf(true, 12),
        )
        routes.forEach { assertEquals(it, Route.fromKey(it.key)) }
        val nav = NavState().selectTab(Tab.MORE).push(Route.Categories).push(Route.Category(5)).push(Route.MoveSome(false, 5))
        assertEquals(nav, NavState.decode(nav.encode()))
    }

    @Test fun filtersForOnePlaceUseTheRightGroup() {
        assertEquals(setOf(1L), filterFor(false, 1, ChoiceKind.ACCOUNT).accounts)
        assertEquals(setOf(2L), filterFor(false, 2, ChoiceKind.PERSON).people)
        assertEquals(setOf(3L), filterFor(false, 3, ChoiceKind.INCOME).categories)
        assertEquals(setOf(4L), filterFor(true, 4, null).tags)
    }

    @Test fun aRepaymentFromSomeoneWhoOwesYouComesFromThem() {
        val f = EntryForm.payBackFor(personId = 9, personBalance = 400_00, accountId = 2, date = LocalDate.of(2026, 12, 19))
        assertEquals(EntryMode.TRANSFER, f.mode)
        assertEquals(TxnKind.REPAYMENT, f.kind)
        assertEquals("400", f.amountText)
        assertEquals(9L, f.from.single().bucketId)
        assertEquals(2L, f.to.single().bucketId)
        val mine = EntryForm.payBackFor(9, -250_50, 2, LocalDate.of(2026, 12, 19))
        assertEquals("250.50", mine.amountText)
        assertEquals(2L, mine.from.single().bucketId)
        assertEquals(9L, mine.to.single().bucketId)
        assertEquals("", EntryForm.payBackFor(9, 0, null, LocalDate.of(2026, 12, 19)).amountText)
    }

    @Test fun timeWords() {
        assertEquals("Add time", timeLabel(null))
        assertEquals("9:05 am", timeLabel(LocalTime.of(9, 5)))
        assertEquals("12:30 pm", timeLabel(LocalTime.of(12, 30)))
    }

    @Test fun everyOfferedIconHasItsOwnPicture() {
        CATEGORY_ICON_KEYS.forEach { key ->
            assertTrue(key, key in BucketIcons.all)
            if (key != "tag") assertNotEquals(key, HkIcons.Tag, BucketIcons.forKey(key))
        }
        assertEquals(CATEGORY_ICON_KEYS.size, CATEGORY_ICON_KEYS.map { BucketIcons.forKey(it) }.toSet().size)
        AccountKind.entries.forEach { assertTrue(it.icon in BucketIcons.all) }
    }
}
