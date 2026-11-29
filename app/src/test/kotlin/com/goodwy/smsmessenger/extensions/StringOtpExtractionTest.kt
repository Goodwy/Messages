package com.goodwy.smsmessenger.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StringOtpExtractionTest {

    @Test
    fun extractsStandardFourToEightDigitCodes() {
        assertEquals("482910", "Your verification code is 482910.".getOTPFromText())
        assertEquals("9042", "Use 9042 to sign in.".getOTPFromText())
        assertEquals("12345678", "Security passcode: 12345678".getOTPFromText())
    }

    @Test
    fun ignoresMaskedCardSuffixesAndYears() {
        assertNull("Card *4421 charged at coffee shop in 2025".getOTPFromText())
        assertNull("Copyright 1999-2026 Acme Corp".getOTPFromText())
    }

    @Test
    fun ignoresLongAccountOrPhoneNumbers() {
        assertNull("Call 18005551234 for support".getOTPFromText())
    }

    @Test
    fun extractsOtpEvenWhenMaskedCardAppearsEarlier() {
        assertEquals(
            "654321",
            "Card *4421 transaction OTP is 654321.".getOTPFromText()
        )
    }
}
