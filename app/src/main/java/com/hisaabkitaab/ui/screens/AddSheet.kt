package com.hisaabkitaab.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.hisaabkitaab.data.db.Attachment
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.Template
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.entry.DraftResult
import com.hisaabkitaab.entry.EntryChoices
import com.hisaabkitaab.entry.EntryData
import com.hisaabkitaab.entry.EntryForm
import com.hisaabkitaab.entry.EntryFormCodec
import com.hisaabkitaab.entry.EntryMessages
import com.hisaabkitaab.entry.EntryMode
import com.hisaabkitaab.entry.EntryRequest
import com.hisaabkitaab.entry.FormProblem
import com.hisaabkitaab.entry.Part
import com.hisaabkitaab.entry.PurchaseFacts
import com.hisaabkitaab.entry.Side
import com.hisaabkitaab.entry.Suggestions
import com.hisaabkitaab.entry.TxnSummary
import com.hisaabkitaab.ledger.LedgerException
import com.hisaabkitaab.ui.components.AmountDisplay
import com.hisaabkitaab.ui.components.CalculatorKeypad
import com.hisaabkitaab.ui.components.DateChip
import com.hisaabkitaab.ui.components.TimeChip
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.entry.BucketLeading
import com.hisaabkitaab.ui.entry.BucketPickerSheet
import com.hisaabkitaab.ui.entry.ConfirmDialog
import com.hisaabkitaab.ui.entry.FieldBox
import com.hisaabkitaab.ui.entry.MultiItem
import com.hisaabkitaab.ui.entry.MultiPickerSheet
import com.hisaabkitaab.ui.entry.NameDialog
import com.hisaabkitaab.ui.entry.NewAccountDialog
import com.hisaabkitaab.ui.entry.PartAmountSheet
import com.hisaabkitaab.ui.entry.PartDetailsSheet
import com.hisaabkitaab.ui.entry.PartsActions
import com.hisaabkitaab.ui.entry.PartsEditor
import com.hisaabkitaab.ui.entry.TxnPickerSheet
import com.hisaabkitaab.ui.entry.fieldLabel
import com.hisaabkitaab.ui.entry.sideLabel
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.theme.HkTheme
import com.hisaabkitaab.ui.theme.LocalAmountFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.UUID

private val MODES = listOf(EntryMode.SPENT to "Spent", EntryMode.RECEIVED to "Received", EntryMode.TRANSFER to "Transfer")

private val formSaver = Saver<EntryForm?, String>(
    save = { it?.let(EntryFormCodec::encode) ?: "" },
    restore = { EntryFormCodec.decode(it) },
)

/** A picker or small sheet open on top of the add sheet. One at a time. */
private sealed interface Overlay {
    data class PickBucket(val side: Side, val index: Int, val kinds: Set<ChoiceKind>, val adding: Boolean = false) : Overlay
    data class NewAccount(val name: String, val side: Side, val index: Int, val adding: Boolean) : Overlay
    data class PartAmount(val side: Side, val index: Int) : Overlay
    data class PartDetails(val side: Side, val index: Int) : Overlay
    data class PartTag(val side: Side, val index: Int) : Overlay
    data object Tags : Overlay
    data object With : Overlay
    data object Purchase : Overlay
    data object CopyPast : Overlay
    data object TemplateName : Overlay
    data object ManageTemplates : Overlay
    data class DeleteTemplate(val template: Template) : Overlay
}

