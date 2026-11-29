package com.goodwy.smsmessenger.domain

/**
 * Pure-JVM policy for consistent phone number display formatting (Issue #76).
 * Protects short codes, alphanumeric sender IDs (e.g. VM-HDFCBK), and emails
 * while normalizing raw phone numbers before delegating to Android's locale formatter.
 */
object PhoneDisplayPolicy {

    private const val MIN_FORMATTABLE_DIGITS = 7
    private const val MAX_FORMATTABLE_DIGITS = 15

    fun shouldFormatPhoneNumber(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.contains('@')) return false
        if (trimmed.any { it.isLetter() }) return false
        val digitCount = trimmed.count { it.isDigit() }
        return digitCount in MIN_FORMATTABLE_DIGITS..MAX_FORMATTABLE_DIGITS
    }

    /**
     * Strips formatting variations like spaces, hyphens, dots, and parentheses while preserving
     * a leading '+' so identical phone numbers in different styles format identically.
     */
    fun normalizeForFormatter(raw: String): String {
        val trimmed = raw.trim()
        val hasLeadingPlus = trimmed.startsWith('+')
        val digits = buildString(trimmed.length) {
            for (ch in trimmed) {
                if (ch.isDigit()) append(ch)
            }
        }
        return if (hasLeadingPlus && digits.isNotEmpty()) "+$digits" else digits
    }

    /**
     * Extracts a digit-only comparison key for matching phone numbers across devices/restores.
     */
    fun comparisonKey(raw: String): String {
        val normalized = normalizeForFormatter(raw)
        val digitsOnly = normalized.removePrefix("+")
        return if (digitsOnly.length > 10) digitsOnly.takeLast(10) else digitsOnly
    }

    fun formatWithFallback(
        raw: String,
        enabled: Boolean,
        systemFormatter: (String) -> String?
    ): String {
        val trimmed = raw.trim()
        if (!enabled || !shouldFormatPhoneNumber(trimmed)) return trimmed
        val canonical = normalizeForFormatter(trimmed)
        if (canonical.isEmpty()) return trimmed
        val formatted = try {
            systemFormatter(canonical)?.trim()
        } catch (_: Exception) {
            null
        }
        return if (!formatted.isNullOrEmpty()) formatted else trimmed
    }
}
