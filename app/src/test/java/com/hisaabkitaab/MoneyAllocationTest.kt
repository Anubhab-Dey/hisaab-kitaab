package com.hisaabkitaab

import com.hisaabkitaab.data.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MoneyAllocationTest {
    @Test fun hundredRupeesThreeWaysGivesTheExtraPaisaToTheFirst() {
        assertEquals(listOf(3334L, 3333L, 3333L), Money.splitEqually(10_000, 3))
    }

    @Test fun leftoverPaiseGoToTheLargestRemainders() {
        // 100 by 1:2:3 -> exact shares 16.67, 33.33, 50.00 -> 17, 33, 50.
        assertEquals(listOf(17L, 33L, 50L), Money.allocate(100, listOf(1, 2, 3)))
    }

    @Test fun negativeTotalsSplitTheSameWayWithNegativeParts() {
        assertEquals(listOf(-3334L, -3333L, -3333L), Money.splitEqually(-10_000, 3))
    }

    @Test fun zeroWeightGetsNothing() {
        assertEquals(listOf(0L, 5L, 5L), Money.allocate(10, listOf(0, 1, 1)))
        assertEquals(listOf(0L, 1L), Money.allocate(1, listOf(0, 5)))
    }

    @Test fun badInputsAreRefused() {
        assertThrows(IllegalArgumentException::class.java) { Money.allocate(100, emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { Money.allocate(100, listOf(0, 0)) }
        assertThrows(IllegalArgumentException::class.java) { Money.allocate(100, listOf(1, -1)) }
        assertThrows(IllegalArgumentException::class.java) { Money.splitEqually(100, 0) }
    }

    @Test fun thousandsOfRandomSplitsAlwaysAddUpToThePaisa() {
        val random = Random(20261219)
        repeat(5_000) {
            val total = random.nextLong(-10_000_000_00L, 10_000_000_00L)
            val weights = List(random.nextInt(1, 12)) { random.nextLong(0, 1_000) }
                .let { if (it.all { w -> w == 0L }) it + 1L else it }
            val parts = Money.allocate(total, weights)
            assertEquals(total, parts.sum())
            // Every part is within one paisa of its exact share.
            val weightSum = weights.sum().toDouble()
            parts.zip(weights).forEach { (part, w) ->
                val exact = total * (w / weightSum)
                assertTrue("part $part vs exact $exact", kotlin.math.abs(part - exact) < 1.0 + 1e-6)
            }
        }
    }

    @Test fun hugeAmountsDoNotOverflowWhileSplitting() {
        val total = Long.MAX_VALUE - 1
        assertEquals(total, Money.allocate(total, listOf(999_999, 1, 7)).sum())
    }

    @Test fun parsesTypedRupees() {
        assertEquals(12_345_670L, Money.parseInr("1,23,456.7"))
        assertEquals(-5_000L, Money.parseInr("-50"))
        assertEquals(150L, Money.parseInr("₹ 1.50"))
        assertEquals(150L, Money.parseInr("1.500"))
        assertThrows(IllegalArgumentException::class.java) { Money.parseInr("1.005") }
        assertThrows(IllegalArgumentException::class.java) { Money.parseInr("abc") }
        assertThrows(IllegalArgumentException::class.java) { Money.parseInr("  ") }
    }

    @Test fun sumRefusesToOverflow() {
        assertEquals(6L, Money.sum(listOf(1, 2, 3)))
        assertThrows(ArithmeticException::class.java) { Money.sum(listOf(Long.MAX_VALUE, 1)) }
    }
}
