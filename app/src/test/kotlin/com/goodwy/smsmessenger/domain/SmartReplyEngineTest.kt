package com.goodwy.smsmessenger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartReplyEngineTest {

    @Test
    fun returnsEmptyForSentMessages() {
        val suggestions = SmartReplyEngine.generateSuggestions(
            messageBody = "Are you coming tonight?",
            isReceived = false
        )
        assertTrue(suggestions.isEmpty())
    }

    @Test
    fun returnsOtpCopyChipForShortCodeSender() {
        val suggestions = SmartReplyEngine.generateSuggestions(
            messageBody = "Your verification code is 739104.",
            isReceived = true,
            isShortCode = true
        )
        assertEquals(1, suggestions.size)
        assertEquals(SmartReplyType.COPY_OTP, suggestions[0].type)
        assertEquals("739104", suggestions[0].payload)
        assertEquals("Copy 739104", suggestions[0].label)
    }

    @Test
    fun returnsEmptyForShortCodeWithoutOtp() {
        val suggestions = SmartReplyEngine.generateSuggestions(
            messageBody = "Your package has been delivered.",
            isReceived = true,
            isShortCode = true
        )
        assertTrue(suggestions.isEmpty())
    }

    @Test
    fun suggestsGratitudeReplies() {
        val suggestions = SmartReplyEngine.generateSuggestions(
            messageBody = "Thanks so much for picking that up!",
            isReceived = true
        )
        assertEquals(3, suggestions.size)
        assertEquals("You're welcome!", suggestions[0].payload)
    }

    @Test
    fun suggestsEtaReplies() {
        val suggestions = SmartReplyEngine.generateSuggestions(
            messageBody = "Where are you? What's your ETA?",
            isReceived = true
        )
        assertEquals(3, suggestions.size)
        assertEquals("On my way!", suggestions[0].payload)
    }

    @Test
    fun suggestsApologyReplies() {
        val suggestions = SmartReplyEngine.generateSuggestions(
            messageBody = "Sorry I missed your call!",
            isReceived = true
        )
        assertEquals("No worries!", suggestions[0].payload)
    }

    @Test
    fun suggestsYesNoRepliesForQuestions() {
        val suggestions = SmartReplyEngine.generateSuggestions(
            messageBody = "Can you send me the address?",
            isReceived = true
        )
        assertEquals("Yes", suggestions[0].payload)
    }

    @Test
    fun respectsMaxSuggestionsLimit() {
        val suggestions = SmartReplyEngine.generateSuggestions(
            messageBody = "Hello there!",
            isReceived = true,
            maxSuggestions = 2
        )
        assertEquals(2, suggestions.size)
    }
}
