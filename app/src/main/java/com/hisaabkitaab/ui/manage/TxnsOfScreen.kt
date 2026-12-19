package com.hisaabkitaab.ui.manage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.txns.TxnData
import com.hisaabkitaab.txns.TxnFilter
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.txns.TxnBrowser
import com.hisaabkitaab.ui.txns.rememberChoices
import java.time.LocalDate

/** The filter that lists everything of one account, category or person, or with one tag. Pure. */
fun filterFor(tag: Boolean, id: Long, kind: ChoiceKind?): TxnFilter = when {
    tag -> TxnFilter(tags = setOf(id))
    kind == ChoiceKind.ACCOUNT -> TxnFilter(accounts = setOf(id))
    kind == ChoiceKind.PERSON -> TxnFilter(people = setOf(id))
    else -> TxnFilter(categories = setOf(id))
}

/**
 * Every transaction of one account, category or person, or with one tag: the Transactions list
 * with that filter set, so its other filters, search and choosing several all work here too.
 */
@Composable
fun TxnsOfScreen(
    tag: Boolean,
    id: Long,
    data: TxnData?,
    calendar: CalendarPrefs,
    onBack: () -> Unit,
    onOpenTxn: (Long) -> Unit,
    today: LocalDate = LocalDate.now(),
) {
    val choices = rememberChoices(data)
    var filterText by rememberSaveable { mutableStateOf<String?>(null) }
    val kind = choices[id]?.kind
    LaunchedEffect(choices) {
        if (filterText == null && (tag || kind != null)) filterText = filterFor(tag, id, kind).encode()
    }
    val title = if (tag) choices.tag(id)?.name else choices[id]?.let { choices.label(id) }
    val text = filterText
    if (text == null) {
        SubScreenTopBar(title ?: "Transactions", onBack)
        return
    }
    TxnBrowser(
        data = data,
        filter = TxnFilter.decode(text),
        onFilterChange = { filterText = it.encode() },
        calendar = calendar,
        onOpenTxn = onOpenTxn,
        today = today,
        topBar = { SubScreenTopBar(title ?: "Transactions", onBack) },
        whenEmpty = { EmptyState(HkIcons.List, "Nothing here yet", "Transactions show up here as you add them.") },
    )
}
