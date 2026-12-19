package com.hisaabkitaab.ui.entry

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.entry.EntryChoices
import com.hisaabkitaab.entry.EntryForm
import com.hisaabkitaab.entry.EntryMode
import com.hisaabkitaab.entry.Part
import com.hisaabkitaab.entry.Side
import com.hisaabkitaab.entry.SideAmounts
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.theme.HkTheme
import com.hisaabkitaab.ui.theme.LocalAmountFormat

/** What a side is called in the split editor ("Paid with", "For"...). */
fun sideLabel(mode: EntryMode, refund: Boolean, side: Side): String = when (mode) {
    EntryMode.SPENT -> if (side == Side.FROM) "Paid with" else "For"
    EntryMode.RECEIVED -> when {
        side == Side.TO -> "Into"
        refund -> "Refund for"
        else -> "From"
    }
    EntryMode.TRANSFER -> if (side == Side.FROM) "From" else "To"
}

/** What a side's single picker is called when nothing is split. */
fun fieldLabel(mode: EntryMode, refund: Boolean, side: Side): String = when (mode) {
    EntryMode.SPENT -> if (side == Side.FROM) "Paid with" else "Category"
    EntryMode.RECEIVED -> when {
        side == Side.TO -> "Into"
        refund -> "Category refunded"
        else -> "Income category"
    }
    EntryMode.TRANSFER -> if (side == Side.FROM) "From" else "To"
}

/** The line under a person's name that says which way the money now stands. */
fun personNote(mode: EntryMode, side: Side): String? = when {
    mode == EntryMode.SPENT && side == Side.TO -> "Their share · owes you"
    mode == EntryMode.SPENT && side == Side.FROM -> "Paid for you · you owe"
    else -> null
}

/**
 * One side's picker when nothing is split, drawn as in the sample Add sheet: a small label over
 * an outlined box with the tile, the name and a chevron. One TalkBack stop: "Category, Food".
 */
@Composable
fun FieldBox(
    label: String,
    choices: EntryChoices,
    bucketId: Long?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val choice = bucketId?.let { choices[it] }
    val name = bucketId?.let { choices.label(it) }
    Column(
        modifier
            .clickable(onClickLabel = "Choose") { onClick() }
            .semantics(mergeDescendants = true) { contentDescription = "$label, ${name ?: "not chosen"}" },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.heightIn(min = 52.dp).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (choice != null) BucketLeading(choice, size = 28.dp)
                Text(
                    name ?: "Choose",
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (name == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(HkIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** What the split editor asks the sheet to do. */
interface PartsActions {
    fun pickBucket(side: Side, index: Int)
    fun editAmount(side: Side, index: Int)
    fun editDetails(side: Side, index: Int)
    fun addPart(side: Side, kinds: Set<ChoiceKind>)
    fun splitEqually(side: Side)
}

/**
 * The split editor: every part of both sides with its amount. Parts without a typed amount share
 * what is left equally, shown as "share". Each side says plainly when its parts do not add up.
 */
@Composable
fun PartsEditor(form: EntryForm, choices: EntryChoices, actions: PartsActions) {
    val money = LocalAmountFormat.current
    HkCard(
        modifier = Modifier.testTag("parts"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (side in Side.entries) {
                val parts = form.parts(side)
                val shares = form.amounts(side)
                val amounts = (shares as? SideAmounts.Shared)?.amounts
                Text(
                    sideLabel(form.mode, form.refund, side),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = if (side == Side.TO) 10.dp else 0.dp).semantics { heading() },
                )
                parts.forEachIndexed { i, part ->
                    PartRow(form, choices, side, i, part, amounts?.getOrNull(i), actions)
                }
                val problem = (shares as? SideAmounts.Problem)?.problem
                if (problem != null && form.total != null) {
                    Text(
                        problem.message(form.mode, form.refund) { money.format(it) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = HkTheme.colors.youOwe,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                AddPartButtons(form, side, actions)
            }
        }
    }
}

@Composable
private fun PartRow(
    form: EntryForm,
    choices: EntryChoices,
    side: Side,
    index: Int,
    part: Part,
    amount: Long?,
    actions: PartsActions,
) {
    val choice = part.bucketId?.let { choices[it] }
    val name = part.bucketId?.let { choices.label(it) }
    val subtitle = listOfNotNull(
        if (choice?.kind == ChoiceKind.PERSON) personNote(form.mode, side) else null,
        part.note?.takeIf { it.isNotBlank() },
        part.tagIds.mapNotNull { choices.tag(it)?.name }.takeIf { it.isNotEmpty() }?.joinToString(", ", prefix = "#"),
    ).joinToString(" · ").ifEmpty { null }
    Row(verticalAlignment = Alignment.CenterVertically) {
        ListRow(
            title = name ?: "Choose",
            subtitle = subtitle,
            leading = { BucketLeading(choice, size = 36.dp) },
            onClick = { actions.pickBucket(side, index) },
            modifier = Modifier.weight(1f),
        )
        Row(
            Modifier.heightIn(min = 48.dp).clickable(onClickLabel = "Change amount") { actions.editAmount(side, index) }
                .padding(horizontal = 6.dp)
                .semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PartAmountLabel(typed = part.amountText.isNotBlank(), amount = amount)
        }
        IconButton(onClick = { actions.editDetails(side, index) }) {
            Icon(HkIcons.More, contentDescription = "More for ${name ?: "this part"}")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddPartButtons(form: EntryForm, side: Side, actions: PartsActions) {
    val allowed = form.allowed(side)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val categoryKinds = allowed - setOf(ChoiceKind.ACCOUNT, ChoiceKind.PERSON)
        if (categoryKinds.isNotEmpty()) {
            TextButton(onClick = { actions.addPart(side, categoryKinds) }) { Text("+ Category") }
        }
        if (ChoiceKind.ACCOUNT in allowed) {
            TextButton(onClick = { actions.addPart(side, allowed) }) { Text("+ Account or person") }
        } else if (ChoiceKind.PERSON in allowed) {
            TextButton(onClick = { actions.addPart(side, setOf(ChoiceKind.PERSON)) }) { Text("+ Person") }
        }
        if (form.parts(side).size > 1) {
            TextButton(onClick = { actions.splitEqually(side) }) { Text("Split equally") }
        }
    }
}

/** A part's note and tags, and removing it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PartDetailsSheet(
    title: String,
    part: Part,
    choices: EntryChoices,
    canRemove: Boolean,
    onChange: (Part) -> Unit,
    onAddTag: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var note by rememberSaveable { mutableStateOf(part.note.orEmpty()) }
    ModalBottomSheet(onDismissRequest = { onChange(part.copy(note = note)); onDismiss() }, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note for this part") },
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Tags on this part", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val shown = (choices.pickableTags().map { it.id } + part.tagIds).distinct()
                shown.forEach { id ->
                    val on = id in part.tagIds
                    FilterChip(
                        selected = on,
                        onClick = { onChange(part.copy(note = note, tagIds = if (on) part.tagIds - id else part.tagIds + id)) },
                        label = { Text(choices.tag(id)?.name ?: "Tag") },
                    )
                }
                TextButton(onClick = { onChange(part.copy(note = note)); onAddTag() }) { Text("+ New tag") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (canRemove) {
                    OutlinedButton(onClick = onRemove, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Remove this part") }
                }
                Button(
                    onClick = { onChange(part.copy(note = note)); onDismiss() },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Done") }
            }
        }
    }
}
