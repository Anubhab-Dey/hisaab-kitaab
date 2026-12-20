package com.hisaabkitaab.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hisaabkitaab.ui.icons.BucketIcons
import com.hisaabkitaab.ui.theme.HkTheme
import com.hisaabkitaab.ui.theme.TileArgb
import com.hisaabkitaab.ui.theme.TilePalette

@Composable
private fun tileColors(colour: String?, seed: Long): TileArgb {
    val dark = HkTheme.colors.isDark
    return remember(colour, seed, dark) { TilePalette.resolve(colour, seed, dark) }
}

/**
 * The soft tinted square behind a category or account icon. [icon] and [colour] are the values
 * stored on the bucket; [seed] (its id) picks a steady tint when it has no colour. Decorative:
 * the row it sits in carries the name for TalkBack.
 */
@Composable
fun BucketTile(
    icon: String?,
    colour: String?,
    seed: Long,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    val c = tileColors(colour, seed)
    Box(
        modifier.size(size).background(Color(c.background), RoundedCornerShape(size * 0.3f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            BucketIcons.forKey(icon),
            contentDescription = null,
            tint = Color(c.content),
            modifier = Modifier.size(size * 0.5f),
        )
    }
}

/** A round tile with a person's first letter, tinted like a category tile. */
@Composable
fun PersonAvatar(
    name: String,
    seed: Long,
    modifier: Modifier = Modifier,
    colour: String? = null,
    size: Dp = 40.dp,
) {
    val c = tileColors(colour, seed)
    // Sized to the tile, not the phone's text size, so the letter never spills out of it. The line
    // height must be fixed too: the inherited one is in sp and grew past the tile at 2x text
    // (AccessibilityTest, decision 0013).
    val fixedSp = with(LocalDensity.current) { (size * 0.38f).toSp() }
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier.size(size).background(Color(c.background), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial, color = Color(c.content), fontWeight = FontWeight.SemiBold, fontSize = fixedSp, lineHeight = fixedSp)
    }
}
