package com.hisaabkitaab.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavStateTest {
    private val start = NavState()

    @Test fun startsAtHomeRoot() {
        assertEquals(Tab.HOME, start.tab)
        assertEquals(Route.Root(Tab.HOME), start.current)
        assertTrue(start.atTabRoot)
    }

    @Test fun eachTabKeepsItsOwnStack() {
        val s = start.selectTab(Tab.MORE).push(Route.Appearance).selectTab(Tab.HOME).selectTab(Tab.MORE)
        assertEquals(Route.Appearance, s.current)
    }

    @Test fun tappingTheCurrentTabGoesToItsRoot() {
        val s = start.selectTab(Tab.MORE).push(Route.Appearance).selectTab(Tab.MORE)
        assertEquals(Route.Root(Tab.MORE), s.current)
    }

    @Test fun backPopsThenGoesHomeThenLeaves() {
        val s = start.selectTab(Tab.MORE).push(Route.Appearance)
        val popped = s.back()!!
        assertEquals(Route.Root(Tab.MORE), popped.current)
        val home = popped.back()!!
        assertEquals(Tab.HOME, home.tab)
        assertNull(home.back())
    }

    @Test fun pushingTheSameScreenTwiceDoesNotStack() {
        val s = start.push(Route.Search).push(Route.Search)
        assertEquals(2, s.stack.size)
    }

    @Test fun pushingARootSwitchesTab() {
        assertEquals(Tab.PEOPLE, start.push(Route.Root(Tab.PEOPLE)).tab)
    }

    @Test fun survivesSavingAsText() {
        val s = start.selectTab(Tab.MORE).push(Route.Appearance).push(Route.AppLock)
            .selectTab(Tab.TRANSACTIONS).push(Route.Search).push(Route.TxnDetail(42))
        assertEquals(s, NavState.decode(s.encode()))
    }

    @Test fun unreadableSavedTextFallsBackSafely() {
        assertEquals(NavState(), NavState.decode(null))
        assertEquals(NavState(), NavState.decode("nonsense"))
        val partial = NavState.decode("more|more:more,appearance,later:unknown,gone;home:home")
        assertEquals(Tab.MORE, partial.tab)
        assertEquals(listOf(Route.Root(Tab.MORE), Route.Appearance), partial.stack)
        assertEquals(listOf(Route.Root(Tab.HOME)), partial.stacks[Tab.HOME])
    }

    @Test fun everyRouteKeyReadsBack() {
        val routes = Tab.entries.map { Route.Root(it) } + Route.Appearance + Route.DesignPreview +
            Route.AppLock + Route.Search + Route.Bin + Route.TxnDetail(7)
        routes.forEach { assertEquals(it, Route.fromKey(it.key)) }
    }

    @Test fun homeSettingsAndDataRoutesReadBack() {
        listOf(Route.HomeEdit, Route.CalendarSettings, Route.Backup, Route.Restore, Route.DeleteEverything)
            .forEach { assertEquals(it, Route.fromKey(it.key)) }
    }

    /**
     * Back up, restore and the calendar were "later" screens before thread 8, and App lock until
     * thread 9; "later" screens are gone now, so a saved stack holding one drops it (decision 0012).
     */
    @Test fun aSavedLaterScreenThatNowExistsIsDropped() {
        val s = NavState.decode("more|more:more,later:backup,later:calendar,later:app_lock")
        assertEquals(listOf(Route.Root(Tab.MORE)), s.stack)
    }
}
