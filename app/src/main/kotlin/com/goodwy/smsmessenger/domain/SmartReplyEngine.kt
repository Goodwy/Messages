package com.goodwy.smsmessenger.domain

import com.goodwy.smsmessenger.extensions.getOTPFromText

enum class SmartReplyType {
    REPLY,
    COPY_OTP
}

data class SmartReplySuggestion(
    val label: String,
    val payload: String,
    val type: SmartReplyType = SmartReplyType.REPLY
)

object SmartReplyEngine {
    private val otpContextKeywords = listOf(
        "otp",
        "code",
        "passcode",
        "verification",
        "verify",
        "pin",
        "2fa",
        "one-time",
        "one time",
        "security"
    )

    private val gratitudeRegex = Regex("""(?i)\b(thanks|thank you|thx|ty|tysm|appreciate it|appreciated)\b""")
    private val etaLocationRegex = Regex("""(?i)\b(where are you|where r u|on your way|omw|eta|how far|almost here|arriving|when will you)\b""")
    private val greetingRegex = Regex("""(?i)^\s*(hi|hey|hello|yo|good morning|good afternoon|good evening|morning|how are you|how's it going|what's up|sup)\b""")
    private val apologyRegex = Regex("""(?i)\b(sorry|apologies|my bad|forgive me|excuse me|oops)\b""")
    private val scheduleRegex = Regex("""(?i)\b(meet|dinner|lunch|coffee|tomorrow|tonight|free|available|schedule|time|call me|talk later)\b""")
    private val yesNoQuestionRegex = Regex("""(?i)\b(can you|could you|would you|will you|are you|do you|did you|have you|should we|want to|wanna|is it|okay|ok\?|ready\?|coming\?)\b""")
    private val confirmationRegex = Regex("""(?i)\b(see you|got it|sounds good|let me know|lmk|send me|please confirm|reached|home safe|made it)\b""")

    fun generateSuggestions(
        messageBody: String,
        isReceived: Boolean,
        isShortCode: Boolean = false,
        maxSuggestions: Int = 3
    ): List<SmartReplySuggestion> {
        if (!isReceived || messageBody.isBlank() || maxSuggestions <= 0) {
            return emptyList()
        }

        val trimmed = messageBody.trim()
        val lower = trimmed.lowercase()
        val suggestions = LinkedHashMap<String, SmartReplySuggestion>()

        fun addReply(text: String) {
            if (suggestions.size < maxSuggestions && !suggestions.containsKey(text)) {
                suggestions[text] = SmartReplySuggestion(
                    label = text,
                    payload = text,
                    type = SmartReplyType.REPLY
                )
            }
        }

        // Always allow one-tap OTP copying when an OTP code is detected in context (even for short codes)
        val otpCode = trimmed.getOTPFromText()
        if (otpCode != null && otpContextKeywords.any { lower.contains(it) }) {
            suggestions["otp:$otpCode"] = SmartReplySuggestion(
                label = "Copy $otpCode",
                payload = otpCode,
                type = SmartReplyType.COPY_OTP
            )
        }

        if (isShortCode) {
            return suggestions.values.take(maxSuggestions)
        }

        when {
            gratitudeRegex.containsMatchIn(trimmed) -> {
                addReply("You're welcome!")
                addReply("No problem!")
                addReply("Anytime 👍")
            }

            etaLocationRegex.containsMatchIn(trimmed) -> {
                addReply("On my way!")
                addReply("Almost there")
                addReply("Be there in 10 mins")
            }

            apologyRegex.containsMatchIn(trimmed) -> {
                addReply("No worries!")
                addReply("It's all good")
                addReply("Thanks for letting me know")
            }

            scheduleRegex.containsMatchIn(trimmed) -> {
                addReply("Sounds good!")
                addReply("Works for me")
                addReply("Let me check and get back to you")
            }

            yesNoQuestionRegex.containsMatchIn(trimmed) || trimmed.endsWith("?") -> {
                addReply("Yes")
                addReply("Sure, sounds good")
                addReply("Can't right now, later?")
            }

            greetingRegex.containsMatchIn(trimmed) -> {
                addReply("Hey! How are you?")
                addReply("Hi there!")
                addReply("Doing well, thanks!")
            }

            confirmationRegex.containsMatchIn(trimmed) -> {
                addReply("Got it, thanks!")
                addReply("Sounds good 👍")
                addReply("See you then!")
            }

            else -> {
                addReply("Okay 👍")
                addReply("Thanks!")
                addReply("Got it")
            }
        }

        return suggestions.values.take(maxSuggestions)
    }
}
