package com.hisaabkitaab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.ui.components.AmountDisplay
import com.hisaabkitaab.ui.components.AmountTone
import com.hisaabkitaab.ui.components.AmountText
import com.hisaabkitaab.ui.components.BucketTile
import com.hisaabkitaab.ui.components.CalculatorKeypad
import com.hisaabkitaab.ui.components.DateChip
import com.hisaabkitaab.ui.components.HkCard
import com.hisaabkitaab.ui.components.ListRow
import com.hisaabkitaab.ui.components.OptionPickerSheet
import com.hisaabkitaab.ui.components.PersonAvatar
import com.hisaabkitaab.ui.components.PickerOption
import com.hisaabkitaab.ui.components.SectionHeader
import com.hisaabkitaab.ui.components.SubScreenTopBar
import com.hisaabkitaab.ui.components.rowAmountStyle
import com.hisaabkitaab.ui.icons.BucketIcons
import com.hisaabkitaab.ui.theme.TileHue
import java.time.LocalDate

/**
 * Every shared piece on one screen, for checking the look on a real phone. Debug builds only;
 * it shows sample names and amounts, never the user's data.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesignPreviewScreen(onBack: () -> Unit) {
    var amount by rememberSaveable { mutableStateOf("450+120") }
    var picked by rememberSaveable { mutableStateOf("food") }
    var picking by rememberSaveable { mutableStateOf(false) }
    var dateEpochDay by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar("Design preview", onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionHeader("Category tiles")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BucketIcons.all.keys.forEachIndexed { i, key -> BucketTile(key, null, i.toLong()) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TileHue.entries.forEach { BucketTile("tag", it.code, 0) }
                BucketTile("bag", "#7FD1AE", 0)
                BucketTile("gift", "#F5A623", 0)
            }
            SectionHeader("Rows and amounts")
            HkCard {
                ListRow(
                    "Groceries", subtitle = "Food · 14 Dec",
                    leading = { BucketTile("groceries", "peach", 1) },
                    trailing = { AmountText(124_300_00, style = rowAmountStyle()) },
                )
                ListRow(
                    "A friend", subtitle = "Dinner, 16 Dec",
                    leading = { PersonAvatar("A friend", 2) },
                    trailing = {
                        Column(horizontalAlignment = Alignment.End) {
                            AmountText(400_00, style = rowAmountStyle(), tone = AmountTone.OWED_TO_YOU, spokenSuffix = "owes you")
                            Text("owes you", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
                ListRow(
                    "Another friend", subtitle = "Movie, 18 Dec",
                    leading = { PersonAvatar("Another friend", 5) },
                    trailing = {
                        Column(horizontalAlignment = Alignment.End) {
                            AmountText(750_50, style = rowAmountStyle(), tone = AmountTone.YOU_OWE, spokenSuffix = "you owe")
                            Text("you owe", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
            }
            HkCard(container = MaterialTheme.colorScheme.primaryContainer, contentPadding = PaddingValues(20.dp)) {
                AmountText(23_480_00, style = MaterialTheme.typography.displaySmall)
                AmountText(1_234_567_00, style = MaterialTheme.typography.titleMedium, compact = true)
            }
            SectionHeader("Pickers")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { picking = true }) { Text("Category: $picked") }
                DateChip(LocalDate.ofEpochDay(dateEpochDay), onDateChange = { dateEpochDay = it.toEpochDay() })
            }
            SectionHeader("Calculator")
            AmountDisplay(amount)
            CalculatorKeypad(amount, onTextChange = { amount = it })
        }
    }
    if (picking) {
        OptionPickerSheet(
            title = "Pick a category",
            options = BucketIcons.all.keys.mapIndexed { i, key ->
                PickerOption(key, key.replaceFirstChar { it.uppercase() }, leading = { BucketTile(key, null, i.toLong()) })
            },
            selected = picked,
            onPick = { picked = it; picking = false },
            onDismiss = { picking = false },
        )
    }
}
