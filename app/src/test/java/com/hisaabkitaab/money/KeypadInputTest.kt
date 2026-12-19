package com.hisaabkitaab.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class KeypadInputTest {
    /** Types [keys] from empty text; each char is a key label, "<" is backspace, "C" clears. */
    private fun type(keys: String, from: String = ""): String = keys.fold(from) { text, c ->
        val key = when (c) {
            '<' -> Key.BACKSPACE
            '*' -> Key.TIMES
            '/' -> Key.DIVIDE
            '-' -> Key.MINUS
            else -> Key.entries.first { it.label == c.toString() }
        }
        KeypadInput.press(text, key)
    }

    @Test fun plainNumbers() {
        assertEquals("450", type("450"))
        assertEquals("5", type("05"))
        assertEquals("0.", type("."))
        assertEquals("0.5", type(".5"))
        assertEquals("12.5", type("12.5."))
    }

    @Test fun atMostTwoDecimals() {
        assertEquals("12.34", type("12.345"))
        assertEquals("12.34+5.67", type("12.34+5.678"))
    }

    @Test fun operatorsReplaceEachOther() {
        assertEquals("12×", type("12+*"))
        assertEquals("", type("+"))
        assertEquals("12÷3", type("12/3"))
    }

    @Test fun minusMayStartOrFollowBracket() {
        assertEquals("−5", type("-5"))
        assertEquals("(−5)", type("(-5)"))
        assertEquals("(−", type("(-+"))
        assertEquals("−", type("-+"))
    }

    @Test fun bracketsStayBalanced() {
        assertEquals("12", type("12)"))
        assertEquals("(2+3)×4", type("(2+3)*4"))
        assertEquals("(2+3)", type("(2+3)5"))
        assertEquals("2", type("2("))
        assertEquals("(", type("()"))
    }

    @Test fun percentOnlyAfterANumber() {
        assertEquals("", type("%"))
        assertEquals("2000−10%", type("2000-10%%"))
        assertEquals("2000−10%", type("2000-10%5"))
    }

    @Test fun backspaceAndClear() {
        assertEquals("45", type("450<"))
        assertEquals("", type("450C"))
        assertEquals("", type("<"))
    }

    @Test fun lengthIsCapped() {
        val long = type("1".repeat(60))
        assertEquals(KeypadInput.MAX_LENGTH, long.length)
    }

    @Test fun everythingTypedReadsWithTheCalculator() {
        // Whatever is typed, preview never throws, and finished sums evaluate.
        val samples = listOf("450+120", "(250+80)*2", "2000-10%", "100/3*3", "1.5*2")
        samples.forEach { assertNotNull(it, Calculator.preview(type(it))) }
        assertEquals(570_00L, Calculator.evaluate(type("450+120")))
        assertEquals(1800_00L, Calculator.evaluate(type("2000-10%")))
        assertEquals(100_00L, Calculator.evaluate(type("100/3*3")))
    }

    @Test fun randomPressesNeverBreakThePreview() {
        val rnd = java.util.Random(7)
        repeat(2000) {
            var text = ""
            repeat(rnd.nextInt(30)) { text = KeypadInput.press(text, Key.entries[rnd.nextInt(Key.entries.size)]) }
            Calculator.preview(text) // must not throw
            assert(text.length <= KeypadInput.MAX_LENGTH)
        }
    }
}
