package com.hisaabkitaab.ui.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.lock.LockController
import com.hisaabkitaab.lock.PinCheck
import com.hisaabkitaab.lock.PinRules
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.theme.HkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The app lock, for screens that offer "Show private accounts" and the lock settings. Null in tests without data. */
val LocalLock = staticCompositionLocalOf<LockController?> { null }

/** The phone's fingerprint prompt, or null where there is none (tests, phones without a fingerprint). */
val LocalBiometric = staticCompositionLocalOf<Biometric?> { null }

/** Asks the phone to confirm a fingerprint. The activity provides it ([LocalBiometric]). */
interface Biometric {
    /** Whether a fingerprint (or other strong biometric) is set up on this phone. */
    fun canUse(): Boolean

    /** Shows the phone's prompt; [onSuccess] runs only when it confirmed. */
    fun prompt(title: String, subtitle: String, onSuccess: () -> Unit)
}

private val PAD = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"))

/**
 * Dots for the digits typed, then a number pad with Delete and OK. Digits past the longest PIN
 * are ignored. TalkBack hears how many digits are typed, never which.
 */
@Composable
fun PinPad(
    pin: String,
    onPinChange: (String) -> Unit,
    onDone: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    doneLabel: String = "OK",
) {
    Column(modifier.widthIn(max = 360.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.heightIn(min = 24.dp).semantics {
                contentDescription = if (pin.isEmpty()) "PIN, empty" else "PIN, ${pin.length} ${if (pin.length == 1) "digit" else "digits"} typed"
                liveRegion = LiveRegionMode.Polite
            },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val shown = maxOf(PinRules.MIN, pin.length)
            repeat(shown) { i ->
                val filled = i < pin.length
                Box(
                    Modifier.size(14.dp).background(
                        if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        CircleShape,
                    ),
                )
            }
        }
        Spacer(Modifier.size(4.dp))
        val key = Modifier.heightIn(min = 60.dp)
        PAD.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { d ->
                    TextButton(
                        onClick = { if (pin.length < PinRules.MAX) onPinChange(pin + d) },
                        enabled = enabled,
                        modifier = key.weight(1f),
                    ) { Text(d, style = MaterialTheme.typography.headlineSmall) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = { onPinChange(pin.dropLast(1)) },
                enabled = enabled && pin.isNotEmpty(),
                modifier = key.weight(1f).semantics { contentDescription = "Delete" },
            ) { Icon(HkIcons.Backspace, contentDescription = null) }
            TextButton(
                onClick = { if (pin.length < PinRules.MAX) onPinChange(pin + "0") },
                enabled = enabled,
                modifier = key.weight(1f),
            ) { Text("0", style = MaterialTheme.typography.headlineSmall) }
            FilledTonalButton(
                onClick = onDone,
                enabled = enabled && pin.length >= PinRules.MIN,
                modifier = key.weight(1f),
            ) { Text(doneLabel, style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/** "30 seconds", "2 minutes". */
fun waitWords(seconds: Long): String =
    if (seconds < 60) "$seconds ${if (seconds == 1L) "second" else "seconds"}"
    else ((seconds + 59) / 60).let { "$it ${if (it == 1L) "minute" else "minutes"}" }

/**
 * Typing a PIN that [check] judges. Shows "Wrong PIN" and any wait after too many tries, counting
 * down. [onRight] runs once the PIN was right. [onFingerprint] adds a fingerprint button.
 */
@Composable
fun PinEntry(
    title: String,
    subtitle: String?,
    check: suspend (String) -> PinCheck,
    waitSeconds: () -> Long,
    onRight: () -> Unit,
    modifier: Modifier = Modifier,
    onFingerprint: (() -> Unit)? = null,
) {
    var pin by remember { mutableStateOf("") } // never saved: a PIN does not outlive the screen
    var message by remember { mutableStateOf<String?>(null) }
    var wait by remember { mutableLongStateOf(waitSeconds()) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(wait > 0) {
        while (wait > 0) {
            delay(1000)
            wait = waitSeconds()
        }
    }

    fun submit() {
        if (checking || wait > 0) return
        val typed = pin
        checking = true
        scope.launch {
            try {
                when (val r = check(typed)) {
                    PinCheck.Right -> { message = null; onRight() }
                    is PinCheck.Wrong -> {
                        message = "Wrong PIN"
                        wait = r.waitSeconds
                    }
                    is PinCheck.Wait -> wait = r.seconds
                    PinCheck.NoPin -> { message = null; onRight() }
                }
            } finally {
                pin = ""
                checking = false
            }
        }
    }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        val note = if (wait > 0) "Too many wrong tries. Try again in ${waitWords(wait)}." else message
        Text(
            note ?: " ",
            style = MaterialTheme.typography.bodyMedium,
            color = HkTheme.colors.youOwe,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
        )
        PinPad(pin, onPinChange = { pin = it; message = null }, onDone = ::submit, enabled = !checking && wait == 0L)
        if (onFingerprint != null) {
            OutlinedButton(onClick = onFingerprint, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(HkIcons.Fingerprint, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Use fingerprint")
            }
        }
    }
}

/**
 * The whole screen while the app is locked. Nothing of the app is composed behind it, so no
 * sheet or dialog can show through. Offers the fingerprint at once when it is on.
 */
@Composable
fun LockScreen(lock: LockController, biometric: Biometric?) {
    val fingerprintOn by lock.fingerprint.collectAsState()
    val canFinger = fingerprintOn && biometric?.canUse() == true
    var forgot by rememberSaveable { mutableStateOf(false) }
    val askFinger = { biometric?.prompt("Unlock Hisaab Kitaab", "Confirm it's you") { lock.unlockAppByFingerprint() } }
    LaunchedEffect(canFinger) { if (canFinger) askFinger() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Icon(HkIcons.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            PinEntry(
                title = "Hisaab Kitaab is locked",
                subtitle = "Type your PIN",
                check = lock::unlockApp,
                waitSeconds = lock::waitSeconds,
                onRight = {},
                onFingerprint = if (canFinger) ({ askFinger() }) else null,
            )
            TextButton(onClick = { forgot = true }) { Text("Forgot your PIN?") }
            if (forgot) {
                Text(
                    ForgotPin.TEXT,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

object ForgotPin {
    const val TEXT =
        "There is no way to get a PIN back: the app has no account and nothing leaves your phone. " +
            "If fingerprint unlock is on, use it. Otherwise the only way in is to clear the app's storage " +
            "(Android Settings › Apps › Hisaab Kitaab › Storage), which deletes all its data. " +
            "A backup brings your data back, but it also brings back the PIN it was made with."
}

/**
 * A sheet that asks for the PIN (or fingerprint) before something private: showing private
 * accounts, changing the PIN. [check] decides; [onPassed] runs after a right PIN or fingerprint.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PinSheet(
    title: String,
    subtitle: String?,
    check: suspend (String) -> PinCheck,
    onPassed: () -> Unit,
    onDismiss: () -> Unit,
    onFingerprintPassed: (() -> Unit)? = null,
) {
    val lock = LocalLock.current ?: return
    val biometric = LocalBiometric.current
    val fingerprintOn by lock.fingerprint.collectAsState()
    val finger = biometric?.takeIf { fingerprintOn && onFingerprintPassed != null && it.canUse() }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        PinEntry(
            title = title,
            subtitle = subtitle,
            check = check,
            waitSeconds = lock::waitSeconds,
            onRight = onPassed,
            onFingerprint = finger?.let { b -> { b.prompt(title, "Confirm it's you") { onFingerprintPassed?.invoke() } } },
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
        )
    }
}

/** Asks for the PIN or fingerprint, then shows private accounts. */
@Composable
fun ShowPrivateSheet(onDone: () -> Unit, onDismiss: () -> Unit) {
    val lock = LocalLock.current ?: return
    val scope = rememberCoroutineScope()
    PinSheet(
        title = "Show private accounts",
        subtitle = "They stay hidden again once the app locks.",
        check = lock::showPrivate,
        onPassed = onDone,
        onDismiss = onDismiss,
        onFingerprintPassed = { scope.launch { lock.showPrivateByFingerprint(); onDone() } },
    )
}

/**
 * A thin bar on every screen while private accounts are showing, so it is never forgotten, with
 * Hide. Nothing when they are hidden.
 */
@Composable
fun PrivateShownBar(modifier: Modifier = Modifier) {
    val lock = LocalLock.current ?: return
    val shown by lock.privateShown.collectAsState(false)
    if (!shown) return
    val scope = rememberCoroutineScope()
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(HkIcons.Eye, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(18.dp))
            Text(
                "Private accounts are showing",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
            TextButton(onClick = { scope.launch { lock.hidePrivate() } }) { Text("Hide") }
        }
    }
}

/** A top-bar button: shows private accounts (after the PIN), or hides them. Only once a PIN is set. */
@Composable
fun PrivateToggleButton() {
    val lock = LocalLock.current ?: return
    val settings by lock.settings.collectAsState(null)
    if (settings?.hasPin != true) return
    val shown by lock.privateShown.collectAsState(false)
    var asking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    IconButton(onClick = { if (shown) scope.launch { lock.hidePrivate() } else asking = true }) {
        Icon(
            if (shown) HkIcons.EyeOff else HkIcons.Eye,
            contentDescription = if (shown) "Hide private accounts" else "Show private accounts",
        )
    }
    if (asking) ShowPrivateSheet(onDone = { asking = false }, onDismiss = { asking = false })
}
