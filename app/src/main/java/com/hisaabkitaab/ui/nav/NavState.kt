package com.hisaabkitaab.ui.nav

import com.hisaabkitaab.data.db.Coded
import com.hisaabkitaab.data.db.codeOf

/**
 * The tabs of the bottom bar. Plans is in the design but stays hidden until phase 3 (decided
 * 18 Dec 2026), rather than showing an empty screen; it gets its entry here then.
 */
enum class Tab(override val code: String) : Coded {
    HOME("home"),
    TRANSACTIONS("transactions"),
    PEOPLE("people"),
    MORE("more"),
}

/** Parts of the app that later threads build; until then their rows lead to a short note. */
enum class LaterFeature(override val code: String, val title: String) : Coded {
    APP_LOCK("app_lock", "App lock"),
}

/** One screen. Each has a stable text [key], so the back stack survives the app being killed. */
sealed interface Route {
    val key: String

    data class Root(val tab: Tab) : Route {
        override val key get() = tab.code
    }
    data object Appearance : Route {
        override val key get() = "appearance"
    }
    data object DesignPreview : Route {
        override val key get() = "design_preview"
    }
    data class Later(val feature: LaterFeature) : Route {
        override val key get() = "later:${feature.code}"
    }

    /** Search everywhere: transactions, plus accounts, categories, people and tags by name. */
    data object Search : Route {
        override val key get() = "search"
    }

    /** One transaction: its parts, history and actions. */
    data class TxnDetail(val txnId: Long) : Route {
        override val key get() = "txn:$txnId"
    }

    /** Transactions moved to the bin in the last 30 days. */
    data object Bin : Route {
        override val key get() = "bin"
    }

    // --- Accounts, categories, tags and people (thread 7) ---------------------------------

    data object Accounts : Route {
        override val key get() = "accounts"
    }

    data class Account(val id: Long) : Route {
        override val key get() = "account:$id"
    }

    /** Adds an account when [id] is null, else changes it. */
    data class AccountEdit(val id: Long?) : Route {
        override val key get() = "account_edit:${id ?: 0}"
    }

    data object Categories : Route {
        override val key get() = "categories"
    }

    data class Category(val id: Long) : Route {
        override val key get() = "category:$id"
    }

    data class TagPage(val id: Long) : Route {
        override val key get() = "tag:$id"
    }

    data class Person(val id: Long) : Route {
        override val key get() = "person:$id"
    }

    /** Adds a person when [id] is null, else changes them. */
    data class PersonEdit(val id: Long?) : Route {
        override val key get() = "person_edit:${id ?: 0}"
    }

    /** Choose some of a category's lines, or a tag's transactions, to move to another. */
    data class MoveSome(val tag: Boolean, val id: Long) : Route {
        override val key get() = (if (tag) "move_tag:" else "move_lines:") + id
    }

    /** Every transaction of one account, category or person ([tag] false), or with one tag. */
    data class TxnsOf(val tag: Boolean, val id: Long) : Route {
        override val key get() = (if (tag) "txns_tag:" else "txns_of:") + id
    }

    // --- Home, settings and your data (thread 8) -------------------------------------------

    /** Which cards Home shows, and their order. */
    data object HomeEdit : Route {
        override val key get() = "home_edit"
    }

    /** Week, month and year start, and how numbers are grouped. */
    data object CalendarSettings : Route {
        override val key get() = "calendar_settings"
    }

    data object Backup : Route {
        override val key get() = "backup"
    }

    data object Restore : Route {
        override val key get() = "restore"
    }

    data object DeleteEverything : Route {
        override val key get() = "delete_everything"
    }

    companion object {
        private val plain: List<Route> by lazy {
            listOf(Appearance, DesignPreview, Search, Bin, Accounts, Categories, HomeEdit, CalendarSettings, Backup, Restore, DeleteEverything)
        }

        private val withId: Map<String, (Long) -> Route> = mapOf(
            "txn" to ::TxnDetail,
            "account" to ::Account,
            "account_edit" to { id -> AccountEdit(id.takeIf { it != 0L }) },
            "category" to ::Category,
            "tag" to ::TagPage,
            "person" to ::Person,
            "person_edit" to { id -> PersonEdit(id.takeIf { it != 0L }) },
            "move_lines" to { id -> MoveSome(false, id) },
            "move_tag" to { id -> MoveSome(true, id) },
            "txns_of" to { id -> TxnsOf(false, id) },
            "txns_tag" to { id -> TxnsOf(true, id) },
        )

        fun fromKey(key: String): Route? {
            codeOf<Tab>(key)?.let { return Root(it) }
            plain.firstOrNull { it.key == key }?.let { return it }
            return when {
                key.substringBefore(':') in withId ->
                    key.substringAfter(':', "").toLongOrNull()?.let { withId.getValue(key.substringBefore(':'))(it) }
                key.startsWith("later:") -> codeOf<LaterFeature>(key.removePrefix("later:"))?.let(::Later)
                else -> null
            }
        }
    }
}

/**
 * Where the user is: the selected tab, and a back stack per tab (each starting at that tab's
 * root), so switching tabs and coming back keeps your place. Pure and immutable, so every rule
 * below is tested on the JVM.
 *
 * Back: pops within the tab; at a tab's root goes to Home; at Home's root leaves the app.
 * Tapping the tab you are on returns to its root.
 */
data class NavState(
    val tab: Tab = Tab.HOME,
    val stacks: Map<Tab, List<Route>> = Tab.entries.associateWith { listOf(Route.Root(it)) },
) {
    val stack: List<Route> get() = stacks.getValue(tab)
    val current: Route get() = stack.last()
    val atTabRoot: Boolean get() = stack.size == 1

    fun selectTab(target: Tab): NavState =
        if (target == tab) copy(stacks = stacks + (tab to listOf(Route.Root(tab))))
        else copy(tab = target)

    fun push(route: Route): NavState =
        if (route is Route.Root) selectTab(route.tab)
        else if (current == route) this
        else copy(stacks = stacks + (tab to stack + route))

    /** The state after Back, or null when Back should leave the app. */
    fun back(): NavState? = when {
        !atTabRoot -> copy(stacks = stacks + (tab to stack.dropLast(1)))
        tab != Tab.HOME -> copy(tab = Tab.HOME)
        else -> null
    }

    /** Text form for saving: "tab|tab:key,key;tab:key". Unknown keys are dropped on reading. */
    fun encode(): String = tab.code + "|" + Tab.entries.joinToString(";") { t ->
        t.code + ":" + stacks.getValue(t).joinToString(",") { it.key }
    }

    companion object {
        fun decode(text: String?): NavState {
            if (text == null) return NavState()
            val tab = codeOf<Tab>(text.substringBefore('|')) ?: return NavState()
            val stacks = Tab.entries.associateWith { listOf<Route>(Route.Root(it)) }.toMutableMap()
            text.substringAfter('|', "").split(';').forEach { part ->
                val t = codeOf<Tab>(part.substringBefore(':')) ?: return@forEach
                val routes = part.substringAfter(':', "").split(',').drop(1).mapNotNull(Route::fromKey)
                    .filter { it !is Route.Root }
                stacks[t] = listOf(Route.Root(t)) + routes
            }
            return NavState(tab, stacks)
        }
    }
}
