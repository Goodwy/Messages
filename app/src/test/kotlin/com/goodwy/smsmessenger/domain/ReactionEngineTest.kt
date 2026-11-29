package com.goodwy.smsmessenger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionEngineTest {

    @Test
    fun parsesAllIosTapbackVerbsWithStraightAndCurlyQuotes() {
        val cases = listOf(
            "Liked \"See you at 7\"" to "👍",
            "Loved “Happy birthday!”" to "❤️",
            "Disliked \"Rain again\"" to "👎",
            "Laughed at “That joke”" to "😂",
            "Emphasized \"Don't forget\"" to "‼️",
            "Questioned \"Tomorrow?\"" to "❓"
        )
        for ((input, expectedEmoji) in cases) {
            val parsed = ReactionEngine.parseFallbackReaction(input)
            assertNotNull("Expected match for: $input", parsed)
            assertEquals(expectedEmoji, parsed?.emoji)
            assertFalse(parsed!!.isRemoval)
        }
    }

    @Test
    fun parsesGoogleMessagesReactedAndRemovalFormat() {
        val added = ReactionEngine.parseFallbackReaction("Reacted 🔥 to \"New release is live\"")
        assertNotNull(added)
        assertEquals("🔥", added?.emoji)
        assertEquals("New release is live", added?.quotedText)
        assertFalse(added!!.isRemoval)

        val removed = ReactionEngine.parseFallbackReaction("Removed 🔥 from \"New release is live\"")
        assertNotNull(removed)
        assertEquals("🔥", removed?.emoji)
        assertTrue(removed!!.isRemoval)
    }

    @Test
    fun collapsesMatchedReactionsAndAggregatesCounts() {
        val messages = listOf(
            ReactionCandidateMessage(1L, "Dinner at 8?", "Me", 100, isReceived = false),
            ReactionCandidateMessage(2L, "Liked “Dinner at 8?”", "Alice", 105, isReceived = true),
            ReactionCandidateMessage(3L, "Reacted 👍 to \"Dinner at 8?\"", "Bob", 106, isReceived = true),
            ReactionCandidateMessage(4L, "Loved \"Dinner at 8?\"", "Carol", 107, isReceived = true)
        )

        val projection = ReactionEngine.project(messages)
        assertEquals(setOf(2L, 3L, 4L), projection.collapsedMessageIds)

        val groups = projection.reactionsByMessageId[1L]
        assertNotNull(groups)
        assertEquals(2, groups!!.size)
        assertEquals("👍", groups[0].emoji)
        assertEquals(2, groups[0].count)
        assertEquals(listOf("Alice", "Bob"), groups[0].senders)
        assertEquals("❤️", groups[1].emoji)
        assertEquals(1, groups[1].count)
    }

    @Test
    fun removalClearsPreviousReactionFromSameSender() {
        val messages = listOf(
            ReactionCandidateMessage(10L, "On my way", "Me", 100, isReceived = false),
            ReactionCandidateMessage(11L, "Liked \"On my way\"", "Alice", 102, isReceived = true),
            ReactionCandidateMessage(12L, "Removed a like from \"On my way\"", "Alice", 104, isReceived = true)
        )

        val projection = ReactionEngine.project(messages)
        assertEquals(setOf(11L, 12L), projection.collapsedMessageIds)
        assertNull(projection.reactionsByMessageId[10L])
    }

    @Test
    fun matchesTruncatedQuotedPrefixAndPreservesUnmatchedFallback() {
        val messages = listOf(
            ReactionCandidateMessage(
                20L,
                "Let's meet by the north entrance of the park right after work",
                "Me",
                200,
                isReceived = false
            ),
            ReactionCandidateMessage(
                21L,
                "Liked “Let's meet by the north entrance…”",
                "Alice",
                205,
                isReceived = true
            ),
            ReactionCandidateMessage(
                22L,
                "Liked \"Some message that does not exist\"",
                "Alice",
                210,
                isReceived = true
            )
        )

        val projection = ReactionEngine.project(messages)
        assertTrue(projection.collapsedMessageIds.contains(21L))
        assertFalse(projection.collapsedMessageIds.contains(22L))
        assertEquals(1, projection.reactionsByMessageId[20L]?.size)
    }
}
