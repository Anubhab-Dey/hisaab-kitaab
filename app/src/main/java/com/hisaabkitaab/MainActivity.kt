package com.hisaabkitaab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.ui.theme.HisaabKitaabTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HisaabKitaabTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
                    Welcome(versionName(), Modifier.padding(padding))
                }
            }
        }
    }
}

private fun ComponentActivity.versionName(): String =
    packageManager.getPackageInfo(packageName, 0).versionName ?: ""

@Composable
private fun Welcome(version: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Hisaab Kitaab", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Version $version",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(showBackground = true)
private fun ComponentActivity.versionName(): String =
    packageManager.getPackageInfo(packageName, 0).versionName ?: ""

@Composable
private fun WelcomePreview() {
    HisaabKitaabTheme { Welcome("0.1.0") }
}
