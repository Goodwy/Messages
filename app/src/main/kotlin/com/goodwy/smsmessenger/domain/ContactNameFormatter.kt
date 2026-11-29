package com.goodwy.smsmessenger.domain

/**
 * Pure-JVM contact display-name formatter supporting "Display Last Name first" (Issue #104)
 * without mutating stored system contacts or mangling phone numbers, short codes, or business names.
 */
object ContactNameFormatter {

    private val GENERATIONAL_SUFFIXES = setOf(
        "jr", "jr.", "sr", "sr.", "ii", "iii", "iv", "v", "phd", "ph.d.", "md", "m.d."
    )

    private val NON_PERSON_TAIL_WORDS = setOf(
        "inc", "inc.", "llc", "l.l.c.", "ltd", "ltd.", "corp", "corp.", "co", "co.",
        "bank", "support", "alerts", "alert", "delivery", "pharmacy", "clinic", "hospital",
        "team", "service", "services", "security", "notify", "notifications", "info",
        "store", "shop", "market", "studio", "group", "airlines", "express", "telecom"
    )

    fun formatDisplayName(rawName: String, lastNameFirst: Boolean): String {
        val trimmed = rawName.trim()
        if (!lastNameFirst || trimmed.isEmpty()) return trimmed
        if (trimmed.contains(',')) return trimmed
        if (looksLikeNumberOrCode(trimmed)) return trimmed

        val tokens = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.size < 2) return trimmed

        val lastLower = tokens.last().lowercase()
        if (lastLower in NON_PERSON_TAIL_WORDS) return trimmed

        // Preserve generational suffix attached to surname (e.g. "John Smith Jr." -> "Smith Jr., John")
        return if (tokens.size >= 3 && lastLower in GENERATIONAL_SUFFIXES) {
            val surnameWithSuffix = "${tokens[tokens.size - 2]} ${tokens.last()}"
            val givenNames = tokens.subList(0, tokens.size - 2).joinToString(" ")
            "$surnameWithSuffix, $givenNames"
        } else {
            val surname = tokens.last()
            val givenNames = tokens.subList(0, tokens.size - 1).joinToString(" ")
            "$surname, $givenNames"
        }
    }

    fun formatConversationTitle(names: List<String>, lastNameFirst: Boolean): String {
        if (names.isEmpty()) return ""
        val separator = if (lastNameFirst && names.size > 1) "; " else ", "
        return names.joinToString(separator) { formatDisplayName(it, lastNameFirst) }
    }

    private fun looksLikeNumberOrCode(value: String): Boolean {
        if (value.contains('@')) return true
        val digits = value.count { it.isDigit() }
        if (digits > 0) return true
        if (value.startsWith('+') || value.startsWith('#') || value.startsWith('*')) return true
        return false
    }
}
