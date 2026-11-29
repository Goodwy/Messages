package com.goodwy.smsmessenger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneDisplayPolicyTest {

    @Test
    fun acceptsStandardDomesticAndInternationalPhoneNumbers() {
        assertTrue(PhoneDisplayPolicy.shouldFormatPhoneNumber("5551234567"))
        assertTrue(PhoneDisplayPolicy.shouldFormatPhoneNumber("(555) 123-4567"))
        assertTrue(PhoneDisplayPolicy.shouldFormatPhoneNumber("+1 555-123-4567"))
        assertTrue(PhoneDisplayPolicy.shouldFormatPhoneNumber("+44 20 7946 0958"))
    }

    @Test
    fun rejectsShortCodesAlphanumericSenderIdsAndEmails() {
        assertFalse(PhoneDisplayPolicy.shouldFormatPhoneNumber(""))
        assertFalse(PhoneDisplayPolicy.shouldFormatPhoneNumber("   "))
        assertFalse(PhoneDisplayPolicy.shouldFormatPhoneNumber("12345"))
        assertFalse(PhoneDisplayPolicy.shouldFormatPhoneNumber("911"))
        assertFalse(PhoneDisplayPolicy.shouldFormatPhoneNumber("VM-HDFCBK"))
        assertFalse(PhoneDisplayPolicy.shouldFormatPhoneNumber("GOOGLE"))
        assertFalse(PhoneDisplayPolicy.shouldFormatPhoneNumber("alerts@bank.com"))
        assertFalse(PhoneDisplayPolicy.shouldFormatPhoneNumber("1234567890123456"))
    }

    @Test
    fun normalizesPunctuationConsistentlyForFormatter() {
        assertEquals("5551234567", PhoneDisplayPolicy.normalizeForFormatter("(555) 123-4567"))
        assertEquals("5551234567", PhoneDisplayPolicy.normalizeForFormatter("555.123.4567"))
        assertEquals("+15551234567", PhoneDisplayPolicy.normalizeForFormatter("+1 (555) 123-4567"))
    }

    @Test
    fun comparisonKeyMatchesAcrossCountryCodeAndFormattingVariations() {
        val k1 = PhoneDisplayPolicy.comparisonKey("+1 (555) 123-4567")
        val k2 = PhoneDisplayPolicy.comparisonKey("555-123-4567")
        val k3 = PhoneDisplayPolicy.comparisonKey("5551234567")
        assertEquals("5551234567", k1)
        assertEquals(k1, k2)
        assertEquals(k2, k3)
    }

    @Test
    fun formatWithFallbackHonorsToggleProtectsShortCodesAndHandlesFormatterFailures() {
        val mockFormatter: (String) -> String? = { canonical ->
            if (canonical == "+15551234567") "+1 555-123-4567" else null
        }

        // Enabled + valid number -> formatted output
        assertEquals(
            "+1 555-123-4567",
            PhoneDisplayPolicy.formatWithFallback("+1(555)1234567", enabled = true, systemFormatter = mockFormatter)
        )

        // Disabled -> trimmed raw input without calling formatter
        var called = false
        assertEquals(
            "+1(555)1234567",
            PhoneDisplayPolicy.formatWithFallback(" +1(555)1234567 ", enabled = false) {
                called = true
                "+1 555-123-4567"
            }
        )
        assertFalse(called)

        // Short code -> untouched
        assertEquals(
            "729725",
            PhoneDisplayPolicy.formatWithFallback("729725", enabled = true, systemFormatter = mockFormatter)
        )

        // Formatter throws exception -> graceful fallback to raw trimmed string
        assertEquals(
            "+15551234567",
            PhoneDisplayPolicy.formatWithFallback("+15551234567", enabled = true) {
                throw IllegalStateException("formatter error")
            }
        )
    }
}
