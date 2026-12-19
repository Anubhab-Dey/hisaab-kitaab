package com.hisaabkitaab.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TilePaletteTest {
    @Test fun hueCodesUseTheTunedPairs() {
        assertEquals(TileArgb(0xFF3A2A1F.toInt(), 0xFFF4B183.toInt()), TilePalette.resolve("peach", 0, dark = true))
        assertEquals(TileArgb(0xFFFBE6D6.toInt(), 0xFF8A4A1C.toInt()), TilePalette.resolve(" PEACH ", 0, dark = false))
    }

    @Test fun hexColoursAreDerived() {
        val dark = TilePalette.resolve("#7FD1AE", 0, dark = true)
        assertEquals(0xFF7FD1AE.toInt(), dark.content)
        assertEquals(TilePalette.mix(0xFF7FD1AE.toInt(), 0xFF181E1C.toInt(), 0.18), dark.background)
        val light = TilePalette.resolve("7fd1ae", 0, dark = false)
        assertEquals(TilePalette.mix(0xFF7FD1AE.toInt(), 0xFF000000.toInt(), 0.55), light.content)
    }

    @Test fun noOrBadColourUsesASteadyHueFromTheSeed() {
        assertEquals(TileHue.forSeed(3).pair(true), TilePalette.resolve(null, 3, dark = true))
        assertEquals(TileHue.forSeed(3).pair(true), TilePalette.resolve("not a colour", 3, dark = true))
        assertEquals(TileHue.forSeed(-4), TileHue.forSeed(-4)) // negative ids do not crash
        assertEquals(TileHue.rotation[0], TileHue.forSeed(TileHue.rotation.size.toLong()))
    }

    @Test fun parseHex() {
        assertEquals(0xFF102030.toInt(), TilePalette.parseHex("#102030"))
        assertNull(TilePalette.parseHex("#12345"))
        assertNull(TilePalette.parseHex("#GG0000"))
    }

    @Test fun mixIsPerChannel() {
        assertEquals(0xFF808080.toInt(), TilePalette.mix(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0.5))
        assertEquals(0xFF000000.toInt(), TilePalette.mix(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0.0))
        assertEquals(0xFFFFFFFF.toInt(), TilePalette.mix(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 1.0))
    }

    /** Hue codes are stored in category rows; they must never change. */
    @Test fun hueCodesAreFixed() {
        assertEquals(
            listOf("peach", "sky", "lilac", "mint", "yellow", "rose", "blue", "grey"),
            TileHue.entries.map { it.code },
        )
    }
}
