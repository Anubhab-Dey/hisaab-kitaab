package com.hisaabkitaab.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculatorTest {
    private fun eval(s: String) = Calculator.evaluate(s)

    private fun fails(s: String) {
        try {
            eval(s)
        } catch (_: CalculatorException) {
            return
        }
        throw AssertionError("\"$s\" should be refused")
    }

    @Test fun plainAmounts() {
        assertEquals(450_00L, eval("450"))
        assertEquals(1_23_456_70L, eval("₹1,23,456.7"))
        assertEquals(50L, eval(".5"))
        assertEquals(-50_00L, eval("-50"))
    }

    @Test fun arithmeticWithPrecedenceAndBrackets() {
        assertEquals(570_00L, eval("450+120"))
        assertEquals(400_00L, eval("1,200/3"))
        assertEquals(660_00L, eval("(250+80)*2"))
        assertEquals(410_00L, eval("250+80*2"))
        assertEquals(100_00L, eval("100/3*3")) // exact until the end
        assertEquals(33_33L, eval("100/3"))
        assertEquals(66_67L, eval("200/3")) // half up
        assertEquals(30_00L, eval("10 − 2 × 5 + 6 ÷ 0.2"))
        assertEquals(-30_00L, eval("-(10+20)"))
        assertEquals(15_00L, eval("10--5"))
    }

    @Test fun percentLikeAPhoneCalculator() {
        assertEquals(1_800_00L, eval("2000-10%"))
        assertEquals(2_360_00L, eval("2000+18%"))
        assertEquals(360_00L, eval("2000*18%"))
        assertEquals(5_00L, eval("5%*100"))
        assertEquals(1_00L, eval("100%"))
    }

    @Test fun paiseRoundHalfUpOnce() {
        assertEquals(1L, eval("0.005"))
        assertEquals(0L, eval("0.004"))
        assertEquals(-1L, eval("-0.005"))
    }

    @Test fun badInputIsRefusedPlainly() {
        listOf("", "  ", "12+", "(5", "5)", "1..2", "abc", "5/0", "5/(2-2)", "%", "*5", "1 2")
            .forEach { fails(it) }
        fails("1000000000000000") // over a lakh crore
    }

    @Test fun previewIgnoresWhatIsStillBeingTyped() {
        assertEquals(570_00L, Calculator.preview("450+120+"))
        assertEquals(450_00L, Calculator.preview("450*("))
        assertEquals(660_00L, Calculator.preview("(250+80)*2"))
        assertEquals(330_00L, Calculator.preview("(250+80"))
        assertNull(Calculator.preview("5/0"))
        assertNull(Calculator.preview(""))
    }

    @Test fun knowsWhenTextIsASum() {
        assertTrue(Calculator.isExpression("450+120"))
        assertFalse(Calculator.isExpression("1,200"))
        assertFalse(Calculator.isExpression("-50"))
    }
}
