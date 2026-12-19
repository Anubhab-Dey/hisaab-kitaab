package com.hisaabkitaab.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.home.HomeCardKind
import com.hisaabkitaab.home.HomeData
import com.hisaabkitaab.home.HomeLayout
import com.hisaabkitaab.home.HomeOverview
import com.hisaabkitaab.home.MonthSummary
import com.hisaabkitaab.manage.AccountItem
import com.hisaabkitaab.manage.PersonItem
import com.hisaabkitaab.manage.Standing
import com.hisaabkitaab.money.AmountSpeech
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.PeriodKind
import com.hisaabkitaab.money.Periods
import com.hisaabkitaab.ui.components.AmountText
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.components.PersonAvatar
import com.hisaabkitaab.ui.components.SectionHeader
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.components.TabTopBar
import com.hisaabkitaab.ui.components.rowAmountStyle
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.lock.PrivateToggleButton
import com.hisaabkitaab.ui.manage.AccountTile
import com.hisaabkitaab.ui.manage.toneOf
import com.hisaabkitaab.ui.nav.Route
import com.hisaabkitaab.ui.nav.Tab
import com.hisaabkitaab.ui.theme.HkTheme
import com.hisaabkitaab.ui.theme.TilePalette
import com.hisaabkitaab.ui.txns.LocalMessenger
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Room left under the content of a tab for the floating Add button. */
private val FAB_CLEARANCE = 88.dp

private fun monthName(today: LocalDate, calendar: CalendarPrefs): String =
    Periods.containing(today, PeriodKind.MONTH, calendar).start.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

/**
 * Home: the cards the user chose, in their order (this month, accounts, people). Quiet: facts
 * only, no alerts, nothing coloured as bad. The pencil opens Customise Home.
 */
