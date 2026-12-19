package com.hisaabkitaab.money

import org.junit.Assert.assertEquals
import org.junit.Test

class AmountSpeechTest {
    @Test fun spokenForms() {
        assertEquals("124300 rupees", AmountSpeech.spoken(124_300_00))
        assertEquals("1200 rupees 50 paise", AmountSpeech.spoken(1_200_50))
        assertEquals("1 rupee 1 paisa", AmountSpeech.spoken(1_01))
        assertEquals("0 rupees 5 paise", AmountSpeech.spoken(5))
        assertEquals("minus 750 rupees", AmountSpeech.spoken(-750_00))
        assertEquals("0 rupees", AmountSpeech.spoken(0))
    }
}
