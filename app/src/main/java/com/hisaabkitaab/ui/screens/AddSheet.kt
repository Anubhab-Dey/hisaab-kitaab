package com.hisaabkitaab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.ui.components.AmountDisplay
import com.hisaabkitaab.ui.components.CalculatorKeypad
import com.hisaabkitaab.ui.components.DateChip
import com.hisaabkitaab.ui.icons.HkIcons
import java.time.LocalDate

private val KINDS = listOf("Spent", "Received", "Transfer")

/**
 * The Add sheet's frame: kind, amount with the calculator keypad, date. Saving, accounts,
 * categories, people and splits are thread 5; until then Save stays off and says so.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSheet(onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var kind by rememberSaveable { mutableIntStateOf(0) }
    var amount by rememberSaveable { mutableStateOf("") }
    var dateEpochDay by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        // The header stays put while the rest scrolls, so Close and Save are always in reach.
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDismiss) { Icon(HkIcons.Close, contentDescription = "Close") }
            Text(
                "New transaction",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Button(onClick = {}, enabled = false) { Text("Save") }
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                KINDS.forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = kind == i,
                        onClick = { kind = i },
                        shape = SegmentedButtonDefaults.itemShape(i, KINDS.size),
                    ) { Text(label) }
                }
            }
            AmountDisplay(amount)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateChip(LocalDate.ofEpochDay(dateEpochDay), onDateChange = { dateEpochDay = it.toEpochDay() })
            }
            CalculatorKeypad(amount, onTextChange = { amount = it })
            Text(
                "Saving arrives in the next build. The keypad already works out sums like 450+120.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
