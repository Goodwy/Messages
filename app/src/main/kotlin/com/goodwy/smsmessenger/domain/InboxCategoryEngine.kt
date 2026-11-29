package com.goodwy.smsmessenger.domain

import com.goodwy.smsmessenger.extensions.getOTPFromText

enum class InboxCategory(val storageKey: String) {
    ALL(""),
    PERSONAL("personal"),
    TRANSACTIONS("transactions"),
    PROMOTIONS("promotions"),
    OTP("otp");

    companion object {
        fun fromStorageKey(key: String?): InboxCategory? {
            if (key.isNullOrBlank()) return null
            val normalized = key.trim().lowercase()
            return entries.firstOrNull { it != ALL && it.storageKey == normalized }
        }
    }
}

object InboxCategoryEngine {
    private val otpKeywords = listOf(
        "otp",
        "one-time",
        "one time",
        "verification code",
        "verify code",
        "security code",
        "passcode",
        "login code",
        "sign-in code",
        "signin code",
        "auth code",
        "authentication code",
        "confirmation code",
        "2fa",
        "mfa",
        "pin is",
        "code is",
        "code:",
        "do not share this code",
        "don't share this code",
        "use code",
        "enter code",
        "g-"
    )

    private val transactionKeywords = listOf(
        "debited",
        "credited",
        "withdrawn",
        "withdrawal",
        "payment received",
        "payment of",
        "paid ",
        "balance",
        "avail bal",
        "avl bal",
        "a/c",
        "acct",
        "account ending",
        "card ending",
        "upi",
        "neft",
        "imps",
        "rtgs",
        "invoice",
        "receipt",
        "transaction",
        "txn",
        "refund",
        "statement",
        "bank",
        "order #",
        "order id",
        "order confirmed",
        "shipped",
        "out for delivery",
        "delivered",
        "tracking",
        "parcel",
        "package",
        "charged ",
        "purchase of",
        "spent ",
        "transfer of",
        "transferred"
    )

    private val currencyAmountRegex = Regex("""(?i)(?:usd|eur|gbp|inr|rs\.?|cad|aud|[$€£₹¥])\s?\d[\d,]*(?:\.\d{1,2})?""")

    private val promotionKeywords = listOf(
        "% off",
        "discount",
        "flash sale",
        "mega sale",
        "big sale",
        "sale ends",
        "promo",
        "coupon",
        "voucher",
        "cashback",
        "limited time",
        "limited-time",
        "free shipping",
        "shop now",
        "claim now",
        "buy 1 get 1",
        "bogo",
        "unsubscribe",
        "reply stop",
        "text stop",
        "opt out",
        "opt-out",
        "exclusive offer",
        "special offer",
        "deal of the day",
        "black friday",
        "cyber monday",
        "clearance",
        "save up to",
        "get up to",
        "earn rewards"
    )

    fun classify(
        title: String,
        phoneNumber: String,
        snippet: String,
        isGroupConversation: Boolean = false,
        isCompany: Boolean = false,
        manualOverride: String = ""
    ): InboxCategory {
        val overrideCategory = InboxCategory.fromStorageKey(manualOverride)
        if (overrideCategory != null) {
            return overrideCategory
        }

        if (isGroupConversation) {
            return InboxCategory.PERSONAL
        }

        val combined = "$title $snippet".lowercase()
        val trimmedSnippet = snippet.trim()

        if (isOtpMessage(trimmedSnippet, combined)) {
            return InboxCategory.OTP
        }

        if (isTransactionMessage(trimmedSnippet, combined)) {
            return InboxCategory.TRANSACTIONS
        }

        if (isPromotionMessage(combined, phoneNumber, isCompany)) {
            return InboxCategory.PROMOTIONS
        }

        return InboxCategory.PERSONAL
    }

    fun matchesFilter(
        filter: InboxCategory,
        title: String,
        phoneNumber: String,
        snippet: String,
        isGroupConversation: Boolean = false,
        isCompany: Boolean = false,
        manualOverride: String = ""
    ): Boolean {
        if (filter == InboxCategory.ALL) return true
        return classify(
            title = title,
            phoneNumber = phoneNumber,
            snippet = snippet,
            isGroupConversation = isGroupConversation,
            isCompany = isCompany,
            manualOverride = manualOverride
        ) == filter
    }

    internal fun isOtpMessage(snippet: String, lowerCombined: String): Boolean {
        if (snippet.isBlank()) return false
        val hasCode = snippet.getOTPFromText() != null
        if (!hasCode) return false
        return otpKeywords.any { lowerCombined.contains(it) }
    }

    internal fun isTransactionMessage(snippet: String, lowerCombined: String): Boolean {
        if (snippet.isBlank()) return false
        if (transactionKeywords.any { lowerCombined.contains(it) }) {
            return true
        }
        return currencyAmountRegex.containsMatchIn(snippet) &&
            (lowerCombined.contains("card") || lowerCombined.contains("bank") ||
                lowerCombined.contains("order") || lowerCombined.contains("pay") ||
                lowerCombined.contains("bill") || lowerCombined.contains("due"))
    }

    internal fun isPromotionMessage(
        lowerCombined: String,
        phoneNumber: String,
        isCompany: Boolean
    ): Boolean {
        if (promotionKeywords.any { lowerCombined.contains(it) }) {
            return true
        }
        if (isAlphanumericSender(phoneNumber) && (lowerCombined.contains("offer") || lowerCombined.contains("deal") || lowerCombined.contains("sale"))) {
            return true
        }
        if (isCompany && (lowerCombined.contains("offer") || lowerCombined.contains("subscribe"))) {
            return true
        }
        return false
    }

    private fun isAlphanumericSender(address: String): Boolean {
        val cleaned = address.trim()
        if (cleaned.isEmpty()) return false
        return cleaned.any { it.isLetter() }
    }
}
