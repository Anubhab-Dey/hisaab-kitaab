package com.hisaabkitaab.ui.manage

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.entry.BucketChoice
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.entry.EntryChoices
import com.hisaabkitaab.manage.CATEGORY_ICON_KEYS
import com.hisaabkitaab.manage.CategoriesOverview
import com.hisaabkitaab.manage.CategoryNode
import com.hisaabkitaab.manage.CategoryTree
import com.hisaabkitaab.manage.ManageData
import com.hisaabkitaab.manage.TagItem
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.ui.components.AmountText
import com.hisaabkitaab.ui.components.BucketTile
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.components.MenuRow
import com.hisaabkitaab.ui.components.OptionPickerSheet
import com.hisaabkitaab.ui.components.PickerOption
import com.hisaabkitaab.ui.components.SectionHeader
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.components.rowAmountStyle
import com.hisaabkitaab.ui.entry.BucketLeading
import com.hisaabkitaab.ui.entry.ConfirmDialog
import com.hisaabkitaab.ui.entry.NameDialog
import com.hisaabkitaab.ui.icons.BucketIcons
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.nav.Route
import com.hisaabkitaab.ui.theme.HkTheme
import com.hisaabkitaab.ui.theme.TileHue
import com.hisaabkitaab.ui.txns.LocalMessenger
import com.hisaabkitaab.ui.txns.TxnRow
import com.hisaabkitaab.ui.txns.countWords
import com.hisaabkitaab.ui.txns.friendlyError
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Which list the Categories and tags screen shows. */
private enum class CatTab(val label: String) { SPENDING("Spending"), INCOME("Income"), TAGS("Tags") }

/** A new or changed category, as the edit sheet hands it back. */
private data class CategoryEdit(val name: String, val icon: String?, val colour: String?)

/**
 * More › Categories and tags: spending and income categories as an indented tree with what each
 * holds this month, and the tags. Each opens its own page to rename, change its look, move,
 * merge, split or archive.
 */
@Composable
fun CategoriesScreen(
    data: ManageData?,
    onBack: () -> Unit,
    onOpen: (Route) -> Unit,
    calendar: CalendarPrefs = CalendarPrefs(),
    today: LocalDate = LocalDate.now(),
) {
    val flow = remember(data, calendar, today) {
        data?.categories(today, calendar) ?: flowOf(CategoriesOverview(emptyList(), emptyList(), emptyList(), emptyList(), emptyList()))
    }
    val overview by flow.collectAsState(initial = null)
    var tab by rememberSaveable { mutableStateOf(CatTab.SPENDING) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val messenger = LocalMessenger.current

    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar("Categories and tags", onBack, actions = {
            if (data != null) {
                IconButton(onClick = { adding = true }) {
                    Icon(HkIcons.Add, contentDescription = if (tab == CatTab.TAGS) "Add tag" else "Add category")
                }
            }
        })
        Row(Modifier.padding(horizontal = 16.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CatTab.entries.forEach { t -> FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(t.label) }) }
        }
        val o = overview ?: return@Column
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = LIST_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (tab) {
                CatTab.SPENDING, CatTab.INCOME -> {
                    val nodes = if (tab == CatTab.SPENDING) o.spending else o.income
                    val kind = if (tab == CatTab.SPENDING) ChoiceKind.SPENDING else ChoiceKind.INCOME
                    if (nodes.isEmpty()) {
                        EmptyState(
                            HkIcons.Tag,
                            if (tab == CatTab.SPENDING) "No spending categories yet" else "No income categories yet",
                            "Add your own with the + button, or while recording a transaction. Sub-categories go inside any of them.",
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SectionHeader(if (tab == CatTab.SPENDING) "Spent this month" else "Received this month")
                            HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                                nodes.forEach { n -> CategoryRow(n) { onOpen(Route.Category(n.choice.id)) } }
                            }
                        }
                    }
                    val archived = o.archived.filter { it.choice.kind == kind }
                    ArchivedSection(archived.size) {
                        HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                            archived.forEach { n -> CategoryRow(n) { onOpen(Route.Category(n.choice.id)) } }
                        }
                    }
                }
                CatTab.TAGS -> {
                    if (o.tags.isEmpty()) {
                        EmptyState(HkIcons.Tag, "No tags yet", "Tags group things across categories, like a trip or a wedding. Add one with the + button, or while recording.")
                    } else {
                        HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                            o.tags.forEach { t -> TagRow(t) { onOpen(Route.TagPage(t.tag.id)) } }
                        }
                    }
                    ArchivedSection(o.archivedTags.size) {
                        HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                            o.archivedTags.forEach { t -> TagRow(t) { onOpen(Route.TagPage(t.tag.id)) } }
                        }
                    }
                }
            }
        }
    }
    if (adding && data != null) {
        if (tab == CatTab.TAGS) {
            NameDialog(
                title = "New tag", label = "Name", confirm = "Add",
                onConfirm = { name ->
                    adding = false
                    scope.launch {
                        try { data.createTag(name); messenger.show("Added the tag ${name.trim()}", null) }
                        catch (e: Exception) { messenger.show(friendlyError(e, EntryChoices.EMPTY), null) }
                    }
                },
                onDismiss = { adding = false },
            )
        } else {
            val direction = if (tab == CatTab.INCOME) CategoryDirection.INCOME else CategoryDirection.SPENDING
            CategoryEditSheet(
                title = if (direction == CategoryDirection.INCOME) "New income category" else "New spending category",
                initial = CategoryEdit("", null, null),
                seed = 0,
                confirm = "Add",
                onDismiss = { adding = false },
                onSave = { edit ->
                    data.createCategory(edit.name, direction, null, edit.icon, edit.colour)
                    messenger.show("Added ${edit.name.trim()}", null)
                },
            )
        }
    }
}

