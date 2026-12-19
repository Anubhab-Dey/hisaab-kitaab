package com.hisaabkitaab.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import com.hisaabkitaab.entry.EntryData
import com.hisaabkitaab.entry.EntryRequest
import com.hisaabkitaab.txns.TxnData
import com.hisaabkitaab.ui.txns.BinScreen
import com.hisaabkitaab.ui.txns.DetailActions
import com.hisaabkitaab.ui.txns.LocalMessenger
import com.hisaabkitaab.ui.txns.Messenger
import com.hisaabkitaab.ui.txns.SearchScreen
import com.hisaabkitaab.ui.txns.TxnDetailScreen
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import com.hisaabkitaab.settings.AppSettings
import com.hisaabkitaab.settings.ThemeChoice
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.nav.NavState
import com.hisaabkitaab.ui.nav.Route
import com.hisaabkitaab.ui.nav.Tab
import com.hisaabkitaab.ui.screens.AddSheet
import com.hisaabkitaab.ui.screens.AppearanceScreen
import com.hisaabkitaab.ui.screens.DesignPreviewScreen
import com.hisaabkitaab.backup.DataCare
import com.hisaabkitaab.home.HomeData
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.NumberStyle
import com.hisaabkitaab.ui.care.BackupScreen
import com.hisaabkitaab.ui.care.DeleteEverythingScreen
import com.hisaabkitaab.ui.care.RestoreScreen
import com.hisaabkitaab.ui.home.HomeEditScreen
import com.hisaabkitaab.ui.home.HomeScreen
import com.hisaabkitaab.ui.screens.CalendarSettingsScreen
import com.hisaabkitaab.ui.lock.AppLockScreen
import com.hisaabkitaab.ui.lock.PrivateShownBar
import com.hisaabkitaab.ui.screens.MoreScreen
import com.hisaabkitaab.manage.ManageData
import com.hisaabkitaab.ui.manage.AccountEditScreen
import com.hisaabkitaab.ui.manage.AccountScreen
import com.hisaabkitaab.ui.manage.AccountsScreen
import com.hisaabkitaab.ui.manage.CategoriesScreen
import com.hisaabkitaab.ui.manage.CategoryScreen
import com.hisaabkitaab.ui.manage.MoveSomeScreen
import com.hisaabkitaab.ui.manage.PeopleScreen
import com.hisaabkitaab.ui.manage.PersonEditScreen
import com.hisaabkitaab.ui.manage.PersonScreen
import com.hisaabkitaab.ui.manage.TagScreen
import com.hisaabkitaab.ui.manage.TxnsOfScreen
import com.hisaabkitaab.ui.screens.TransactionsScreen
import com.hisaabkitaab.ui.theme.HkTheme

private data class TabItem(val tab: Tab, val label: String, val icon: ImageVector)

private val TABS = listOf(
    TabItem(Tab.HOME, "Home", HkIcons.Home),
    TabItem(Tab.TRANSACTIONS, "Transactions", HkIcons.List),
    TabItem(Tab.PEOPLE, "People", HkIcons.People),
    TabItem(Tab.MORE, "More", HkIcons.More),
)

/** Tabs whose root screen shows the Add button. More is for settings, so it has none. */
private val TABS_WITH_ADD = setOf(Tab.HOME, Tab.TRANSACTIONS, Tab.PEOPLE)

private val navSaver = Saver<NavState, String>(save = { it.encode() }, restore = { NavState.decode(it) })

/**
 * The app's frame: bottom bar, the Add button, and the screen of the current tab. Each tab keeps
 * its own back stack and each screen keeps its scroll and inputs while you are elsewhere.
 */
