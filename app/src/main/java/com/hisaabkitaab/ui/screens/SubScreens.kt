package com.hisaabkitaab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.settings.ThemeChoice
import com.hisaabkitaab.ui.components.EmptyState
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.nav.LaterFeature

private data class ThemeOption(val choice: ThemeChoice, val title: String, val subtitle: String)

private val themeOptions = listOf(
    ThemeOption(ThemeChoice.DARK, "Dark", "The default. Calm in any light."),
    ThemeOption(ThemeChoice.LIGHT, "Light", "Dark text on a pale ground."),
    ThemeOption(ThemeChoice.FOLLOW_PHONE, "Follow the phone", "Dark or light, as the phone's own setting is."),
)

/** Dark, light or follow the phone. Saved in the database, so a backup keeps it. */
@Composable
fun AppearanceScreen(theme: ThemeChoice, onThemeChange: (ThemeChoice) -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar("Appearance", onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HkCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), modifier = Modifier.selectableGroup()) {
                themeOptions.forEach { option ->
                    val selected = option.choice == theme
                    ListRow(
                        title = option.title,
                        subtitle = option.subtitle,
                        modifier = Modifier.selectable(selected, role = Role.RadioButton) { onThemeChange(option.choice) },
                        leading = {
                            Icon(
                                when (option.choice) {
                                    ThemeChoice.DARK -> HkIcons.Moon
                                    ThemeChoice.LIGHT -> HkIcons.Sun
                                    ThemeChoice.FOLLOW_PHONE -> HkIcons.Phone
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        },
                        trailing = { RadioButton(selected = selected, onClick = null) },
                    )
                }
            }
        }
    }
}

/** Where a row leads to a part that a later build adds. */
@Composable
fun LaterScreen(feature: LaterFeature, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(feature.title, onBack)
        EmptyState(
            icon = HkIcons.Info,
            title = "Arrives in an upcoming build",
            body = "This part is planned for phase 1 and is being built in order. Nothing here yet.",
        )
    }
}
