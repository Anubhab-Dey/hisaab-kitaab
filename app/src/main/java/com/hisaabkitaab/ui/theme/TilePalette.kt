package com.hisaabkitaab.ui.theme

import com.hisaabkitaab.data.db.Coded

/**
 * The soft tinted tiles behind category, account and person icons (peach food, sky household,
 * lilac clothes...). Pure ARGB maths so it is tested on the JVM.
 *
 * A bucket's stored `colour` may be one of these hue codes, or any "#RRGGBB" the user picked.
 * A hue gets hand-tuned pairs; a hex colour gets a derived pair. With no colour, the hue comes
 * from the bucket id, so the same category always gets the same tint.
 */
enum class TileHue(
    override val code: String,
    private val darkBg: Long, private val darkFg: Long,
    private val lightBg: Long, private val lightFg: Long,
) : Coded {
    PEACH("peach", 0xFF3A2A1F, 0xFFF4B183, 0xFFFBE6D6, 0xFF8A4A1C),
    SKY("sky", 0xFF1D2C3A, 0xFF8EC5F0, 0xFFDCEBF8, 0xFF1F5A8A),
    LILAC("lilac", 0xFF33223A, 0xFFE3A6EE, 0xFFF3E0F6, 0xFF74348A),
    MINT("mint", 0xFF1E3B32, 0xFF8FD9BE, 0xFFD5F0E5, 0xFF1C6B51),
    YELLOW("yellow", 0xFF35301B, 0xFFEBD27C, 0xFFF6EDC8, 0xFF6B570E),
    ROSE("rose", 0xFF40233A, 0xFFF2A7C3, 0xFFF8DDE7, 0xFF8A2E52),
    BLUE("blue", 0xFF21344D, 0xFFA9CCF5, 0xFFDDE8F8, 0xFF2A4E86),
    GREY("grey", 0xFF26302C, 0xFFA4B0AA, 0xFFE6EBE8, 0xFF4B5753),
    ;

    fun pair(dark: Boolean): TileArgb =
        if (dark) TileArgb(darkBg.toInt(), darkFg.toInt()) else TileArgb(lightBg.toInt(), lightFg.toInt())

    companion object {
        /** Hues handed out to things with no colour of their own (grey is kept for "other"). */
        val rotation = listOf(PEACH, SKY, LILAC, MINT, YELLOW, ROSE, BLUE)

        fun forSeed(seed: Long): TileHue = rotation[Math.floorMod(seed, rotation.size.toLong()).toInt()]
    }
}

/** Background and ink of one tile, as ARGB ints. */
data class TileArgb(val background: Int, val content: Int)

object TilePalette {
    private const val DARK_CARD = 0xFF181E1C.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()

    fun resolve(colour: String?, seed: Long, dark: Boolean): TileArgb {
        val text = colour?.trim().orEmpty()
        TileHue.entries.firstOrNull { it.code.equals(text, ignoreCase = true) }?.let { return it.pair(dark) }
        parseHex(text)?.let { return fromHex(it, dark) }
        return TileHue.forSeed(seed).pair(dark)
    }

    /** "#RRGGBB" (or "RRGGBB") to opaque ARGB; anything else is null. */
    fun parseHex(text: String): Int? {
        val hex = text.removePrefix("#")
        if (hex.length != 6 || hex.any { it !in "0123456789abcdefABCDEF" }) return null
        return (0xFF000000 or hex.toLong(16)).toInt()
    }

    /**
     * Dark: the colour itself as ink on an 18% wash of it over the card. Light: the colour
     * darkened to 55% as ink, on a 22% wash of it over white. Keeps any user colour calm.
     */
    private fun fromHex(argb: Int, dark: Boolean): TileArgb =
        if (dark) TileArgb(mix(argb, DARK_CARD, 0.18), argb)
        else TileArgb(mix(argb, WHITE, 0.22), mix(argb, BLACK, 0.55))

    /** [amount] of [a] over (1 - [amount]) of [b], per channel, opaque. */
    fun mix(a: Int, b: Int, amount: Double): Int {
        fun ch(c: Int, shift: Int) = (c shr shift) and 0xFF
        fun blend(shift: Int) = Math.round(ch(a, shift) * amount + ch(b, shift) * (1 - amount)).toInt()
        return (0xFF shl 24) or (blend(16) shl 16) or (blend(8) shl 8) or blend(0)
    }
}