/**
 * The add and edit sheet. The common case is three taps: type the amount, tap a category (the
 * account used last time is already filled in), Save. Everything else (split across categories,
 * people and accounts, tags, "with", refunds, receipts, templates, copy) is folded below.
 *
 * Without [data] (the shell's own tests) the sheet still opens and the keypad works, but there is
 * nothing to pick and Save says it cannot save here.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddSheet(
    onDismiss: () -> Unit,
    request: EntryRequest = EntryRequest.New,
    data: EntryData? = null,
    onSaved: (txnId: Long, isNew: Boolean) -> Unit = { _, _ -> },
    today: LocalDate = LocalDate.now(),
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val money = LocalAmountFormat.current

    var form by rememberSaveable(stateSaver = formSaver) {
        mutableStateOf(if (request == EntryRequest.New) EntryForm(date = today) else null)
    }
    var keypadOpen by rememberSaveable { mutableStateOf(request == EntryRequest.New) }
    var splitOpen by rememberSaveable { mutableStateOf(false) }
    var detailsOpen by rememberSaveable { mutableStateOf(false) }
    var cameraFile by rememberSaveable { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf(EntryChoices.EMPTY) }
    var suggestions by remember { mutableStateOf(Suggestions()) }
    var templates by remember { mutableStateOf(emptyList<Template>()) }
    var balances by remember { mutableStateOf(emptyMap<Long, Long>()) }
    var receipts by remember { mutableStateOf(emptyList<Attachment>()) }
    var purchaseName by remember { mutableStateOf<String?>(null) }
    var pickList by remember { mutableStateOf<List<TxnSummary>?>(null) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    var saving by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var receiptMenu by remember { mutableStateOf(false) }

    fun hasPerson(f: EntryForm) = (f.from + f.to).any { choices.kindOf(it.bucketId) == ChoiceKind.PERSON }

    fun update(change: (EntryForm) -> EntryForm) {
        val next = form?.let(change) ?: return
        form = if (next.payBack && !hasPerson(next)) next.copy(payBack = false) else next
        problem = null
    }

    fun setPart(side: Side, index: Int, adding: Boolean, id: Long) {
        val cur = form ?: return
        setPartIn(side, index, adding, id, cur, balances, choices) { form = it; problem = null }
    }

    fun fail(e: Exception) {
        problem = if (e is LedgerException) {
            e.problems.joinToString("\n") { EntryMessages.friendly(it, choices) }
        } else {
            e.message ?: "Something went wrong"
        }
    }

    suspend fun reloadChoices() {
        if (data == null) return
        choices = data.choices()
        balances = data.balances()
    }

    fun withPurchase(f: EntryForm, p: PurchaseFacts?): EntryForm {
        if (p == null) return f
        var next = f.copy(refundOf = p.id, from = listOf(Part(p.categories.firstOrNull())))
        val money = next.parts(Side.TO)
        if (money.size == 1 && money[0].bucketId == null && p.paidWith.isNotEmpty()) {
            next = next.copy(to = listOf(money[0].copy(bucketId = p.paidWith.first())))
        }
        return next
    }

    // --- Loading ---------------------------------------------------------------------------------

    LaunchedEffect(data) {
        if (data == null) return@LaunchedEffect
        try {
            reloadChoices()
            templates = data.templates()
        } catch (e: Exception) {
            fail(e)
        }
    }
    LaunchedEffect(request, data) {
        if (form != null || data == null) return@LaunchedEffect
        try {
            when (request) {
                is EntryRequest.Edit -> form = data.formFor(request.txnId)
                    ?: EntryForm(date = today).also { problem = "This transaction cannot be edited here" }
                is EntryRequest.RefundOf -> {
                    val base = EntryForm(date = today).withMode(EntryMode.RECEIVED).withRefund(true)
                    form = withPurchase(base, data.purchase(request.purchaseId))
                }
                is EntryRequest.CopyOf -> form = data.copyOf(request.txnId, today)
                    ?: EntryForm(date = today).also { problem = "This transaction cannot be copied here" }
                is EntryRequest.PayBack -> {
                    val balance = data.balances()[request.personId] ?: 0L
                    val account = data.suggestions(EntryMode.TRANSFER, refund = false).account
                    form = EntryForm.payBackFor(request.personId, balance, account, today)
                }
                EntryRequest.New -> form = EntryForm(date = today)
            }
        } catch (e: Exception) {
            form = EntryForm(date = today)
            fail(e)
        }
    }
    val mode = form?.mode
    val refund = form?.refund
    LaunchedEffect(mode, refund, data) {
        val f = form ?: return@LaunchedEffect
        if (data == null) return@LaunchedEffect
        suggestions = try { data.suggestions(f.mode, f.refund) } catch (_: Exception) { Suggestions() }
        // A new entry starts on the account used last time, so the common case is three taps.
        // Read the form again: the person may have typed or picked while the suggestions loaded.
        val account = suggestions.account
        val now = form ?: return@LaunchedEffect
        val side = now.moneySide
        val parts = now.parts(side)
        if (now.txnId == null && now.mode == f.mode && account != null && parts.size == 1 && parts[0].bucketId == null) {
            form = now.withPart(side, 0, parts[0].copy(bucketId = account))
        }
    }
    val attachmentIds = form?.attachmentIds
    LaunchedEffect(attachmentIds, data) {
        receipts = if (data == null || attachmentIds.isNullOrEmpty()) emptyList() else data.receipts(attachmentIds)
    }
    val refundOf = form?.refundOf
    LaunchedEffect(refundOf, data) {
        purchaseName = if (data == null || refundOf == null) null
        else data.recent(setOf(TxnKind.SPEND), 500).firstOrNull { it.id == refundOf }?.headline ?: "A purchase"
    }

    // --- Receipts --------------------------------------------------------------------------------

    fun addReceipt(uri: Uri, fallbackName: String, deleteAfter: File? = null) {
        val d = data ?: return
        scope.launch {
            try {
                val (name, mime) = withContext(Dispatchers.IO) { describe(context, uri, fallbackName) }
                val att = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { d.addReceipt(it, name, mime) }
                } ?: throw IllegalStateException("The file could not be opened")
                update { it.copy(attachmentIds = (it.attachmentIds + att.id).distinct()) }
            } catch (e: Exception) {
                fail(e)
            } finally {
                deleteAfter?.delete()
            }
        }
    }
    val chooseFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) addReceipt(uri, "receipt")
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = cameraFile?.let(::File)
        cameraFile = null
        if (ok && file != null && file.length() > 0) {
            addReceipt(Uri.fromFile(file), "photo-${LocalDate.now()}.jpg", deleteAfter = file)
        } else {
            file?.delete()
        }
    }

    // --- Saving ----------------------------------------------------------------------------------

    fun save() {
        val f = form ?: return
        keypadOpen = false
        when (val r = f.toDraft()) {
            is DraftResult.NotReady -> {
                problem = r.problems.first().message(f.mode, f.refund) { money.format(it) }
                // A missing amount is fixed on the keypad, so keep it in view.
                keypadOpen = r.problems.first() == FormProblem.NoAmount
                return
            }
            is DraftResult.Ready -> Unit
        }
        if (data == null) {
            problem = "Saving is not available here"
            return
        }
        saving = true
        scope.launch {
            try {
                val id = data.save(f)
                onSaved(id, f.txnId == null)
            } catch (e: Exception) {
                fail(e)
            } finally {
                saving = false
            }
        }
    }

    // --- The sheet -------------------------------------------------------------------------------

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        val f = form
        // The header stays put while the rest scrolls, so Close and Save are always in reach.
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDismiss) { Icon(HkIcons.Close, contentDescription = "Close") }
            Text(
                if (f?.txnId != null) "Edit transaction" else "New transaction",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (data != null && f != null) {
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(HkIcons.More, contentDescription = "More options") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (f.txnId == null) {
                            DropdownMenuItem(text = { Text("Copy a past transaction") }, onClick = {
                                menuOpen = false
                                overlay = Overlay.CopyPast
                                pickList = null
                                scope.launch {
                                    pickList = data.recent(setOf(TxnKind.SPEND, TxnKind.INCOME, TxnKind.REFUND, TxnKind.TRANSFER, TxnKind.REPAYMENT))
                                }
                            })
                        } else {
                            DropdownMenuItem(text = { Text("Copy as new") }, onClick = {
                                menuOpen = false
                                update { it.asCopy(today) }
                            })
                            if (f.kind == TxnKind.SPEND) {
                                DropdownMenuItem(text = { Text("Record a refund of this") }, onClick = {
                                    menuOpen = false
                                    val purchaseId = f.txnId
                                    scope.launch {
                                        val base = EntryForm(date = today).withMode(EntryMode.RECEIVED).withRefund(true)
                                        form = withPurchase(base, data.purchase(purchaseId))
                                        keypadOpen = true
                                        problem = null
                                    }
                                })
                            }
                        }
                        DropdownMenuItem(text = { Text("Save as template") }, onClick = {
                            menuOpen = false
                            when (val r = f.toDraft()) {
                                is DraftResult.Ready -> overlay = Overlay.TemplateName
                                is DraftResult.NotReady -> problem = "Fill it in first: " +
                                    r.problems.first().message(f.mode, f.refund) { money.format(it) }.replaceFirstChar { it.lowercase() }
                            }
                        })
                        if (templates.isNotEmpty()) {
                            DropdownMenuItem(text = { Text("Manage templates") }, onClick = {
                                menuOpen = false
                                overlay = Overlay.ManageTemplates
                            })
                        }
                    }
                }
            }
            Button(onClick = { save() }, enabled = !saving && f != null) { Text("Save") }
        }
        val shownProblem = problem
        if (shownProblem != null) {
            Text(
                shownProblem,
                style = MaterialTheme.typography.bodyMedium,
                color = HkTheme.colors.youOwe,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Assertive },
            )
        }
        if (f == null) {
            Text("Opening…", modifier = Modifier.padding(24.dp))
            return@ModalBottomSheet
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                MODES.forEachIndexed { i, (m, label) ->
                    SegmentedButton(
                        selected = f.mode == m,
                        onClick = { update { it.withMode(m) }; splitOpen = false },
                        shape = SegmentedButtonDefaults.itemShape(i, MODES.size),
                    ) { Text(label) }
                }
            }

            if (f.txnId == null && templates.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    templates.forEach { t ->
                        AssistChip(
                            onClick = {
                                scope.launch {
                                    val filled = data?.formFromTemplate(t.id, f.date)
                                    if (filled == null) problem = "That template uses something archived, so it cannot be used as it is"
                                    else { form = filled; keypadOpen = false; problem = null }
                                }
                            },
                            label = { Text(t.name) },
                            leadingIcon = { Icon(HkIcons.Repeat, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        )
                    }
                }
            }

            Box(Modifier.fillMaxWidth().clickable(onClickLabel = if (keypadOpen) "Hide keypad" else "Change amount") { keypadOpen = !keypadOpen }) {
                AmountDisplay(f.amountText)
            }

            if (f.mode == EntryMode.RECEIVED) RefundRow(f, purchaseName, onToggle = { on -> update { it.withRefund(on) } }, onPick = {
                overlay = Overlay.Purchase
                pickList = null
                scope.launch { pickList = data?.recent(setOf(TxnKind.SPEND)) }
            }, onUnlink = { update { it.copy(refundOf = null) } })

            if (f.isSimple && !splitOpen) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (side in Side.entries) {
                        FieldBox(
                            label = fieldLabel(f.mode, f.refund, side),
                            choices = choices,
                            bucketId = f.parts(side)[0].bucketId,
                            onClick = { keypadOpen = false; overlay = Overlay.PickBucket(side, 0, f.allowed(side)) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                QuickCategories(f, choices, suggestions) { id ->
                    val side = if (f.moneySide == Side.FROM) Side.TO else Side.FROM
                    update { it.withPart(side, 0, it.parts(side)[0].copy(bucketId = id)) }
                }
            }

            if (f.mode == EntryMode.TRANSFER && hasPerson(f)) {
                Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !f.payBack, onClick = { update { it.copy(payBack = false) } }, label = { Text("Lending or borrowing") })
                    FilterChip(selected = f.payBack, onClick = { update { it.copy(payBack = true) } }, label = { Text("Paying back") })
                }
            }

            if (keypadOpen) CalculatorKeypad(f.amountText, onTextChange = { t -> update { it.copy(amountText = t) } })

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DateChip(f.date, onDateChange = { d -> update { it.copy(date = d) } }, today = today)
                TimeChip(f.atTime, onTimeChange = { t -> update { it.copy(atTime = t) } })
                if (f.isSimple) {
                    FilterChip(
                        selected = splitOpen,
                        onClick = { splitOpen = !splitOpen; keypadOpen = false },
                        label = { Text("Split") },
                        leadingIcon = { Icon(HkIcons.Split, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                }
                FilterChip(
                    selected = detailsOpen || f.title.isNotEmpty() || f.note.isNotEmpty() || f.tagIds.isNotEmpty() || f.withPersonIds.isNotEmpty(),
                    onClick = { detailsOpen = !detailsOpen; keypadOpen = false },
                    label = { Text("Title, tags, with") },
                    leadingIcon = { Icon(HkIcons.Tag, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
                if (data?.canAttach == true) {
                    Box {
                        AssistChip(
                            onClick = { receiptMenu = true },
                            label = { Text("Receipt") },
                            leadingIcon = { Icon(HkIcons.Bills, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        )
                        DropdownMenu(expanded = receiptMenu, onDismissRequest = { receiptMenu = false }) {
                            DropdownMenuItem(text = { Text("Take a photo") }, onClick = {
                                receiptMenu = false
                                try {
                                    val file = File(File(context.cacheDir, "camera").apply { mkdirs() }, "receipt-${UUID.randomUUID()}.jpg")
                                    cameraFile = file.absolutePath
                                    takePhoto.launch(FileProvider.getUriForFile(context, "${context.packageName}.receipts", file))
                                } catch (_: ActivityNotFoundException) {
                                    problem = "No camera app was found. Choose a photo instead"
                                }
                            })
                            DropdownMenuItem(text = { Text("Choose a photo or PDF") }, onClick = {
                                receiptMenu = false
                                try {
                                    chooseFile.launch(arrayOf("image/*", "application/pdf"))
                                } catch (_: ActivityNotFoundException) {
                                    problem = "No app to pick files was found"
                                }
                            })
                        }
                    }
                }
            }

            if (!f.isSimple || splitOpen) {
                PartsEditor(f, choices, object : PartsActions {
                    override fun pickBucket(side: Side, index: Int) { overlay = Overlay.PickBucket(side, index, f.allowed(side)) }
                    override fun editAmount(side: Side, index: Int) { overlay = Overlay.PartAmount(side, index) }
                    override fun editDetails(side: Side, index: Int) { overlay = Overlay.PartDetails(side, index) }
                    override fun addPart(side: Side, kinds: Set<ChoiceKind>) {
                        overlay = Overlay.PickBucket(side, f.parts(side).size, kinds, adding = true)
                    }
                    override fun splitEqually(side: Side) = update { it.splitEqually(side) }
                })
            }

            if (detailsOpen || f.title.isNotEmpty() || f.note.isNotEmpty() || f.tagIds.isNotEmpty() || f.withPersonIds.isNotEmpty()) {
                OutlinedTextField(
                    value = f.title,
                    onValueChange = { t -> update { it.copy(title = t) } },
                    label = { Text("Title") },
                    placeholder = { Text("What was it? Optional") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = f.note,
                    onValueChange = { t -> update { it.copy(note = t) } },
                    label = { Text("Note") },
                    modifier = Modifier.fillMaxWidth(),
                )
                ChipGroup(
                    label = "With",
                    chips = f.withPersonIds.map { it to choices.label(it) },
                    addLabel = "+ Person",
                    onAdd = { overlay = Overlay.With },
                    onRemove = { id -> update { it.copy(withPersonIds = it.withPersonIds - id) } },
                )
                ChipGroup(
                    label = "Tags",
                    chips = f.tagIds.map { it to (choices.tag(it)?.name ?: "Tag") },
                    addLabel = "+ Tag",
                    onAdd = { overlay = Overlay.Tags },
                    onRemove = { id -> update { it.copy(tagIds = it.tagIds - id) } },
                )
            }

            receipts.forEach { att ->
                ListRow(
                    title = att.fileName,
                    subtitle = if (att.mime == "application/pdf") "PDF receipt" else "Photo receipt",
                    leading = { Icon(HkIcons.Bills, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp)) },
                    trailing = {
                        IconButton(onClick = { update { it.copy(attachmentIds = it.attachmentIds - att.id) } }) {
                            Icon(HkIcons.Close, contentDescription = "Remove receipt ${att.fileName}")
                        }
                    },
                )
            }

            if (f.txnId == null && f.isSimple && !splitOpen) {
                Text(
                    "Only the amount and where it went are needed. The rest can be added later.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // --- What opens on top -------------------------------------------------------------------------

    val f = form ?: return
    fun createBucket(name: String, kind: ChoiceKind, side: Side, index: Int, adding: Boolean) {
        val d = data ?: run { problem = "Adding is not available here"; overlay = null; return }
        if (kind == ChoiceKind.ACCOUNT) {
            overlay = Overlay.NewAccount(name, side, index, adding)
            return
        }
        overlay = null
        scope.launch {
            try {
                val id = when (kind) {
                    ChoiceKind.PERSON -> d.createPerson(name)
                    ChoiceKind.SPENDING -> d.createCategory(name, CategoryDirection.SPENDING)
                    ChoiceKind.INCOME -> d.createCategory(name, CategoryDirection.INCOME)
                    ChoiceKind.ACCOUNT -> error("handled above")
                }
                reloadChoices()
                setPart(side, index, adding, id)
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    when (val o = overlay) {
        null -> Unit
        is Overlay.PickBucket -> BucketPickerSheet(
            title = if (o.adding) "Add to “${sideLabel(f.mode, f.refund, o.side)}”" else fieldLabel(f.mode, f.refund, o.side),
            choices = choices,
            kinds = o.kinds,
            selected = f.parts(o.side).getOrNull(o.index)?.bucketId,
            onPick = { id -> overlay = null; setPart(o.side, o.index, o.adding, id) },
            onCreate = { name, kind -> createBucket(name, kind, o.side, o.index, o.adding) },
            onDismiss = { overlay = null },
        )
        is Overlay.NewAccount -> NewAccountDialog(
            name = o.name,
            onCreate = { type ->
                overlay = null
                val d = data ?: return@NewAccountDialog
                scope.launch {
                    try {
                        val id = d.createAccount(o.name, type)
                        reloadChoices()
                        setPart(o.side, o.index, o.adding, id)
                    } catch (e: Exception) {
                        fail(e)
                    }
                }
            },
            onDismiss = { overlay = null },
        )
        is Overlay.PartAmount -> PartAmountSheet(
            title = f.parts(o.side).getOrNull(o.index)?.bucketId?.let { choices.label(it) } ?: "Amount",
            initial = f.parts(o.side).getOrNull(o.index)?.amountText.orEmpty(),
            onDone = { text ->
                overlay = null
                update { it.withPart(o.side, o.index, it.parts(o.side)[o.index].copy(amountText = text)) }
            },
            onDismiss = { overlay = null },
        )
        is Overlay.PartDetails -> {
            val part = f.parts(o.side).getOrNull(o.index)
            if (part == null) {
                overlay = null
            } else {
                PartDetailsSheet(
                    title = part.bucketId?.let { choices.label(it) } ?: "This part",
                    part = part,
                    choices = choices,
                    canRemove = f.parts(o.side).size > 1,
                    onChange = { p -> update { it.withPart(o.side, o.index, p) } },
                    onAddTag = { overlay = Overlay.PartTag(o.side, o.index) },
                    onRemove = { overlay = null; update { it.removePart(o.side, o.index) } },
                    onDismiss = { if (overlay == o) overlay = null },
                )
            }
        }
        is Overlay.PartTag -> NameDialog(
            title = "New tag",
            label = "Tag name",
            confirm = "Add",
            onConfirm = { name ->
                overlay = Overlay.PartDetails(o.side, o.index)
                val d = data ?: return@NameDialog
                scope.launch {
                    try {
                        val id = d.createTag(name)
                        reloadChoices()
                        update { it.withPart(o.side, o.index, it.parts(o.side)[o.index].let { p -> p.copy(tagIds = p.tagIds + id) }) }
                    } catch (e: Exception) {
                        fail(e)
                    }
                }
            },
            onDismiss = { overlay = Overlay.PartDetails(o.side, o.index) },
        )
        Overlay.Tags -> MultiPickerSheet(
            title = "Tags",
            noun = "tag",
            items = (choices.pickableTags().map { it.id } + f.tagIds).distinct().map { MultiItem(it, choices.tag(it)?.name ?: "Tag") },
            selected = f.tagIds,
            onToggle = { id -> update { it.copy(tagIds = if (id in it.tagIds) it.tagIds - id else it.tagIds + id) } },
            onCreate = { name ->
                val d = data ?: return@MultiPickerSheet
                scope.launch {
                    try {
                        val id = d.createTag(name)
                        reloadChoices()
                        update { it.copy(tagIds = it.tagIds + id) }
                    } catch (e: Exception) {
                        fail(e)
                    }
                }
            },
            onDismiss = { overlay = null },
        )
        Overlay.With -> MultiPickerSheet(
            title = "With",
            noun = "person",
            items = (choices.people().map { it.id } + f.withPersonIds).distinct().map { id ->
                MultiItem(id, choices.label(id)) { BucketLeading(choices[id], size = 32.dp) }
            },
            selected = f.withPersonIds,
            onToggle = { id -> update { it.copy(withPersonIds = if (id in it.withPersonIds) it.withPersonIds - id else it.withPersonIds + id) } },
            onCreate = { name ->
                val d = data ?: return@MultiPickerSheet
                scope.launch {
                    try {
                        val id = d.createPerson(name)
                        reloadChoices()
                        update { it.copy(withPersonIds = it.withPersonIds + id) }
                    } catch (e: Exception) {
                        fail(e)
                    }
                }
            },
            onDismiss = { overlay = null },
        )
        Overlay.Purchase -> TxnPickerSheet(
            title = "Refund of which purchase?",
            items = pickList,
            emptyText = "No purchases yet.",
            onPick = { t ->
                overlay = null
                scope.launch {
                    val facts = data?.purchase(t.id)
                    form = form?.let { withPurchase(it.copy(refundOf = null), facts) }
                    problem = null
                }
            },
            onDismiss = { overlay = null },
            today = today,
        )
        Overlay.CopyPast -> TxnPickerSheet(
            title = "Copy a past transaction",
            items = pickList,
            emptyText = "Nothing to copy yet.",
            onPick = { t ->
                overlay = null
                scope.launch {
                    val copy = data?.copyOf(t.id, f.date)
                    if (copy != null) {
                        form = copy
                        keypadOpen = false
                        problem = null
                    }
                }
            },
            onDismiss = { overlay = null },
            today = today,
        )
        Overlay.TemplateName -> NameDialog(
            title = "Save as template",
            label = "Template name",
            confirm = "Save",
            initial = f.title,
            onConfirm = { name ->
                overlay = null
                val d = data ?: return@NameDialog
                val draft = (f.toDraft() as? DraftResult.Ready)?.draft ?: return@NameDialog
                scope.launch {
                    try {
                        d.saveTemplate(name, draft.copy(lines = draft.lines.map { it.copy(id = null) }))
                        templates = d.templates()
                    } catch (e: Exception) {
                        fail(e)
                    }
                }
            },
            onDismiss = { overlay = null },
        )
        Overlay.ManageTemplates -> ManageTemplatesSheet(
            templates = templates,
            onDelete = { overlay = Overlay.DeleteTemplate(it) },
            onDismiss = { overlay = null },
        )
        is Overlay.DeleteTemplate -> ConfirmDialog(
            title = "Delete “${o.template.name}”?",
            body = "Only the template goes. Transactions made from it stay as they are.",
            confirm = "Delete",
            onConfirm = {
                overlay = Overlay.ManageTemplates
                val d = data ?: return@ConfirmDialog
                scope.launch {
                    try {
                        d.deleteTemplate(o.template.id)
                        templates = d.templates()
                        if (templates.isEmpty()) overlay = null
                    } catch (e: Exception) {
                        fail(e)
                    }
                }
            },
            onDismiss = { overlay = Overlay.ManageTemplates },
        )
    }
}

/** Puts [bucketId] on a part (or a new part when [adding]) and keeps "paying back" sensible. */
private fun setPartIn(
    side: Side,
    index: Int,
    adding: Boolean,
    bucketId: Long,
    f: EntryForm,
    balances: Map<Long, Long>,
    choices: EntryChoices,
    set: (EntryForm) -> Unit,
) {
    var next = if (adding || index >= f.parts(side).size) {
        f.addPart(side, Part(bucketId))
    } else {
        f.withPart(side, index, f.parts(side)[index].copy(bucketId = bucketId))
    }
    if (next.mode == EntryMode.TRANSFER && choices.kindOf(bucketId) == ChoiceKind.PERSON) {
        next = next.copy(payBack = EntryForm.suggestPayBack(side == Side.FROM, balances[bucketId] ?: 0L))
    }
    set(next)
}

