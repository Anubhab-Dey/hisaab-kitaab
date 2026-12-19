package com.hisaabkitaab

import android.graphics.Color
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.hisaabkitaab.lock.LockController
import com.hisaabkitaab.ui.lock.Biometric
import com.hisaabkitaab.ui.lock.LocalBiometric
import com.hisaabkitaab.ui.lock.LocalLock
import com.hisaabkitaab.ui.lock.LockScreen
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.app.AppContainer
import com.hisaabkitaab.app.AppServices
import com.hisaabkitaab.app.HisaabApp
import com.hisaabkitaab.app.StartState
import com.hisaabkitaab.ui.shell.AppShell
import com.hisaabkitaab.ui.theme.HisaabKitaabTheme
import com.hisaabkitaab.ui.theme.isDark
import kotlinx.coroutines.launch

/**
 * The one activity. A FragmentActivity because the phone's fingerprint prompt needs one. It tells
 * the app lock when the app leaves and comes back, and when it opens a picker or the camera.
 */
class MainActivity : FragmentActivity() {
    private val container: AppContainer get() = (application as HisaabApp).container
    private val lock: LockController? get() = (container.state.value as? StartState.Ready)?.services?.lock

    private val biometric = object : Biometric {
        override fun canUse(): Boolean =
            BiometricManager.from(this@MainActivity).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

        override fun prompt(title: String, subtitle: String, onSuccess: () -> Unit) {
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            }
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButtonText("Use PIN")
                .setAllowedAuthenticators(BIOMETRIC_STRONG)
                .build()
            BiometricPrompt(this@MainActivity, ContextCompat.getMainExecutor(this@MainActivity), callback).authenticate(info)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val version = versionName()
        setContent {
            val start by container.state.collectAsState()
            when (val s = start) {
                StartState.Opening -> StartScreen(problem = null)
                is StartState.Failed -> StartScreen(problem = s.message)
                is StartState.Ready -> ReadyApp(s.services, version)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lock?.onForeground()
        container.runUpkeepIfDue()
    }

    override fun onStop() {
        super.onStop()
        // Turning the phone recreates the activity; that is not leaving the app.
        if (!isChangingConfigurations) lock?.onBackground()
    }

    /**
     * Every picker and the camera start here (the activity-result launchers call it), so coming
     * back from one the app opened itself does not lock it at once (LockTiming.TRIP_GRACE_MILLIS).
     */
    @Deprecated("Called by the activity-result launchers")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        lock?.expectReturn()
        @Suppress("DEPRECATION")
        super.startActivityForResult(intent, requestCode, options)
    }

    @Composable
    private fun ReadyApp(services: AppServices, version: String) {
        val settings by services.settings.settings.collectAsState(initial = null)
        val current = settings ?: return StartScreen(problem = null)
        val dark = current.theme.isDark()
        DisposableEffect(dark) {
            val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
            else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            onDispose {}
        }
        LaunchedEffect(services) {
            withFrameNanos { } // the first screen has drawn
            container.confirmStarted(services)
            container.runUpkeepIfDue()
        }
        val lock = services.lock
        val locked by lock.appLocked.collectAsState()
        val lockSettings by lock.settings.collectAsState(initial = null)
        val hideInRecents = lockSettings?.locksApp == true
        DisposableEffect(hideInRecents) {
            // The app switcher would otherwise keep a picture of the last screen while locked.
            if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!hideInRecents)
            onDispose {}
        }
        // The shell's own saved state (tab stacks, an open sheet) waits here while the app is
        // locked, so unlocking returns exactly where you were.
        val shellState = rememberSaveableStateHolder()
        HisaabKitaabTheme(dark = dark, amountFormat = current.amountFormat) {
          CompositionLocalProvider(LocalLock provides lock, LocalBiometric provides biometric) {
            when (locked) {
            null -> StartScreen(problem = null)
            true -> LockScreen(lock, biometric)
            false -> shellState.SaveableStateProvider("shell") {
            AppShell(
                settings = current,
                onThemeChange = { choice -> container.scope.launch { services.settings.setTheme(choice) } },
                onNumberStyleChange = { style -> container.scope.launch { services.settings.setNumberStyle(style) } },
                onCalendarChange = { prefs -> container.scope.launch { services.settings.setCalendar(prefs) } },
                versionName = version,
                showDesignPreview = BuildConfig.DEBUG,
                entryData = services.entries,
                txnData = services.txns,
                manageData = services.manage,
                homeData = services.home,
                dataCare = services.care,
            )
            }
            }
          }
        }
    }

    private fun versionName(): String = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
}

/** Shown for the moment the data takes to open, or if it cannot open. */
@Composable
private fun StartScreen(problem: String?) {
    HisaabKitaabTheme(dark = true) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Hisaab Kitaab", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
            if (problem != null) {
                Text(
                    "Your data could not be opened, and nothing was changed. Close the app and open it again.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp),
                )
                Text(
                    problem,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}
