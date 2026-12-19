package com.hisaabkitaab.money

/** A key on the calculator keypad. */
enum class Key(val label: String) {
    D0("0"), D1("1"), D2("2"), D3("3"), D4("4"), D5("5"), D6("6"), D7("7"), D8("8"), D9("9"),
    DOT("."),
    PLUS("+"), MINUS("−"), TIMES("×"), DIVIDE("÷"),
    PERCENT("%"), OPEN("("), CLOSE(")"),
    BACKSPACE("⌫"), CLEAR("C"),
    ;

    val isDigit: Boolean get() = ordinal <= D9.ordinal

    companion object {
        fun digit(n: Int): Key = entries[n]
    }
}

/**
 * Typing on the calculator keypad. Pure: takes the text so far and a key, returns the new text.
 * Keys that would make the text unreadable are ignored rather than shown as errors, so the
 * field can never hold something [Calculator] cannot read except a half-finished expression
 * (which [Calculator.preview] already tolerates).
 *
 * - At most two decimals per number (paise), one dot per number.
 * - A second operator in a row replaces the first ("12+" then "×" gives "12×").
 * - "−" may start the text or follow "(", for a negative part; other operators need a number.
 * - ")" only closes an open bracket, after a number, ")" or "%".
 * - A lone leading "0" is replaced by the next digit, so "0" then "5" is "5", not "05".
 */
object KeypadInput {
    const val MAX_LENGTH = 40
    private const val OPERATORS = "+−×÷"

    fun press(text: String, key: Key): String {
        if (key == Key.CLEAR) return ""
        if (key == Key.BACKSPACE) return text.dropLast(1)
        val next = when {
            key.isDigit -> digit(text, key.label)
            key == Key.DOT -> dot(text)
            key == Key.MINUS -> minus(text)
            key.label in OPERATORS -> operator(text, key.label)
            key == Key.PERCENT -> percent(text)
            key == Key.OPEN -> open(text)
            key == Key.CLOSE -> close(text)
            else -> text
        }
        return if (next.length > MAX_LENGTH) text else next
    }

    /** The number being typed at the end of [text], or "" if the text ends in something else. */
    fun currentNumber(text: String): String = text.takeLastWhile { it.isDigit() || it == '.' }

    private fun last(text: String): Char? = text.lastOrNull()

    private fun digit(text: String, d: String): String {
        val last = last(text)
        if (last == ')' || last == '%') return text
        val number = currentNumber(text)
        if (number.contains('.') && number.substringAfter('.').length >= 2) return text
        if (number == "0") return text.dropLast(1) + d
        return text + d
    }

    private fun dot(text: String): String {
        val last = last(text)
        if (last == ')' || last == '%') return text
        val number = currentNumber(text)
        if (number.contains('.')) return text
        return if (number.isEmpty()) text + "0." else "$text."
    }

    private fun operator(text: String, op: String): String {
        val last = last(text) ?: return text
        if (last == '(') return text
        if (last in OPERATORS) {
            val before = text.dropLast(1)
            // "(−" followed by "+" would leave "(+": drop the sign instead.
            if (before.isEmpty() || before.last() == '(') return text
            return before + op
        }
        return text + op
    }

    private fun minus(text: String): String {
        val last = last(text) ?: return "−"
        if (last == '(') return "$text−"
        return operator(text, "−")
    }

    private fun percent(text: String): String {
        val last = last(text) ?: return text
        return if (last.isDigit() || last == ')') "$text%" else text
    }

    private fun open(text: String): String {
        val last = last(text) ?: return "("
        return if (last in OPERATORS || last == '(') "$text(" else text
    }

    private fun close(text: String): String {
        val open = text.count { it == '(' } - text.count { it == ')' }
        val last = last(text) ?: return text
        if (open <= 0) return text
        return if (last.isDigit() || last == ')' || last == '%' || last == '.') "$text)" else text
    }
}
