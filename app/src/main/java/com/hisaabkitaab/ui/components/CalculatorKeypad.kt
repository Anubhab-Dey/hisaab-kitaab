package com.hisaabkitaab.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.money.AmountSpeech
import com.hisaabkitaab.money.Calculator
import com.hisaabkitaab.money.Key
import com.hisaabkitaab.money.KeypadInput
import com.hisaabkitaab.ui.icons.HkIcons
import com.hisaabkitaab.ui.theme.LocalAmountFormat
import com.hisaabkitaab.ui.theme.TABULAR_FIGURES

private val ROWS = listOf(
    listOf(Key.CLEAR, Key.OPEN, Key.CLOSE, Key.DIVIDE),
    listOf(Key.D7, Key.D8, Key.D9, Key.TIMES),
    listOf(Key.D4, Key.D5, Key.D6, Key.MINUS),
    listOf(Key.D1, Key.D2, Key.D3, Key.PLUS),
    listOf(Key.PERCENT, Key.D0, Key.DOT, Key.BACKSPACE),
)

/** What TalkBack says for each key that is not a plain digit. */
private fun spokenKey(key: Key): String = when (key) {
    Key.DOT -> "point"
    Key.PLUS -> "plus"
    Key.MINUS -> "minus"
    Key.TIMES -> "times"
    Key.DIVIDE -> "divided by"
    Key.PERCENT -> "percent"
    Key.OPEN -> "open bracket"
    Key.CLOSE -> "close bracket"
    Key.BACKSPACE -> "Delete"
    Key.CLEAR -> "Clear"
    else -> key.label
}

/**
 * The amount as typed, large, with the worked-out answer under it when the text is a sum
 * ("450+120" shows "= ₹570.00"). TalkBack announces the answer as it changes.
 */
@Composable
fun AmountDisplay(text: String, modifier: Modifier = Modifier) {
    val format = LocalAmountFormat.current
    val preview = Calculator.preview(text)
    val isSum = Calculator.isExpression(text)
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("₹", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text.ifEmpty { "0" },
                style = MaterialTheme.typography.displayMedium.merge(TextStyle(fontFeatureSettings = TABULAR_FIGURES)),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics {
                    contentDescription = if (text.isEmpty()) "Amount, empty" else "Amount, $text"
                },
            )
        }
        if (isSum) {
            val shown = preview?.let { "= " + format.format(it) } ?: "…"
            Text(
                shown,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = preview?.let { "equals " + AmountSpeech.spoken(it) } ?: "not finished"
                },
            )
        }
    }
}

/**
 * The calculator keypad used in every amount field. Each press goes through [KeypadInput], so
 * the text always stays something [Calculator] can read. Keys are at least 56 dp tall and grow
 * with the phone's text size.
 */
@Composable
fun CalculatorKeypad(
    text: String,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ROWS.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    val onClick = { onTextChange(KeypadInput.press(text, key)) }
                    val keyModifier = Modifier.weight(1f).heightIn(min = 56.dp)
                        .semantics { contentDescription = spokenKey(key) }
                    val isOperator = !key.isDigit && key != Key.DOT
                    if (isOperator) {
                        FilledTonalButton(onClick = onClick, modifier = keyModifier, shape = MaterialTheme.shapes.medium) {
                            KeyFace(key)
                        }
                    } else {
                        TextButton(onClick = onClick, modifier = keyModifier, shape = MaterialTheme.shapes.medium) {
                            KeyFace(key)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyFace(key: Key) {
    if (key == Key.BACKSPACE) {
        Icon(HkIcons.Backspace, contentDescription = null)
    } else {
        Text(key.label, style = MaterialTheme.typography.headlineSmall)
    }
}
