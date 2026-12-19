package com.hisaabkitaab

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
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

class MainActivity : ComponentActivity() {
    private val container: AppContainer get() = (application as HisaabApp).container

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
        container.runUpkeepIfDue()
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
        HisaabKitaabTheme(dark = dark, amountFormat = current.amountFormat) {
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
