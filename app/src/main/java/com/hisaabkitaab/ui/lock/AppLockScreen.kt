package com.hisaabkitaab.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.lock.LockDelay
import com.hisaabkitaab.lock.LockException
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.components.MenuRow
import com.hisaabkitaab.ui.components.OptionPickerSheet
import com.hisaabkitaab.ui.components.PickerOption
import com.hisaabkitaab.ui.components.SectionHeader
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.txns.LocalMessenger
import kotlinx.coroutines.launch

/** Which sheet the App lock screen has open. Saved by name, so turning the phone keeps it. */
private enum class LockStep { NONE, NEW_PIN, CHECK_TO_CHANGE, CHANGE_PIN, CHECK_TO_REMOVE, DELAY, SHOW_PRIVATE }

/**
 * More › App lock: set a PIN, lock when the app opens, how soon it locks again, fingerprint,
 * show or hide private accounts, change or turn off the PIN (decision 0012).
 */
@Composable
fun AppLockScreen(onBack: () -> Unit) {
    val lock = LocalLock.current
    val biometric = LocalBiometric.current
    val messenger = LocalMessenger.current
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar("App lock", onBack)
        if (lock == null) {
            EmptyState(HkIcons.Lock, "Not available here", "The app lock needs your data open.")
            return@Column
        }
        val settings by lock.settings.collectAsState(initial = null)
        val shown by lock.privateShown.collectAsState(initial = false)
        val fingerprint by lock.fingerprint.collectAsState()
        val s = settings ?: return@Column
        var step by rememberSaveable { mutableStateOf(LockStep.NONE) }

        fun act(done: String?, block: suspend () -> Unit) {
            scope.launch {
                try {
                    block()
                    if (done != null) messenger.show(done, null)
                } catch (e: LockException) {
                    messenger.show(e.message ?: "Could not change the lock", null)
                }
            }
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (!s.hasPin) {
                Text(
                    "A PIN of 4 to 8 digits locks the app when it opens, and keeps the accounts you mark private hidden until you show them. You can add your fingerprint after.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Button(onClick = { step = LockStep.NEW_PIN }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Set a PIN") }
            } else {
                HkCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                    ListRow(
                        title = "Lock when the app opens",
                        subtitle = "Ask for the PIN each time you open the app",
                        trailing = { Switch(checked = s.lockOnOpen, onCheckedChange = null) },
                        onClick = { act(null) { lock.setLockOnOpen(!s.lockOnOpen) } },
                    )
                    ListRow(
                        title = "Lock again",
                        subtitle = "${s.delay.label} away. Private accounts hide again too.",
                        onClick = { step = LockStep.DELAY },
                    )
                    if (biometric?.canUse() == true) {
                        ListRow(
                            title = "Unlock with fingerprint",
                            subtitle = "On this phone only. A restored backup needs it turned on again.",
                            trailing = { Switch(checked = fingerprint, onCheckedChange = null) },
                            onClick = {
                                if (fingerprint) lock.setFingerprint(false)
                                else biometric.prompt("Turn on fingerprint unlock", "Confirm it's you") { lock.setFingerprint(true) }
                            },
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader("Private accounts")
                    HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        if (shown) {
                            MenuRow(HkIcons.EyeOff, "Hide private accounts", "They are showing now") { act(null) { lock.hidePrivate() } }
                        } else {
                            MenuRow(HkIcons.Eye, "Show private accounts", "Asks for your PIN or fingerprint") { step = LockStep.SHOW_PRIVATE }
                        }
                    }
                    Text(
                        "To make an account private, open it in More › Accounts and edit it. Private accounts and every transaction that touches them stay out of Home, lists, search and totals until you show them.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader("PIN")
                    HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        MenuRow(HkIcons.Edit, "Change PIN", null) { step = LockStep.CHECK_TO_CHANGE }
                        MenuRow(HkIcons.Close, "Turn off the PIN", "Also turns off the lock and fingerprint") { step = LockStep.CHECK_TO_REMOVE }
                    }
                }
                Text(
                    ForgotPin.TEXT,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        val close = { step = LockStep.NONE }
        when (step) {
            LockStep.NONE -> {}
            LockStep.NEW_PIN, LockStep.CHANGE_PIN -> NewPinSheet(
                onDone = { pin ->
                    val changing = step == LockStep.CHANGE_PIN
                    close()
                    act(if (changing) "PIN changed" else "PIN set. The app now locks when it opens") { lock.setPin(pin) }
                },
                onDismiss = close,
            )
            LockStep.CHECK_TO_CHANGE -> PinSheet(
                title = "Type your current PIN",
                subtitle = null,
                check = lock::checkPin,
                onPassed = { step = LockStep.CHANGE_PIN },
                onDismiss = close,
            )
            LockStep.CHECK_TO_REMOVE -> PinSheet(
                title = "Type your PIN to turn it off",
                subtitle = null,
                check = lock::checkPin,
                onPassed = { close(); act("PIN turned off") { lock.removePin() } },
                onDismiss = close,
            )
            LockStep.SHOW_PRIVATE -> ShowPrivateSheet(onDone = close, onDismiss = close)
            LockStep.DELAY -> OptionPickerSheet(
                title = "Lock again after",
                options = LockDelay.entries.map { PickerOption(it, it.label) },
                selected = s.delay,
                onPick = { d -> close(); act(null) { lock.setDelay(d) } },
                onDismiss = close,
            )
        }
    }
}

/** Choose a new PIN, then type it again. [onDone] gets it only when both match. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewPinSheet(onDone: (String) -> Unit, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var first by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (first == null) "Choose a PIN" else "Type it again",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                if (first == null) "4 to 8 digits. Pick one others would not guess." else "To be sure it is the one you meant.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                problem ?: " ",
                style = MaterialTheme.typography.bodyMedium,
                color = com.hisaabkitaab.ui.theme.HkTheme.colors.youOwe,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            )
            PinPad(
                pin = pin,
                onPinChange = { pin = it; problem = null },
                onDone = {
                    val chosen = first
                    when {
                        chosen == null -> { first = pin; pin = "" }
                        chosen == pin -> onDone(pin)
                        else -> { first = null; pin = ""; problem = "They did not match. Choose a PIN again." }
                    }
                },
                enabled = true,
                doneLabel = if (first == null) "Next" else "OK",
            )
        }
    }
}
