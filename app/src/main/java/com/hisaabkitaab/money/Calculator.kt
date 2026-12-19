package com.hisaabkitaab.money

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

class CalculatorException(message: String) : IllegalArgumentException(message)

/**
 * The calculator in amount fields: "450+120", "1,200/3", "(250+80)*2", "2000-10%".
 *
 * Works in exact decimals, never floating point. The answer is rounded half up to the paisa
 * only once, at the very end, so "100/3*3" is ₹100.00, not ₹99.99.
 *
 * Percent works as on a phone calculator: "a + b%" adds b percent of a, "a - b%" takes it off,
 * and anywhere else "b%" is b / 100 (so "2000*18%" is 360).
 *
 * Accepts ×, ÷, −, a leading ₹, grouping commas and spaces.
 */
object Calculator {
    private val math = MathContext(34, RoundingMode.HALF_EVEN)
    private val hundred = BigDecimal(100)

    /** Largest amount the app accepts: ₹1 lakh crore. Keeps every sum far from Long overflow. */
    val MAX_PAISE: Long = 1_000_000_000_000_00L

    /** Evaluates [text] to paise. Throws [CalculatorException] with a plain message on bad input. */
    fun evaluate(text: String): Long {
        val tokens = tokenize(text)
        if (tokens.isEmpty()) throw CalculatorException("Enter an amount")
        val parser = Parser(tokens)
        val value = parser.expression().value
        if (!parser.atEnd()) throw CalculatorException("Unexpected \"${parser.peek()}\"")
        val paise = value.movePointRight(2).setScale(0, RoundingMode.HALF_UP)
        if (paise.abs() > BigDecimal.valueOf(MAX_PAISE)) throw CalculatorException("That amount is too large")
        return paise.longValueExact()
    }

    /**
     * For showing a live answer while typing: a trailing operator or open bracket is ignored,
     * and anything still invalid gives null instead of an error.
     */
    fun preview(text: String): Long? {
        var t = text.trimEnd()
        while (t.isNotEmpty() && t.last() in "+-−*×/÷(") t = t.dropLast(1).trimEnd()
        val open = t.count { it == '(' } - t.count { it == ')' }
        if (open > 0) t += ")".repeat(open)
        return try {
            evaluate(t)
        } catch (_: CalculatorException) {
            null
        }
    }

    /** True when [text] is more than a plain number, so the field should show the answer. */
    fun isExpression(text: String): Boolean =
        tokenize(text, strict = false).drop(1).any { it !is Token.Num }

    // --- Tokens -------------------------------------------------------------------------------

    private sealed interface Token {
        data class Num(val value: BigDecimal) : Token { override fun toString() = value.toPlainString() }
        data class Op(val c: Char) : Token { override fun toString() = c.toString() }
    }

    private fun tokenize(text: String, strict: Boolean = true): List<Token> {
        val out = mutableListOf<Token>()
        val s = text.trim().removePrefix("₹")
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == ' ' || c == ',' -> i++
                c.isDigit() || c == '.' -> {
                    val start = i
                    while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == ',')) i++
                    val raw = s.substring(start, i).replace(",", "")
                    if (raw.count { it == '.' } > 1 || raw == ".") {
                        if (strict) throw CalculatorException("\"$raw\" is not a number")
                        return out
                    }
                    out += Token.Num(BigDecimal(raw))
                }
                else -> {
                    val op = when (c) {
                        '+' -> '+'
                        '-', '−' -> '-'
                        '*', '×', 'x', 'X' -> '*'
                        '/', '÷' -> '/'
                        '%', '(', ')' -> c
                        else -> if (strict) throw CalculatorException("\"$c\" is not allowed") else return out
                    }
                    out += Token.Op(op)
                    i++
                }
            }
        }
        return out
    }

    // --- Parser: expression := term (('+'|'-') term)* ; term := factor (('*'|'/') factor)* ;
    //             factor := ('+'|'-') factor | primary '%'? ; primary := number | '(' expression ')'

    /** A value, and whether it was written as a bare percentage ("10%") for the +/- rule. */
    private data class Value(val value: BigDecimal, val percent: BigDecimal? = null)

    private class Parser(private val tokens: List<Token>) {
        private var pos = 0

        fun atEnd() = pos >= tokens.size
        fun peek(): Token? = tokens.getOrNull(pos)
        private fun isOp(c: Char) = (peek() as? Token.Op)?.c == c

        fun expression(): Value {
            var left = term()
            while (isOp('+') || isOp('-')) {
                val op = (tokens[pos++] as Token.Op).c
                val right = term()
                // a + b% means a plus b percent of a.
                val amount = right.percent?.let { left.value.multiply(it, math).divide(hundred, math) } ?: right.value
                left = Value(if (op == '+') left.value.add(amount, math) else left.value.subtract(amount, math))
            }
            return left
        }

        private fun term(): Value {
            var left = factor()
            while (isOp('*') || isOp('/')) {
                val op = (tokens[pos++] as Token.Op).c
                val right = factor()
                left = if (op == '*') {
                    Value(left.value.multiply(right.value, math))
                } else {
                    if (right.value.signum() == 0) throw CalculatorException("Cannot divide by zero")
                    Value(left.value.divide(right.value, math))
                }
            }
            return left
        }

        private fun factor(): Value {
            if (isOp('-')) { pos++; return Value(factor().value.negate()) }
            if (isOp('+')) { pos++; return Value(factor().value) }
            val base = primary()
            if (isOp('%')) {
                pos++
                return Value(base.divide(hundred, math), percent = base)
            }
            return Value(base)
        }

        private fun primary(): BigDecimal {
            val t = peek() ?: throw CalculatorException("The sum is not finished")
            pos++
            return when {
                t is Token.Num -> t.value
                t is Token.Op && t.c == '(' -> {
                    val inner = expression().value
                    if (!isOp(')')) throw CalculatorException("A bracket is not closed")
                    pos++
                    inner
                }
                else -> throw CalculatorException("Unexpected \"$t\"")
            }
        }
    }
}
