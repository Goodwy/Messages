package com.goodwy.smsmessenger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxCategoryEngineTest {

    @Test
    fun classifiesOtpMessageWithCodeAndKeyword() {
        val category = InboxCategoryEngine.classify(
            title = "BankAlert",
            phoneNumber = "VM-BANKAL",
            snippet = "Your verification code is 482910. Do not share this code."
        )
        assertEquals(InboxCategory.OTP, category)
    }

    @Test
    fun classifiesTransactionMessageWithDebitAndCurrency() {
        val category = InboxCategoryEngine.classify(
            title = "Chase",
            phoneNumber = "24273",
            snippet = "Your card ending 4421 was debited $42.50 at Whole Foods."
        )
        assertEquals(InboxCategory.TRANSACTIONS, category)
    }

    @Test
    fun classifiesDeliveryUpdateAsTransaction() {
        val category = InboxCategoryEngine.classify(
            title = "UPS",
            phoneNumber = "69877",
            snippet = "Your package is out for delivery today."
        )
        assertEquals(InboxCategory.TRANSACTIONS, category)
    }

    @Test
    fun classifiesPromotionalMessage() {
        val category = InboxCategoryEngine.classify(
            title = "MegaStore",
            phoneNumber = "AD-MEGAST",
            snippet = "Flash sale! Get 50% off today only. Reply STOP to opt out."
        )
        assertEquals(InboxCategory.PROMOTIONS, category)
    }

    @Test
    fun classifiesRegularConversationAsPersonal() {
        val category = InboxCategoryEngine.classify(
            title = "Alex",
            phoneNumber = "+15551234567",
            snippet = "Hey, are we still on for coffee at 3?"
        )
        assertEquals(InboxCategory.PERSONAL, category)
    }

    @Test
    fun groupChatsDefaultToPersonalEvenWithPromoWords() {
        val category = InboxCategoryEngine.classify(
            title = "Family Group",
            phoneNumber = "+15551234567",
            snippet = "Check out this 50% off coupon I found!",
            isGroupConversation = true
        )
        assertEquals(InboxCategory.PERSONAL, category)
    }

    @Test
    fun manualOverrideTakesPrecedenceOverHeuristics() {
        val category = InboxCategoryEngine.classify(
            title = "BankAlert",
            phoneNumber = "VM-BANKAL",
            snippet = "Your OTP code is 123456",
            manualOverride = "personal"
        )
        assertEquals(InboxCategory.PERSONAL, category)
    }

    @Test
    fun matchesFilterReturnsTrueForAllAndExactCategory() {
        assertTrue(
            InboxCategoryEngine.matchesFilter(
                filter = InboxCategory.ALL,
                title = "Bank",
                phoneNumber = "12345",
                snippet = "Your OTP is 987654"
            )
        )
        assertTrue(
            InboxCategoryEngine.matchesFilter(
                filter = InboxCategory.OTP,
                title = "Bank",
                phoneNumber = "12345",
                snippet = "Your OTP is 987654"
            )
        )
        assertFalse(
            InboxCategoryEngine.matchesFilter(
                filter = InboxCategory.PROMOTIONS,
                title = "Bank",
                phoneNumber = "12345",
                snippet = "Your OTP is 987654"
            )
        )
    }

    @Test
    fun storageKeyLookupIgnoresAllAndBlank() {
        assertNull(InboxCategory.fromStorageKey(""))
        assertNull(InboxCategory.fromStorageKey("   "))
        assertNull(InboxCategory.fromStorageKey("unknown"))
        assertEquals(InboxCategory.TRANSACTIONS, InboxCategory.fromStorageKey("TRANSACTIONS"))
    }
}
