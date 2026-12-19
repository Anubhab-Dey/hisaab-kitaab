package com.hisaabkitaab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.hisaabkitaab.txns.TxnData
import com.hisaabkitaab.txns.TxnFilter
import com.hisaabkitaab.ui.txns.TxnBrowser
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.PeriodKind
import com.hisaabkitaab.money.Periods
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.MenuRow
import com.hisaabkitaab.ui.components.SectionHeader
import com.hisaabkitaab.ui.components.TabTopBar
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.nav.LaterFeature
import com.hisaabkitaab.ui.nav.Route
import com.hisaabkitaab.ui.theme.HkTheme
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Room left under the content of a tab for the floating Add button. */
private val FAB_CLEARANCE = 88.dp

@Composable
private fun SearchAction(onOpen: (Route) -> Unit) {
    IconButton(onClick = { onOpen(Route.Search) }) {
        Icon(HkIcons.Search, contentDescription = "Search")
    }
}

/** Home. Its cards (this month, accounts, people, layout) arrive in thread 8. */
@Composable
fun HomeScreen(calendar: CalendarPrefs, onOpen: (Route) -> Unit, today: LocalDate = LocalDate.now()) {
    val monthName = remember(calendar, today) {
        Periods.containing(today, PeriodKind.MONTH, calendar).start.month
            .getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    }
    Column(Modifier.fillMaxSize()) {
        TabTopBar("Hisaab Kitaab", actions = { SearchAction(onOpen) })
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = FAB_CLEARANCE),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            HkCard(
                container = MaterialTheme.colorScheme.primaryContainer,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Text(
                    "$monthName so far",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    "Nothing recorded yet",
                    style = MaterialTheme.typography.headlineSmall,
                    color = HkTheme.colors.heroText,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    "Tap Add to note what you spend or receive. Only the amount is needed; the rest can wait.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/**
 * Transactions: grouped by day with what was spent each day, quick filters on top, search, and
 * long press to change several at once. Each row opens its detail.
 */
@Composable
fun TransactionsScreen(
    onOpen: (Route) -> Unit,
    data: TxnData? = null,
    calendar: CalendarPrefs = CalendarPrefs(),
    today: LocalDate = LocalDate.now(),
) {
    var filterText by rememberSaveable { mutableStateOf("") }
    TxnBrowser(
        data = data,
        filter = TxnFilter.decode(filterText),
        onFilterChange = { filterText = it.encode() },
        calendar = calendar,
        onOpenTxn = { onOpen(Route.TxnDetail(it)) },
        today = today,
        topBar = {
            TabTopBar("Transactions", actions = {
                SearchAction(onOpen)
                IconButton(onClick = { onOpen(Route.Bin) }) { Icon(HkIcons.Bin, contentDescription = "Bin") }
            })
        },
        whenEmpty = {
            EmptyState(
                icon = HkIcons.List,
                title = "No transactions yet",
                body = "Everything you add shows up here, newest first, grouped by day.",
            )
        },
    )
}

@Composable
fun PeopleScreen() {
    Column(Modifier.fillMaxSize()) {
        TabTopBar("People")
        EmptyState(
            icon = HkIcons.People,
            title = "No one here yet",
            body = "Add someone to a transaction, like a friend you shared a bill with, and they show up here with what is between you.",
        )
    }
}

@Composable
fun MoreScreen(
    onOpen: (Route) -> Unit,
    versionName: String,
    showDesignPreview: Boolean,
) {
    Column(Modifier.fillMaxSize()) {
        TabTopBar("More")
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            MenuSection("Make it yours") {
                MenuRow(HkIcons.Card, "Accounts", "Bank, cash, cards, wallets") { onOpen(Route.Later(LaterFeature.ACCOUNTS)) }
                MenuRow(HkIcons.Tag, "Categories and tags", "Yours to name, merge, hide") { onOpen(Route.Later(LaterFeature.CATEGORIES)) }
            }
            MenuSection("Your data") {
                MenuRow(HkIcons.Backup, "Back up to a file", "Everything, settings too") { onOpen(Route.Later(LaterFeature.BACKUP)) }
                MenuRow(HkIcons.Restore, "Restore from a file", "Brings back exactly what you had") { onOpen(Route.Later(LaterFeature.RESTORE)) }
                MenuRow(HkIcons.Bin, "Bin", "Deleted transactions, kept for 30 days") { onOpen(Route.Bin) }
            }
            MenuSection("Settings") {
                MenuRow(HkIcons.Appearance, "Appearance", "Dark, light or follow the phone") { onOpen(Route.Appearance) }
                MenuRow(HkIcons.Calendar, "Your calendar and number style", "Week, month and year start; 1,00,000 or 100,000") {
                    onOpen(Route.Later(LaterFeature.CALENDAR))
                }
                MenuRow(HkIcons.Lock, "App lock", "PIN or fingerprint") { onOpen(Route.Later(LaterFeature.APP_LOCK)) }
                if (showDesignPreview) {
                    MenuRow(HkIcons.Palette, "Design preview", "Every shared piece, for checking the look") { onOpen(Route.DesignPreview) }
                }
            }
            HkCard(
                container = MaterialTheme.colorScheme.primaryContainer,
                contentPadding = PaddingValues(16.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    Icon(HkIcons.Bell, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Quiet by default", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Works fully offline. No account, no ads, no streaks. It only reminds you about things you turned reminders on for.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Text(
                "Hisaab Kitaab $versionName",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun MenuSection(title: String, rows: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionHeader(title)
        HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { rows() }
    }
}
