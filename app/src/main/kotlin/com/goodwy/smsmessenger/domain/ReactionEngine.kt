package com.goodwy.smsmessenger.domain

data class ReactionCandidateMessage(
    val id: Long,
    val body: String,
    val senderName: String,
    val date: Int,
    val isReceived: Boolean
)

data class ParsedReaction(
    val emoji: String,
    val quotedText: String,
    val isRemoval: Boolean = false
)

data class ReactionGroup(
    val emoji: String,
    val count: Int,
    val senders: List<String>
)

data class ReactionProjection(
    val collapsedMessageIds: Set<Long>,
    val reactionsByMessageId: Map<Long, List<ReactionGroup>>
)

object ReactionEngine {
    // Supports straight quotes ("...") and curly quotes (“...”)
    private val iosTapbackRegex = Regex(
        """^(Liked|Loved|Disliked|Laughed at|Emphasized|Questioned)\s+[“"](.+)[”"]\s*$""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )

    private val iosRemovalRegex = Regex(
        """^Removed\s+(?:a\s+|an\s+)?(like|heart|love|dislike|laugh|exclamation|emphasis|question(?:\s+mark)?)\s+from\s+[“"](.+)[”"]\s*$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    // Google Messages / RCS-to-SMS fallback: `Reacted 😂 to "Hello"` or `👍 to "Hello"`
    private val googleReactedRegex = Regex(
        """^Reacted\s+(\S+)\s+to\s+[“"](.+)[”"]\s*$""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )

    private val googleShortReactionRegex = Regex(
        """^([^\w\s]{1,8})\s+to\s+[“"](.+)[”"]\s*$""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )

    private val googleRemovalRegex = Regex(
        """^Removed\s+(\S+)\s+from\s+[“"](.+)[”"]\s*$""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )

    private val iosVerbToEmoji = mapOf(
        "Liked" to "👍",
        "Loved" to "❤️",
        "Disliked" to "👎",
        "Laughed at" to "😂",
        "Emphasized" to "‼️",
        "Questioned" to "❓"
    )

    private val iosRemovalNounToEmoji = mapOf(
        "like" to "👍",
        "heart" to "❤️",
        "love" to "❤️",
        "dislike" to "👎",
        "laugh" to "😂",
        "exclamation" to "‼️",
        "emphasis" to "‼️",
        "question" to "❓",
        "question mark" to "❓"
    )

    fun parseFallbackReaction(body: String): ParsedReaction? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null

        iosTapbackRegex.matchEntire(trimmed)?.let { match ->
            val verb = match.groupValues[1]
            val quoted = match.groupValues[2].trim()
            val emoji = iosVerbToEmoji[verb] ?: return null
            if (quoted.isNotEmpty()) {
                return ParsedReaction(emoji = emoji, quotedText = quoted, isRemoval = false)
            }
        }

        iosRemovalRegex.matchEntire(trimmed)?.let { match ->
            val noun = match.groupValues[1].lowercase()
            val quoted = match.groupValues[2].trim()
            val emoji = iosRemovalNounToEmoji[noun] ?: return null
            if (quoted.isNotEmpty()) {
                return ParsedReaction(emoji = emoji, quotedText = quoted, isRemoval = true)
            }
        }

        googleReactedRegex.matchEntire(trimmed)?.let { match ->
            val emoji = match.groupValues[1].trim()
            val quoted = match.groupValues[2].trim()
            if (emoji.isNotEmpty() && quoted.isNotEmpty()) {
                return ParsedReaction(emoji = emoji, quotedText = quoted, isRemoval = false)
            }
        }

        googleRemovalRegex.matchEntire(trimmed)?.let { match ->
            val emoji = match.groupValues[1].trim()
            val quoted = match.groupValues[2].trim()
            if (emoji.isNotEmpty() && quoted.isNotEmpty()) {
                return ParsedReaction(emoji = emoji, quotedText = quoted, isRemoval = true)
            }
        }

        googleShortReactionRegex.matchEntire(trimmed)?.let { match ->
            val emoji = match.groupValues[1].trim()
            val quoted = match.groupValues[2].trim()
            if (emoji.isNotEmpty() && quoted.isNotEmpty()) {
                return ParsedReaction(emoji = emoji, quotedText = quoted, isRemoval = false)
            }
        }

        return null
    }

    fun project(messages: List<ReactionCandidateMessage>): ReactionProjection {
        if (messages.isEmpty()) {
            return ReactionProjection(emptySet(), emptyMap())
        }

        val collapsedIds = HashSet<Long>()
        // targetMessageId -> (senderKey -> emoji)
        val activeReactionsByTarget = LinkedHashMap<Long, LinkedHashMap<String, String>>()
        val senderDisplayByKey = HashMap<String, String>()
        val visibleHistory = ArrayList<ReactionCandidateMessage>()

        for (message in messages) {
            val parsed = parseFallbackReaction(message.body)
            if (parsed != null) {
                val target = findTargetMessage(visibleHistory, parsed.quotedText)
                if (target != null) {
                    collapsedIds.add(message.id)
                    val senderDisplay = message.senderName.ifBlank { if (message.isReceived) "Sender" else "Me" }
                    val senderKey = "${if (message.isReceived) "R" else "S"}:${senderDisplay.lowercase()}"
                    senderDisplayByKey[senderKey] = senderDisplay

                    val targetMap = activeReactionsByTarget.getOrPut(target.id) { LinkedHashMap() }
                    if (parsed.isRemoval) {
                        if (targetMap[senderKey] == parsed.emoji) {
                            targetMap.remove(senderKey)
                        }
                    } else {
                        targetMap[senderKey] = parsed.emoji
                    }
                    continue
                }
            }
            visibleHistory.add(message)
        }

        val groupedReactions = LinkedHashMap<Long, List<ReactionGroup>>()
        for ((targetId, reactionsBySender) in activeReactionsByTarget) {
            if (reactionsBySender.isEmpty()) continue
            val emojiToSenders = LinkedHashMap<String, MutableList<String>>()
            for ((senderKey, emoji) in reactionsBySender) {
                val displayName = senderDisplayByKey[senderKey] ?: senderKey
                emojiToSenders.getOrPut(emoji) { ArrayList() }.add(displayName)
            }
            val groups = emojiToSenders.map { (emoji, senders) ->
                ReactionGroup(emoji = emoji, count = senders.size, senders = senders)
            }
            if (groups.isNotEmpty()) {
                groupedReactions[targetId] = groups
            }
        }

        return ReactionProjection(
            collapsedMessageIds = collapsedIds,
            reactionsByMessageId = groupedReactions
        )
    }

    private fun findTargetMessage(
        history: List<ReactionCandidateMessage>,
        quotedText: String
    ): ReactionCandidateMessage? {
        val normalizedQuote = normalize(quotedText)
        if (normalizedQuote.isEmpty()) return null

        val isTruncated = normalizedQuote.endsWith("...") || normalizedQuote.endsWith("…")
        val truncatedPrefix = if (isTruncated) {
            normalizedQuote.removeSuffix("...").removeSuffix("…").trim()
        } else {
            ""
        }

        // First pass: exact normalized match from most recent backwards
        for (i in history.lastIndex downTo 0) {
            val candidate = history[i]
            val candidateBody = normalize(candidate.body)
            if (candidateBody == normalizedQuote) {
                return candidate
            }
        }

        // Second pass: prefix match when carrier/iOS truncated the quoted snippet
        if (isTruncated && truncatedPrefix.length >= 6) {
            for (i in history.lastIndex downTo 0) {
                val candidate = history[i]
                val candidateBody = normalize(candidate.body)
                if (candidateBody.startsWith(truncatedPrefix)) {
                    return candidate
                }
            }
        }

        return null
    }

    private fun normalize(text: String): String {
        return text.trim().replace(Regex("""\s+"""), " ")
    }
}
