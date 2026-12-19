package com.hisaabkitaab.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import com.hisaabkitaab.money.AmountFormat
import com.hisaabkitaab.money.AmountSpeech
import com.hisaabkitaab.ui.theme.HkTheme
import com.hisaabkitaab.ui.theme.LocalAmountFormat
import com.hisaabkitaab.ui.theme.TABULAR_FIGURES

/**
 * What an amount means for its colour. Facts only: nothing is ever red, and spending is not
 * coloured as bad.
 */
enum class AmountTone {
    /** Plain text colour. Most amounts. */
    NEUTRAL,

    /** Someone owes you (mint). */
    OWED_TO_YOU,

    /** You owe someone (amber). */
    YOU_OWE,
}

/**
 * An amount in paise, written in the user's number style ([LocalAmountFormat]) with equal-width
 * digits. TalkBack hears a plain spoken form ("1200 rupees 50 paise"), plus [spokenSuffix]
 * when the colour carries meaning ("owes you").
 */
@Composable
fun AmountText(
    paise: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    tone: AmountTone = AmountTone.NEUTRAL,
    compact: Boolean = false,
    plusSign: Boolean = false,
    color: Color = Color.Unspecified,
    spokenSuffix: String? = null,
) {
    val format: AmountFormat = LocalAmountFormat.current.copy(compact = compact, plusSign = plusSign)
    val ink = when {
        color != Color.Unspecified -> color
        tone == AmountTone.OWED_TO_YOU -> HkTheme.colors.owedToYou
        tone == AmountTone.YOU_OWE -> HkTheme.colors.youOwe
        else -> Color.Unspecified
    }
    val spoken = buildString {
        if (plusSign && paise > 0) append("plus ")
        append(AmountSpeech.spoken(paise))
        if (spokenSuffix != null) append(", ").append(spokenSuffix)
    }
    Text(
        text = format.format(paise),
        modifier = modifier.semantics { contentDescription = spoken },
        style = style.merge(TextStyle(fontFeatureSettings = TABULAR_FIGURES)),
        color = ink,
        maxLines = 1,
    )
}

/** The default style for amounts in rows: the row title size, a little bolder. */
@Composable
fun rowAmountStyle(): TextStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
