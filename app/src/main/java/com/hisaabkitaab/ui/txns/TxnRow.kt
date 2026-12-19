package com.hisaabkitaab.ui.txns

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.money.AmountSpeech
import com.hisaabkitaab.txns.DayGroup
import com.hisaabkitaab.txns.RowTile
import com.hisaabkitaab.txns.TxnListItem
import com.hisaabkitaab.ui.components.AmountText
import com.hisaabkitaab.ui.components.BucketTile
import com.hisaabkitaab.ui.components.PersonAvatar
import com.hisaabkitaab.ui.components.rowAmountStyle
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.theme.HkTheme
import com.hisaabkitaab.ui.theme.LocalAmountFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY_HEADER = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)
private val DAY_HEADER_YEAR = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)

/** "Today, 18 Dec", "Yesterday, 17 Dec", "Tue, 16 Dec", or with the year when it is not this year. */
fun dayHeader(date: LocalDate, today: LocalDate): String {
    val short = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH).format(date)
    return when {
        date == today -> "Today, $short"
        date == today.minusDays(1) -> "Yesterday, $short"
        date.year == today.year -> DAY_HEADER.format(date)
        else -> DAY_HEADER_YEAR.format(date)
    }
}

/** A day's heading in the list, with what was spent that day on the right (when anything was). */
@Composable
fun DayHeader(group: DayGroup, today: LocalDate, modifier: Modifier = Modifier) {
    val title = dayHeader(group.date, today)
    val spent = group.spent
    val spoken = if (spent > 0) "$title, spent ${AmountSpeech.spoken(spent)}" else title
    Row(
        modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp, start = 4.dp, end = 4.dp)
            .semantics(mergeDescendants = true) { heading(); contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (spent > 0) {
            Text(
                LocalAmountFormat.current.format(spent),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun RowTileView(tile: RowTile, modifier: Modifier = Modifier) {
    when (tile) {
        is RowTile.Bucket -> BucketTile(tile.icon, tile.colour, tile.seed, modifier)
        is RowTile.Person -> PersonAvatar(tile.name, tile.seed, modifier)
    }
}

/**
 * One transaction in a list. Tap opens it; long press starts choosing several. While choosing,
 * a tap adds or removes it, and a tick replaces its tile.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun TxnRow(
    item: TxnListItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    selecting: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    trailingNote: String? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    val back = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background
    Row(
        modifier.fillMaxWidth()
            .background(back, shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = if (onLongClick != null) "Choose several" else null,
                role = if (selecting) Role.Checkbox else Role.Button,
            )
            .semantics(mergeDescendants = true) {
                if (selecting) this.selected = selected
            }
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (selecting && selected) {
            Box(
                Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(HkIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
            }
        } else {
            RowTileView(item.tile)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(item.summary.headline, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val detail = listOfNotNull(item.detailLine.ifEmpty { null }, trailingNote).joinToString(" · ")
            if (detail.isNotEmpty()) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (item.people.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item.people.forEach { NameChip(it) }
                }
            }
        }
        AmountText(
            item.summary.size,
            style = rowAmountStyle(),
            plusSign = item.isIncoming,
            color = if (item.isIncoming) HkTheme.colors.owedToYou else androidx.compose.ui.graphics.Color.Unspecified,
        )
    }
}

/** A small rounded name, for people on a row. */
@Composable
fun NameChip(name: String) {
    Text(
        name,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(11.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}