@Composable
private fun RefundRow(
    f: EntryForm,
    purchaseName: String?,
    onToggle: (Boolean) -> Unit,
    onPick: () -> Unit,
    onUnlink: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(f.refund, role = Role.Switch, onValueChange = onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Refund or cashback", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = f.refund, onCheckedChange = null)
        }
        if (f.refund) {
            ListRow(
                title = purchaseName?.let { "Of: $it" } ?: "Link it to the purchase",
                subtitle = if (purchaseName == null) "Optional. Linked refunds reduce what that purchase cost" else "Reduces what that purchase cost",
                onClick = onPick,
                trailing = if (f.refundOf != null) {
                    { IconButton(onClick = onUnlink) { Icon(HkIcons.Close, contentDescription = "Unlink the purchase") } }
                } else null,
            )
        }
    }
}

/** One tap on a recent category fills it in. */
@Composable
private fun QuickCategories(f: EntryForm, choices: EntryChoices, suggestions: Suggestions, onPick: (Long) -> Unit) {
    val side = if (f.moneySide == Side.FROM) Side.TO else Side.FROM
    if (f.mode == EntryMode.TRANSFER) return
    val allowed = f.allowed(side)
    val ids = suggestions.categories.filter { id -> choices[id]?.let { it.kind in allowed && !it.archived } == true }
    if (ids.isEmpty()) return
    val current = f.parts(side)[0].bucketId
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ids.forEach { id ->
            FilterChip(
                selected = id == current,
                onClick = { onPick(id) },
                label = { Text(choices[id]?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { BucketLeading(choices[id], size = 20.dp) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipGroup(
    label: String,
    chips: List<Pair<Long, String>>,
    addLabel: String,
    onAdd: () -> Unit,
    onRemove: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            chips.forEach { (id, name) ->
                InputChip(
                    selected = true,
                    onClick = { onRemove(id) },
                    label = { Text(name) },
                    trailingIcon = { Icon(HkIcons.Close, contentDescription = "Remove $name", modifier = Modifier.size(16.dp)) },
                )
            }
            TextButton(onClick = onAdd) { Text(addLabel) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManageTemplatesSheet(templates: List<Template>, onDelete: (Template) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 12.dp)) {
            Text("Templates", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            templates.forEach { t ->
                ListRow(
                    title = t.name,
                    subtitle = t.title,
                    trailing = { TextButton(onClick = { onDelete(t) }) { Text("Delete") } },
                )
            }
        }
    }
}

/** A picked file's name and type, falling back to [fallbackName] and a guess from the name. */
private fun describe(context: Context, uri: Uri, fallbackName: String): Pair<String, String> {
    var name: String? = null
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0)
        }
    }
    val finalName = name ?: uri.lastPathSegment?.substringAfterLast('/') ?: fallbackName
    val mime = (if (uri.scheme == "content") context.contentResolver.getType(uri) else null)
        ?: when {
            finalName.endsWith(".pdf", ignoreCase = true) -> "application/pdf"
            finalName.endsWith(".png", ignoreCase = true) -> "image/png"
            else -> "image/jpeg"
        }
    return finalName to mime
}