@Composable
fun AppShell(
    settings: AppSettings,
    onThemeChange: (ThemeChoice) -> Unit,
    versionName: String,
    showDesignPreview: Boolean,
    entryData: EntryData? = null,
    txnData: TxnData? = null,
    manageData: ManageData? = null,
    homeData: HomeData? = null,
    dataCare: DataCare? = null,
    onNumberStyleChange: (NumberStyle) -> Unit = {},
    onCalendarChange: (CalendarPrefs) -> Unit = {},
) {
    var nav by rememberSaveable(stateSaver = navSaver) { mutableStateOf(NavState()) }
    // Why the add and edit sheet is open ("new", "edit:12"...), or null when it is closed.
    var entryCode by rememberSaveable { mutableStateOf<String?>(null) }
    val screenStates = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // One message at a time: a newer one replaces what is showing. Undo runs the given action.
    val messenger = remember(snackbar, scope) {
        Messenger { message, undo ->
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                val result = snackbar.showSnackbar(
                    message = message,
                    actionLabel = if (undo != null) "Undo" else null,
                    duration = if (undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed && undo != null) {
                    try {
                        undo()
                    } catch (e: Exception) {
                        snackbar.showSnackbar(e.message ?: "Could not undo")
                    }
                }
            }
        }
    }

    fun go(next: NavState) {
        // Forget the saved state of screens that left every back stack.
        val keep = next.entryKeys()
        nav.entryKeys().filter { it !in keep }.forEach(screenStates::removeState)
        nav = next
    }

    BackHandler(enabled = nav.back() != null) { nav.back()?.let(::go) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (nav.atTabRoot) {
                NavigationBar(containerColor = HkTheme.colors.navBar) {
                    TABS.forEach { item ->
                        val selected = nav.tab == item.tab
                        NavigationBarItem(
                            selected = selected,
                            onClick = { go(nav.selectTab(item.tab)) },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = {
                                Text(item.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (nav.atTabRoot && nav.tab in TABS_WITH_ADD) {
                // A plain FAB with our own row, so "Add" is part of the button's merged label.
                // (M3's extended FAB left its label out of the merged node on both test phones.)
                FloatingActionButton(
                    onClick = { entryCode = EntryRequest.New.code },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.heightIn(min = 56.dp),
                ) {
                    Row(
                        Modifier.padding(start = 16.dp, end = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(HkIcons.Add, contentDescription = null)
                        Text("Add", fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
    ) { padding ->
        CompositionLocalProvider(LocalMessenger provides messenger) {
        Column(Modifier.fillMaxSize().padding(padding)) {
        PrivateShownBar()
        Box(Modifier.fillMaxSize()) {
            val entryKey = nav.currentEntryKey()
            AnimatedContent(
                targetState = entryKey to nav.current,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                contentKey = { it.first },
                label = "screen",
            ) { (key, route) ->
                screenStates.SaveableStateProvider(key) {
                    Screen(
                        route = route,
                        settings = settings,
                        onOpen = { go(nav.push(it)) },
                        onBack = { nav.back()?.let(::go) },
                        onThemeChange = onThemeChange,
                        versionName = versionName,
                        showDesignPreview = showDesignPreview,
                        txnData = txnData,
                        manageData = manageData,
                        onEntry = { entryCode = it.code },
                        homeData = homeData,
                        dataCare = dataCare,
                        onNumberStyleChange = onNumberStyleChange,
                        onCalendarChange = onCalendarChange,
                        // A restore or undo replaced all data: screens elsewhere may show things
                        // that are gone, so every other tab starts again from its root.
                        onDataReplaced = { go(NavState(tab = nav.tab, stacks = NavState().stacks + (nav.tab to nav.stack))) },
                        onDeletedEverything = {
                            go(NavState())
                            messenger.show("Everything was deleted", null)
                        },
                    )
                }
            }
        }
        }
        }
    }

    val request = EntryRequest.decode(entryCode)
    if (request != null) {
        key(entryCode) {
            AddSheet(
                onDismiss = { entryCode = null },
                request = request,
                data = entryData,
                onSaved = { id, isNew ->
                    entryCode = null
                    messenger.show(if (isNew) "Saved" else "Changes saved") { entryData?.undoLast(id) }
                },
            )
        }
    }
}

@Composable
private fun Screen(
    route: Route,
    settings: AppSettings,
    onOpen: (Route) -> Unit,
    onBack: () -> Unit,
    onThemeChange: (ThemeChoice) -> Unit,
    versionName: String,
    showDesignPreview: Boolean,
    txnData: TxnData?,
    manageData: ManageData?,
    onEntry: (EntryRequest) -> Unit,
    homeData: HomeData?,
    dataCare: DataCare?,
    onNumberStyleChange: (NumberStyle) -> Unit,
    onCalendarChange: (CalendarPrefs) -> Unit,
    onDataReplaced: () -> Unit,
    onDeletedEverything: () -> Unit,
) {
    val openTxn: (Long) -> Unit = { onOpen(Route.TxnDetail(it)) }
    when (route) {
        is Route.Root -> when (route.tab) {
            Tab.HOME -> HomeScreen(settings.calendar, onOpen, homeData)
            Tab.TRANSACTIONS -> TransactionsScreen(onOpen, txnData, settings.calendar)
            Tab.PEOPLE -> PeopleScreen(manageData, onOpen)
            Tab.MORE -> MoreScreen(onOpen, versionName, showDesignPreview)
        }
        Route.Appearance -> AppearanceScreen(settings.theme, onThemeChange, onBack)
        Route.DesignPreview -> DesignPreviewScreen(onBack)
        Route.HomeEdit -> HomeEditScreen(homeData, onBack)
        Route.CalendarSettings -> CalendarSettingsScreen(settings, onNumberStyleChange, onCalendarChange, onBack)
        Route.Backup -> BackupScreen(dataCare, onBack)
        Route.Restore -> RestoreScreen(dataCare, onBack, onReplaced = onDataReplaced)
        Route.DeleteEverything -> DeleteEverythingScreen(dataCare, onBack, onOpen, onDeleted = onDeletedEverything)
        Route.AppLock -> AppLockScreen(onBack)
        Route.Search -> SearchScreen(txnData, settings.calendar, onBack, onOpenTxn = { onOpen(Route.TxnDetail(it)) })
        Route.Bin -> BinScreen(txnData, onBack, onOpenTxn = { onOpen(Route.TxnDetail(it)) })
        Route.Accounts -> AccountsScreen(manageData, onBack, onOpen)
        is Route.Account -> AccountScreen(route.id, manageData, onBack, onOpen)
        is Route.AccountEdit -> AccountEditScreen(route.id, manageData, onBack)
        Route.Categories -> CategoriesScreen(manageData, onBack, onOpen, settings.calendar)
        is Route.Category -> CategoryScreen(route.id, manageData, onBack, onOpen, settings.calendar)
        is Route.TagPage -> TagScreen(route.id, manageData, onBack, onOpen)
        is Route.Person -> PersonScreen(route.id, manageData, onBack, onOpen, onPayBack = { onEntry(EntryRequest.PayBack(it)) })
        is Route.PersonEdit -> PersonEditScreen(route.id, manageData, onBack)
        is Route.MoveSome -> MoveSomeScreen(route.tag, route.id, manageData, onBack)
        is Route.TxnsOf -> TxnsOfScreen(route.tag, route.id, txnData, settings.calendar, onBack, openTxn)
        is Route.TxnDetail -> TxnDetailScreen(
            txnId = route.txnId,
            data = txnData,
            onBack = onBack,
            actions = DetailActions(
                onEdit = { onEntry(EntryRequest.Edit(it)) },
                onCopy = { onEntry(EntryRequest.CopyOf(it)) },
                onRefund = { onEntry(EntryRequest.RefundOf(it)) },
                onOpenTxn = { onOpen(Route.TxnDetail(it)) },
            ),
        )
    }
}

/** A key per screen in every stack ("more/1/appearance"), for its saved state. */
private fun NavState.entryKeys(): Set<String> =
    stacks.flatMap { (tab, stack) -> stack.mapIndexed { i, r -> "${tab.code}/$i/${r.key}" } }.toSet()

private fun NavState.currentEntryKey(): String = "${tab.code}/${stack.lastIndex}/${current.key}"