@Composable
private fun CategoryRow(node: CategoryNode, onClick: () -> Unit) {
    ListRow(
        title = node.choice.name,
        subtitle = if (node.children > 0) (if (node.children == 1) "1 sub-category" else "${node.children} sub-categories") else null,
        modifier = Modifier.padding(start = (node.depth * 20).dp),
        leading = { BucketTile(node.choice.icon, node.choice.colour, node.choice.id, size = if (node.depth == 0) 40.dp else 32.dp) },
        trailing = { if (node.monthTotal != 0L) AmountText(node.monthTotal, style = rowAmountStyle()) },
        onClick = onClick,
    )
}

@Composable
private fun TagRow(item: TagItem, onClick: () -> Unit) {
    ListRow(
        title = item.tag.name,
        subtitle = countWords(item.txnCount),
        leading = { BucketTile("tag", item.tag.colour, item.tag.id) },
        onClick = onClick,
    )
}

/**
 * The name, icon and colour of a category. Icons are a fixed set; colours are the app's calm
 * tints, or "Automatic" for a steady tint picked from the category itself.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CategoryEditSheet(
    title: String,
    initial: CategoryEdit,
    seed: Long,
    confirm: String,
    onDismiss: () -> Unit,
    onSave: suspend (CategoryEdit) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var icon by rememberSaveable { mutableStateOf(initial.icon) }
    var colour by rememberSaveable { mutableStateOf(initial.colour) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BucketTile(icon, colour, seed, size = 48.dp)
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            }
            OutlinedTextField(name, { name = it; problem = null }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            SectionHeader("Icon")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.selectableGroup()) {
                CATEGORY_ICON_KEYS.forEach { key ->
                    val selected = (icon ?: "tag") == key
                    Box(
                        Modifier.size(48.dp)
                            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else HkTheme.colors.cardBorder, RoundedCornerShape(12.dp))
                            .selectable(selected, role = Role.RadioButton) { icon = key }
                            .semantics { contentDescription = "Icon $key" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(BucketIcons.forKey(key), contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            SectionHeader("Colour")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.selectableGroup()) {
                ColourDot(null, "Automatic", colour == null, seed) { colour = null }
                TileHue.entries.forEach { hue ->
                    ColourDot(hue.code, hue.code.replaceFirstChar { it.uppercase() }, colour.equals(hue.code, ignoreCase = true), seed) { colour = hue.code }
                }
            }
            ProblemText(problem)
            Button(
                onClick = {
                    if (name.isBlank()) { problem = "Give it a name"; return@Button }
                    scope.launch {
                        try {
                            onSave(CategoryEdit(name, icon, colour))
                            onDismiss()
                        } catch (e: Exception) {
                            problem = friendlyError(e, EntryChoices.EMPTY)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(confirm) }
        }
    }
}

@Composable
private fun ColourDot(code: String?, label: String, selected: Boolean, seed: Long, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = "Colour $label" },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
            modifier = Modifier.size(44.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (code == null) {
                    Text("A", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    BucketTile(icon = "tag", colour = code, seed = seed, size = 34.dp, modifier = Modifier.background(Color.Transparent, CircleShape))
                }
            }
        }
    }
}

/** One category: this month, its sub-categories, and everything to reorganise it. */
@Composable
fun CategoryScreen(
    id: Long,
    data: ManageData?,
    onBack: () -> Unit,
    onOpen: (Route) -> Unit,
    calendar: CalendarPrefs = CalendarPrefs(),
    today: LocalDate = LocalDate.now(),
) {
    val flow = remember(data, id, calendar, today) { data?.category(id, today, calendar) ?: flowOf(null) }
    val page by flow.collectAsState(initial = null)
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(page) { if (page != null) loaded = true }
    var choices by remember { mutableStateOf(EntryChoices.EMPTY) }
    LaunchedEffect(data, page) { choices = try { data?.choices() ?: EntryChoices.EMPTY } catch (_: Exception) { choices } }
    var editing by rememberSaveable { mutableStateOf(false) }
    var addingSub by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) } // "move" or "merge"
    var mergeInto by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val messenger = LocalMessenger.current
    val scope = rememberCoroutineScope()
    val p = page

    fun run(done: String, undo: (suspend () -> Unit)? = null, after: () -> Unit = {}, action: suspend (ManageData) -> Unit) {
        val d = data ?: return
        scope.launch {
            try {
                action(d)
                messenger.show(done, undo)
                after()
            } catch (e: Exception) {
                messenger.show(friendlyError(e, choices), null)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(p?.choice?.name ?: "Category", onBack, actions = {
            if (p != null) IconButton(onClick = { editing = true }) { Icon(HkIcons.Edit, contentDescription = "Edit category") }
        })
        if (p == null) {
            if (loaded || data == null) EmptyState(HkIcons.Tag, "This category is gone", "It was merged or deleted, or the data was restored from a backup.")
            return@Column
        }
        val c = p.choice
        val income = p.direction == CategoryDirection.INCOME
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = LIST_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            HeroAmount(
                if (income) "Received this month" else "Spent this month",
                p.monthTotal,
                leading = { BucketTile(c.icon, c.colour, c.id, size = 48.dp) },
            )
            val facts = listOfNotNull(
                if (income) "Income category" else "Spending category",
                p.parent?.let { "Inside ${choices.label(it.id).takeIf { l -> l != "Unknown" } ?: it.name}" },
                countWords(p.txnCount) + (if (p.children.isNotEmpty()) ", sub-categories included" else ""),
                if (c.archived) "Archived: kept in history and totals, but not offered when adding" else null,
            )
            Text(facts.joinToString("\n"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ActionRow {
                ActionButton("All transactions", Modifier.weight(1f), primary = true) { onOpen(Route.TxnsOf(false, id)) }
                if (!c.archived) ActionButton("Add sub-category", Modifier.weight(1f)) { addingSub = true }
            }
            if (p.children.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader("Sub-categories")
                    HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        p.children.forEach { ch ->
                            ListRow(
                                title = ch.name,
                                subtitle = if (ch.archived) "Archived" else null,
                                leading = { BucketTile(ch.icon, ch.colour, ch.id) },
                                onClick = { onOpen(Route.Category(ch.id)) },
                            )
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader("Organise")
                HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    MenuRow(HkIcons.Edit, "Name, icon and colour", null) { editing = true }
                    if (!c.archived) {
                        MenuRow(HkIcons.Move, "Move", if (p.parent == null) "Put it inside another category" else "Put it elsewhere, or at the top") { picking = "move" }
                        MenuRow(HkIcons.Merge, "Merge into another", "Everything here moves there; this one is archived") { picking = "merge" }
                        MenuRow(HkIcons.Split, "Move some transactions", "Split it: choose which go to another category") { onOpen(Route.MoveSome(false, id)) }
                        MenuRow(HkIcons.Archive, "Archive", "Hide it when adding; history and totals stay") {
                            run("Archived ${c.name}", undo = { data?.unarchive(id) }) { it.archive(id) }
                        }
                    } else {
                        MenuRow(HkIcons.Restore, "Bring back", "Offer it again when adding") { run("${c.name} is back") { it.unarchive(id) } }
                    }
                    if (p.canDelete) MenuRow(HkIcons.Bin, "Delete", "Never used, so it can go for good") { confirmDelete = true }
                }
            }
        }
    }

    if (p == null) return
    val c = p.choice
    if (editing) {
        CategoryEditSheet(
            title = "Edit ${c.name}", initial = CategoryEdit(c.name, c.icon, c.colour), seed = c.id, confirm = "Save",
            onDismiss = { editing = false },
            onSave = { e -> data?.updateCategory(id, e.name, e.icon, e.colour); messenger.show("Changes saved", null) },
        )
    }
    if (addingSub) {
        CategoryEditSheet(
            title = "New inside ${c.name}", initial = CategoryEdit("", c.icon, c.colour), seed = 0, confirm = "Add",
            onDismiss = { addingSub = false },
            onSave = { e ->
                data?.createCategory(e.name, p.direction, id, e.icon, e.colour)
                messenger.show("Added ${e.name.trim()} inside ${c.name}", null)
            },
        )
    }
    when (picking) {
        "move" -> {
            val targets = CategoryTree.moveTargets(choices.buckets, id).filter { it.id != c.parentId }
            val top = if (c.parentId != null) listOf(PickerOption<Long>(TOP_LEVEL, "Top level", "Not inside anything")) else emptyList()
            OptionPickerSheet(
                title = "Move ${c.name} into",
                options = top + targets.map { PickerOption(it.id, choices.label(it.id), leading = { BucketLeading(it) }) },
                selected = null,
                onPick = { target ->
                    picking = null
                    val parent = target.takeIf { it != TOP_LEVEL }
                    val oldParent = c.parentId
                    run(if (parent == null) "Moved ${c.name} to the top level" else "Moved ${c.name} into ${choices.label(parent)}", undo = {
                        data?.moveCategory(id, oldParent)
                    }) { it.moveCategory(id, parent) }
                },
                onDismiss = { picking = null },
            )
        }
        "merge" -> {
            val targets = CategoryTree.mergeTargets(choices.buckets, id)
            OptionPickerSheet(
                title = "Merge ${c.name} into",
                options = targets.map { PickerOption(it.id, choices.label(it.id), leading = { BucketLeading(it) }) },
                selected = null,
                onPick = { mergeInto = it; picking = null },
                onDismiss = { picking = null },
            )
        }
    }
    val into = mergeInto
    if (into != null) {
        val intoName = choices.label(into)
        ConfirmDialog(
            title = "Merge into $intoName?",
            body = "Every transaction, template and sub-category of ${c.name} moves to $intoName, and ${c.name} is archived. You can undo this right after.",
            confirm = "Merge",
            onConfirm = {
                mergeInto = null
                scope.launch {
                    val d = data ?: return@launch
                    try {
                        val log = d.merge(id, into)
                        messenger.show("Merged into $intoName") { d.undoMerge(log) }
                        onBack()
                    } catch (e: Exception) {
                        messenger.show(friendlyError(e, choices), null)
                    }
                }
            },
            onDismiss = { mergeInto = null },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete ${c.name}?",
            body = "Nothing has ever used this category, so it is removed for good.",
            confirm = "Delete",
            onConfirm = { confirmDelete = false; run("Deleted ${c.name}", after = onBack) { it.deleteUnused(id) } },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** A picker value meaning "no parent". Ids are never negative. */
private const val TOP_LEVEL = -1L

/** One tag: how often it is used, and rename, merge, split, archive. */
@Composable
fun TagScreen(id: Long, data: ManageData?, onBack: () -> Unit, onOpen: (Route) -> Unit) {
    val flow = remember(data, id) { data?.tag(id) ?: flowOf(null) }
    val page by flow.collectAsState(initial = null)
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(page) { if (page != null) loaded = true }
    var choices by remember { mutableStateOf(EntryChoices.EMPTY) }
    LaunchedEffect(data, page) { choices = try { data?.choices() ?: EntryChoices.EMPTY } catch (_: Exception) { choices } }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var merging by rememberSaveable { mutableStateOf(false) }
    var mergeInto by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val messenger = LocalMessenger.current
    val scope = rememberCoroutineScope()
    val p = page

    fun run(done: String, undo: (suspend () -> Unit)? = null, after: () -> Unit = {}, action: suspend (ManageData) -> Unit) {
        val d = data ?: return
        scope.launch {
            try { action(d); messenger.show(done, undo); after() } catch (e: Exception) { messenger.show(friendlyError(e, choices), null) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(p?.item?.tag?.name ?: "Tag", onBack, actions = {
            if (p != null) IconButton(onClick = { renaming = true }) { Icon(HkIcons.Edit, contentDescription = "Rename tag") }
        })
        if (p == null) {
            if (loaded || data == null) EmptyState(HkIcons.Tag, "This tag is gone", "It was deleted, or the data was restored from a backup.")
            return@Column
        }
        val t = p.item.tag
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = LIST_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                listOfNotNull(countWords(p.item.txnCount), if (p.item.archived) "Archived: kept on its transactions, but not offered when adding" else null)
                    .joinToString("\n"),
                style = MaterialTheme.typography.bodyLarge,
            )
            ActionRow { ActionButton("All transactions", Modifier.weight(1f), primary = true) { onOpen(Route.TxnsOf(true, id)) } }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader("Organise")
                HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    MenuRow(HkIcons.Edit, "Rename", null) { renaming = true }
                    if (!p.item.archived) {
                        MenuRow(HkIcons.Merge, "Merge into another tag", "Its transactions get that tag; this one is archived") { merging = true }
                        MenuRow(HkIcons.Split, "Move some transactions", "Choose which get another tag instead") { onOpen(Route.MoveSome(true, id)) }
                        MenuRow(HkIcons.Archive, "Archive", "Hide it when adding; transactions keep it") {
                            run("Archived ${t.name}", undo = { data?.unarchiveTag(id) }) { it.archiveTag(id) }
                        }
                    } else {
                        MenuRow(HkIcons.Restore, "Bring back", "Offer it again when adding") { run("${t.name} is back") { it.unarchiveTag(id) } }
                    }
                    if (p.canDelete) MenuRow(HkIcons.Bin, "Delete", "Never used, so it can go for good") { confirmDelete = true }
                }
            }
        }
    }
    if (p == null) return
    val t = p.item.tag
    if (renaming) {
        NameDialog(
            title = "Rename tag", label = "Name", confirm = "Save", initial = t.name,
            onConfirm = { name -> renaming = false; run("Renamed to ${name.trim()}") { it.renameTag(id, name) } },
            onDismiss = { renaming = false },
        )
    }
    if (merging) {
        OptionPickerSheet(
            title = "Merge ${t.name} into",
            options = choices.pickableTags().filter { it.id != id }.map { PickerOption(it.id, it.name) },
            selected = null,
            onPick = { mergeInto = it; merging = false },
            onDismiss = { merging = false },
        )
    }
    val into = mergeInto
    if (into != null) {
        val intoName = choices.tag(into)?.name ?: "that tag"
        ConfirmDialog(
            title = "Merge into $intoName?",
            body = "Everything tagged ${t.name} gets $intoName instead, and ${t.name} is archived. You can undo this right after.",
            confirm = "Merge",
            onConfirm = {
                mergeInto = null
                scope.launch {
                    val d = data ?: return@launch
                    try {
                        val log = d.mergeTags(id, into)
                        messenger.show("Merged into $intoName") { d.undoMerge(log) }
                        onBack()
                    } catch (e: Exception) {
                        messenger.show(friendlyError(e, choices), null)
                    }
                }
            },
            onDismiss = { mergeInto = null },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete ${t.name}?",
            body = "Nothing has ever used this tag, so it is removed for good.",
            confirm = "Delete",
            onConfirm = { confirmDelete = false; run("Deleted ${t.name}", after = onBack) { it.deleteUnusedTag(id) } },
            onDismiss = { confirmDelete = false },
        )
    }
}

/**
 * Splits a category or tag: tap the transactions to move, then pick where they go. One undo
 * puts them all back.
 */
@Composable
fun MoveSomeScreen(tag: Boolean, id: Long, data: ManageData?, onBack: () -> Unit, today: LocalDate = LocalDate.now()) {
    val flow = remember(data, tag, id) { (if (tag) data?.tagTxns(id) else data?.categoryLines(id)) ?: flowOf(emptyList()) }
    val rows by flow.collectAsState(initial = null)
    var choices by remember { mutableStateOf(EntryChoices.EMPTY) }
    LaunchedEffect(data) { choices = try { data?.choices() ?: EntryChoices.EMPTY } catch (_: Exception) { choices } }
    var chosen by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val messenger = LocalMessenger.current
    val scope = rememberCoroutineScope()
    val name = if (tag) choices.tag(id)?.name.orEmpty() else choices[id]?.name.orEmpty()

    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(if (chosen.isEmpty()) "Move some from $name" else "${chosen.size} chosen", onBack)
        val list = rows ?: return@Column
        Text(
            if (tag) "Tap the transactions that should have another tag." else "Tap the transactions that belong in another category.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (list.isEmpty()) {
            EmptyState(HkIcons.List, "Nothing to move", "No transaction uses this right now.")
            return@Column
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            items(list, key = { it.id }) { r ->
                TxnRow(
                    item = r.item,
                    selected = r.id in chosen,
                    selecting = true,
                    onClick = { chosen = if (r.id in chosen) chosen - r.id else chosen + r.id },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.weight(1f))
            Button(onClick = { picking = true }, enabled = chosen.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (chosen.isEmpty()) "Choose some first" else "Move ${chosen.size} to…")
            }
        }
    }
    if (picking) {
        val options = if (tag) {
            choices.pickableTags().filter { it.id != id }.map { PickerOption(it.id, it.name) }
        } else {
            val me = choices[id]
            choices.pickable(setOfNotNull(me?.kind)).filter { it.id != id }.map { PickerOption(it.id, choices.label(it.id), leading = { BucketLeading(it) }) }
        }
        OptionPickerSheet(
            title = "Move ${chosen.size} to",
            options = options,
            selected = null,
            onPick = { into ->
                picking = false
                val ids = chosen
                scope.launch {
                    val d = data ?: return@launch
                    try {
                        val log = if (tag) d.splitTag(id, ids, into) else d.splitCategory(id, ids, into)
                        val intoName = if (tag) choices.tag(into)?.name else choices.label(into)
                        messenger.show("Moved ${ids.size} to $intoName") { d.undoMerge(log) }
                        chosen = emptyList()
                        onBack()
                    } catch (e: Exception) {
                        messenger.show(friendlyError(e, choices), null)
                    }
                }
            },
            onDismiss = { picking = false },
        )
    }
}