@Composable
fun HomeScreen(
    calendar: CalendarPrefs,
    onOpen: (Route) -> Unit,
    data: HomeData? = null,
    today: LocalDate = LocalDate.now(),
) {
    val flow = remember(data, today, calendar) { data?.overview(today, calendar) }
    val overview = flow?.collectAsState(initial = null)?.value
    Column(Modifier.fillMaxSize()) {
        TabTopBar("Hisaab Kitaab", actions = {
            PrivateToggleButton()
            if (data != null) {
                IconButton(onClick = { onOpen(Route.HomeEdit) }) { Icon(HkIcons.Edit, contentDescription = "Customise Home") }
            }
            IconButton(onClick = { onOpen(Route.Search) }) { Icon(HkIcons.Search, contentDescription = "Search") }
        })
        if (data != null && overview == null) return@Column // still reading; a moment at most
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = FAB_CLEARANCE),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when {
                overview == null || overview.isBrandNew -> WelcomeCard(monthName(today, calendar), onOpen, canSetUp = data != null)
                overview.layout.shown.isEmpty() -> NothingShownCard(onOpen)
                else -> overview.layout.shown.forEach { kind ->
                    when (kind) {
                        HomeCardKind.THIS_MONTH -> MonthCard(overview.month, monthName(today, calendar), onOpen)
                        HomeCardKind.ACCOUNTS -> AccountsCard(overview, onOpen)
                        HomeCardKind.PEOPLE -> PeopleCard(overview, onOpen)
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeCard(monthName: String, onOpen: (Route) -> Unit, canSetUp: Boolean) {
    HkCard(container = MaterialTheme.colorScheme.primaryContainer, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp)) {
        Text(
            "$monthName so far",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.semantics { heading() },
        )
        Text("Nothing recorded yet", style = MaterialTheme.typography.headlineSmall, color = HkTheme.colors.heroText, modifier = Modifier.padding(top = 8.dp))
        Text(
            "Tap Add to note what you spend or receive. Only the amount is needed; the rest can wait.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    if (canSetUp) {
        HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            ListRow(
                title = "Add your accounts",
                subtitle = "Bank, cash, cards and wallets, with what each holds today",
                leading = { Icon(HkIcons.Card, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp)) },
                trailing = { Icon(HkIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                onClick = { onOpen(Route.Accounts) },
            )
            ListRow(
                title = "Restore a backup",
                subtitle = "Coming from another phone? Bring everything back",
                leading = { Icon(HkIcons.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp)) },
                trailing = { Icon(HkIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                onClick = { onOpen(Route.Restore) },
            )
        }
    }
}

@Composable
private fun NothingShownCard(onOpen: (Route) -> Unit) {
    HkCard(contentPadding = PaddingValues(20.dp)) {
        Text("Home is empty", style = MaterialTheme.typography.titleMedium)
        Text(
            "Every card is switched off. Choose which ones to show, and in what order.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        Button(onClick = { onOpen(Route.HomeEdit) }) { Text("Customise Home") }
    }
}

// --- This month -----------------------------------------------------------------------------

@Composable
private fun MonthCard(month: MonthSummary, monthName: String, onOpen: (Route) -> Unit) {
    val onHero = MaterialTheme.colorScheme.onPrimaryContainer
    HkCard(
        container = MaterialTheme.colorScheme.primaryContainer,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        modifier = Modifier.clickable(onClickLabel = "See categories") { onOpen(Route.Categories) },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$monthName so far", style = MaterialTheme.typography.bodyMedium, color = onHero, modifier = Modifier.weight(1f).semantics { heading() })
            if (month.cameIn != 0L) {
                Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                    AmountText(month.cameIn, style = MaterialTheme.typography.bodyMedium, color = onHero)
                    Text(" came in", style = MaterialTheme.typography.bodyMedium, color = onHero)
                }
            }
        }
        Row(Modifier.padding(top = 6.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom) {
            AmountText(
                month.spent,
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = HkTheme.colors.heroText,
            )
            Text(" spent", style = MaterialTheme.typography.bodyMedium, color = onHero, modifier = Modifier.padding(bottom = 6.dp))
        }
        if (month.parts.isNotEmpty()) {
            Ribbon(month, Modifier.padding(top = 12.dp))
        } else if (month.spent == 0L) {
            Text("Nothing spent yet this month.", style = MaterialTheme.typography.bodyMedium, color = onHero, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** The month's spending by top-level category, as bands sized by share, with a legend. */
@Composable
private fun Ribbon(month: MonthSummary, modifier: Modifier = Modifier) {
    val dark = HkTheme.colors.isDark
    val other = MaterialTheme.colorScheme.outline
    val colours = month.parts.map { p ->
        if (p.isOther) other else Color(TilePalette.resolve(p.colour, p.id ?: 0L, dark).content)
    }
    val total = month.ribbonTotal.coerceAtLeast(1L)
    val spoken = month.parts.joinToString(", ") { p ->
        "${p.name} ${AmountSpeech.spoken(p.amount)}, ${percent(p.amount, total)} percent"
    }
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(10.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            month.parts.forEachIndexed { i, p ->
                // Very small shares still get a sliver, so every legend entry has its band.
                Box(Modifier.weight(maxOf(p.amount.toFloat() / total, 0.02f)).fillMaxSize().background(colours[i], RoundedCornerShape(5.dp)))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            month.parts.forEachIndexed { i, p ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(8.dp).background(colours[i], CircleShape))
                    Text(p.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
    }
}

private fun percent(part: Long, total: Long): Long = Math.round(part * 100.0 / total)

// --- Accounts -------------------------------------------------------------------------------

@Composable
private fun AccountsCard(o: HomeOverview, onOpen: (Route) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Accounts", trailing = {
            if (o.accountList.isNotEmpty()) TextButton(onClick = { onOpen(Route.Accounts) }) { Text("See all") }
        })
        if (o.accountList.isEmpty()) {
            HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                ListRow(
                    title = "Add your accounts",
                    subtitle = "Bank, cash, cards and wallets, with what each holds today",
                    leading = { Icon(HkIcons.Card, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp)) },
                    onClick = { onOpen(Route.AccountEdit(null)) },
                )
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            o.accountList.forEach { AccountChip(it) { onOpen(Route.Account(it.id)) } }
        }
        if (o.accountList.size > 1) {
            Row(Modifier.padding(horizontal = 4.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Text("Net worth ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AmountText(o.accounts.netWorth, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
            }
        }
    }
}

@Composable
private fun AccountChip(item: AccountItem, onClick: () -> Unit) {
    HkCard(
        modifier = Modifier.width(156.dp).clickable(onClick = onClick),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AccountTile(item, size = 30.dp)
                Text(
                    item.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AmountText(item.balance, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }
    }
}

// --- People ---------------------------------------------------------------------------------

@Composable
private fun PeopleCard(o: HomeOverview, onOpen: (Route) -> Unit) {
    val open = o.openPeople
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Between you and others", trailing = {
            if (!o.people.isEmpty) TextButton(onClick = { onOpen(Route.Root(Tab.PEOPLE)) }) { Text("See all") }
        })
        HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            if (open.isEmpty()) {
                ListRow(
                    title = "All settled",
                    subtitle = if (o.people.isEmpty) "When you share a bill with someone, it shows here" else "Nothing is owed either way",
                    leading = { Icon(HkIcons.People, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp)) },
                )
            } else {
                open.take(HomeOverview.PEOPLE_ON_HOME).forEach { PersonLine(it) { onOpen(Route.Person(it.id)) } }
                if (open.size > HomeOverview.PEOPLE_ON_HOME) {
                    TextButton(onClick = { onOpen(Route.Root(Tab.PEOPLE)) }) {
                        Text("${open.size - HomeOverview.PEOPLE_ON_HOME} more")
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonLine(item: PersonItem, onClick: () -> Unit) {
    ListRow(
        title = item.name,
        leading = { PersonAvatar(item.name, item.id) },
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                AmountText(kotlin.math.abs(item.balance), style = rowAmountStyle(), tone = toneOf(item.standing))
                Text(
                    if (item.standing == Standing.OWES_YOU) "owes you" else "you owe",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        onClick = onClick,
    )
}

// --- Customise Home -------------------------------------------------------------------------

/**
 * Customise Home: switch each card on or off and move it up or down. Each change is saved at
 * once to the database, so it is part of every backup. Up and down buttons rather than
 * dragging, so it works the same with TalkBack and switch access.
 */
@Composable
fun HomeEditScreen(data: HomeData?, onBack: () -> Unit) {
    val flow = remember(data) { data?.layout() }
    val layout = flow?.collectAsState(initial = null)?.value
    val scope = rememberCoroutineScope()
    val messenger = LocalMessenger.current
    fun save(next: HomeLayout) {
        val d = data ?: return
        scope.launch {
            try {
                d.saveLayout(next)
            } catch (e: Exception) {
                messenger.show(e.message ?: "Could not save the layout", null)
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar("Customise Home", onBack)
        val l = layout ?: return@Column
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Choose what Home shows and in what order. Your layout is part of your backup, so a restore brings it back.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            HkCard(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                l.cards.forEach { (kind, on) ->
                    CardSettingRow(
                        kind = kind,
                        on = on,
                        canUp = l.canMove(kind, -1),
                        canDown = l.canMove(kind, 1),
                        onToggle = { save(l.setShown(kind, it)) },
                        onMove = { save(l.move(kind, it)) },
                    )
                }
            }
            Text(
                "More cards, like fixed costs every month and a mini calendar, arrive in later versions.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun CardSettingRow(
    kind: HomeCardKind,
    on: Boolean,
    canUp: Boolean,
    canDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column {
            IconButton(onClick = { onMove(-1) }, enabled = canUp, modifier = Modifier.size(40.dp)) {
                Icon(HkIcons.ChevronRight, contentDescription = "Move ${kind.title} up", modifier = Modifier.rotate(-90f))
            }
            IconButton(onClick = { onMove(1) }, enabled = canDown, modifier = Modifier.size(40.dp)) {
                Icon(HkIcons.ChevronRight, contentDescription = "Move ${kind.title} down", modifier = Modifier.rotate(90f))
            }
        }
        Row(
            Modifier.weight(1f).heightIn(min = 56.dp)
                .toggleable(value = on, role = Role.Switch, onValueChange = onToggle)
                .padding(start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f).widthIn(min = 0.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(kind.title, style = MaterialTheme.typography.bodyLarge)
                Text(kind.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = on, onCheckedChange = null)
        }
    }
}
