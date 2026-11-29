package com.goodwy.smsmessenger.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ContactNameFormatterTest {

    @Test
    fun returnsTrimmedOriginalWhenDisabled() {
        assertEquals("Jane Doe", ContactNameFormatter.formatDisplayName("  Jane Doe  ", lastNameFirst = false))
    }

    @Test
    fun formatsTwoPartAndMiddleNames() {
        assertEquals("Doe, Jane", ContactNameFormatter.formatDisplayName("Jane Doe", lastNameFirst = true))
        assertEquals("Doe, Jane Marie", ContactNameFormatter.formatDisplayName("Jane Marie Doe", lastNameFirst = true))
    }

    @Test
    fun preservesGenerationalSuffixesWithSurname() {
        assertEquals("Smith Jr., John", ContactNameFormatter.formatDisplayName("John Smith Jr.", lastNameFirst = true))
        assertEquals("Davis III, Robert Alan", ContactNameFormatter.formatDisplayName("Robert Alan Davis III", lastNameFirst = true))
        assertEquals("Patel MD, Priya", ContactNameFormatter.formatDisplayName("Priya Patel MD", lastNameFirst = true))
    }

    @Test
    fun skipsAlreadyCommaFormattedAndSingleWordNames() {
        assertEquals("Doe, Jane", ContactNameFormatter.formatDisplayName("Doe, Jane", lastNameFirst = true))
        assertEquals("Mom", ContactNameFormatter.formatDisplayName("Mom", lastNameFirst = true))
        assertEquals("", ContactNameFormatter.formatDisplayName("   ", lastNameFirst = true))
    }

    @Test
    fun skipsPhoneNumbersShortCodesEmailsAndCompanies() {
        assertEquals("+1 555-123-4567", ContactNameFormatter.formatDisplayName("+1 555-123-4567", lastNameFirst = true))
        assertEquals("5551234567", ContactNameFormatter.formatDisplayName("5551234567", lastNameFirst = true))
        assertEquals("user@example.com", ContactNameFormatter.formatDisplayName("user@example.com", lastNameFirst = true))
        assertEquals("Acme Corp.", ContactNameFormatter.formatDisplayName("Acme Corp.", lastNameFirst = true))
        assertEquals("Chase Bank", ContactNameFormatter.formatDisplayName("Chase Bank", lastNameFirst = true))
        assertEquals("City Pharmacy", ContactNameFormatter.formatDisplayName("City Pharmacy", lastNameFirst = true))
    }

    @Test
    fun formatConversationTitleUsesSemicolonForGroupsWhenLastNameFirst() {
        val names = listOf("Jane Doe", "John Smith")
        assertEquals(
            "Jane Doe, John Smith",
            ContactNameFormatter.formatConversationTitle(names, lastNameFirst = false)
        )
        assertEquals(
            "Doe, Jane; Smith, John",
            ContactNameFormatter.formatConversationTitle(names, lastNameFirst = true)
        )
        assertEquals(
            "Doe, Jane",
            ContactNameFormatter.formatConversationTitle(listOf("Jane Doe"), lastNameFirst = true)
        )
        assertEquals(
            "",
            ContactNameFormatter.formatConversationTitle(emptyList(), lastNameFirst = true)
        )
    }
}
