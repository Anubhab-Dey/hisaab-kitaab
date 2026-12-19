package com.hisaabkitaab.money

/**
 * What a screen reader says for an amount. TalkBack reads "₹1,24,300" digit group by digit group
 * on many phones, so amounts get a plain spoken form instead: "124300 rupees 50 paise", which it
 * reads as a whole number in any language setting.
 */
object AmountSpeech {
    fun spoken(paise: Long): String {
        val negative = paise < 0
        // Long.MIN_VALUE has no positive twin; the app never stores amounts near it anyway.
        val abs = if (paise == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(paise)
        val rupees = abs / 100
        val rest = abs % 100
        val words = buildString {
            if (negative) append("minus ")
            append(rupees).append(if (rupees == 1L) " rupee" else " rupees")
            if (rest != 0L) append(' ').append(rest).append(if (rest == 1L) " paisa" else " paise")
        }
        return words
    }
}
