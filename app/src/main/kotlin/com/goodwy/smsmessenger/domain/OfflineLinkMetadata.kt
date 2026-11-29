package com.goodwy.smsmessenger.domain

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

enum class LinkCategory {
    WEB,
    VIDEO,
    CODE,
    MAPS,
    SHOPPING,
    SOCIAL,
    DOCS,
    NEWS
}

data class OfflineLinkPreview(
    val url: String,
    val domain: String,
    val serviceLabel: String,
    val title: String,
    val subtitle: String,
    val isHttps: Boolean,
    val category: LinkCategory
)

object OfflineLinkMetadata {
    private const val MAX_CACHE_ENTRIES = 128
    private val urlRegex = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
    private val trailingPunctuation = charArrayOf('.', ',', '!', '?', ';', ':', ')', ']', '}', '\'', '"')

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, OfflineLinkPreview>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, OfflineLinkPreview>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    fun extractUrls(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        urlRegex.findAll(text).forEach { match ->
            val cleaned = cleanUrl(match.value)
            if (cleaned.isNotEmpty()) {
                seen.add(cleaned)
            }
        }
        return seen.toList()
    }

    fun parseFirst(text: String): OfflineLinkPreview? {
        val firstUrl = extractUrls(text).firstOrNull() ?: return null
        return parse(firstUrl)
    }

    fun parse(rawUrl: String): OfflineLinkPreview? {
        val cleaned = cleanUrl(rawUrl)
        if (cleaned.isEmpty()) return null

        synchronized(cacheLock) {
            lruCache[cleaned]?.let { return it }
        }

        val uri = try {
            URI(cleaned)
        } catch (_: Exception) {
            return null
        }

        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null

        val rawHost = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        val domain = rawHost.removePrefix("www.").removePrefix("m.")
        val isHttps = scheme == "https"

        val pathSegments = (uri.rawPath ?: "")
            .split('/')
            .filter { it.isNotBlank() }
            .map { safeDecode(it) }

        val (serviceLabel, category) = classifyService(domain, pathSegments)
        val title = buildTitle(domain, serviceLabel, pathSegments, uri.rawQuery)
        val subtitle = buildSubtitle(domain, pathSegments, isHttps)

        val preview = OfflineLinkPreview(
            url = cleaned,
            domain = domain,
            serviceLabel = serviceLabel,
            title = title,
            subtitle = subtitle,
            isHttps = isHttps,
            category = category
        )

        synchronized(cacheLock) {
            lruCache[cleaned] = preview
        }
        return preview
    }

    fun clearCache() {
        synchronized(cacheLock) {
            lruCache.clear()
        }
    }

    private fun cleanUrl(url: String): String {
        var result = url.trim()
        while (result.isNotEmpty() && result.last() in trailingPunctuation) {
            // Keep balanced closing parenthesis if the URL contains an opening one (e.g., Wikipedia links)
            if (result.last() == ')' && result.count { it == '(' } >= result.count { it == ')' }) {
                break
            }
            result = result.dropLast(1)
        }
        return result
    }

    private fun classifyService(domain: String, pathSegments: List<String>): Pair<String, LinkCategory> {
        return when {
            domain == "github.com" || domain.endsWith(".github.com") -> "GitHub" to LinkCategory.CODE
            domain == "gitlab.com" || domain.endsWith(".gitlab.com") -> "GitLab" to LinkCategory.CODE
            domain == "codeberg.org" -> "Codeberg" to LinkCategory.CODE
            domain == "stackoverflow.com" -> "Stack Overflow" to LinkCategory.CODE
            domain == "youtube.com" || domain == "youtu.be" -> "YouTube" to LinkCategory.VIDEO
            domain == "vimeo.com" -> "Vimeo" to LinkCategory.VIDEO
            domain == "twitch.tv" -> "Twitch" to LinkCategory.VIDEO
            domain == "maps.google.com" || domain == "maps.app.goo.gl" || domain == "openstreetmap.org" ||
                (domain == "google.com" && pathSegments.firstOrNull() == "maps") -> "Maps" to LinkCategory.MAPS
            domain == "docs.google.com" || domain == "drive.google.com" || domain == "notion.so" -> "Documents" to LinkCategory.DOCS
            domain.endsWith("wikipedia.org") -> "Wikipedia" to LinkCategory.NEWS
            domain == "reddit.com" || domain == "old.reddit.com" -> "Reddit" to LinkCategory.SOCIAL
            domain == "x.com" || domain == "twitter.com" -> "X / Twitter" to LinkCategory.SOCIAL
            domain == "instagram.com" -> "Instagram" to LinkCategory.SOCIAL
            domain == "linkedin.com" -> "LinkedIn" to LinkCategory.SOCIAL
            domain.startsWith("amazon.") || domain == "ebay.com" || domain == "etsy.com" -> "Shopping" to LinkCategory.SHOPPING
            domain == "news.ycombinator.com" || domain == "medium.com" || domain.endsWith(".substack.com") -> "Article" to LinkCategory.NEWS
            else -> "Web Link" to LinkCategory.WEB
        }
    }

    private fun buildTitle(
        domain: String,
        serviceLabel: String,
        pathSegments: List<String>,
        rawQuery: String?
    ): String {
        // GitHub special formatting: /owner/repo/issues/113
        if (domain == "github.com" && pathSegments.size >= 2) {
            val owner = pathSegments[0]
            val repo = pathSegments[1]
            return when {
                pathSegments.size >= 4 && pathSegments[2] == "issues" -> "$owner/$repo · Issue #${pathSegments[3]}"
                pathSegments.size >= 4 && pathSegments[2] == "pull" -> "$owner/$repo · PR #${pathSegments[3]}"
                pathSegments.size >= 4 && pathSegments[2] == "releases" -> "$owner/$repo · Release"
                else -> "$owner/$repo"
            }
        }

        // YouTube video ID hint
        if (domain == "youtube.com" || domain == "youtu.be") {
            val videoId = if (domain == "youtu.be") {
                pathSegments.firstOrNull()
            } else {
                extractQueryParam(rawQuery, "v") ?: pathSegments.getOrNull(1).takeIf { pathSegments.firstOrNull() == "shorts" }
            }
            if (!videoId.isNullOrBlank()) {
                return "YouTube Video ($videoId)"
            }
        }

        // Wikipedia article title
        if (domain.endsWith("wikipedia.org") && pathSegments.size >= 2 && pathSegments[0] == "wiki") {
            return humanizeSlug(pathSegments[1])
        }

        // Generic meaningful slug from deepest non-numeric path segment
        val meaningfulSegment = pathSegments.lastOrNull { segment ->
            segment.length > 2 && !segment.all { it.isDigit() }
        } ?: pathSegments.lastOrNull()

        if (!meaningfulSegment.isNullOrBlank()) {
            val humanized = humanizeSlug(meaningfulSegment)
            if (humanized.isNotBlank()) {
                return humanized
            }
        }

        return if (serviceLabel != "Web Link") serviceLabel else domain
    }

    private fun buildSubtitle(domain: String, pathSegments: List<String>, isHttps: Boolean): String {
        val protocolTag = if (isHttps) "HTTPS" else "HTTP"
        val shortPath = if (pathSegments.isEmpty()) {
            ""
        } else {
            "/" + pathSegments.take(2).joinToString("/")
        }
        return "$protocolTag · $domain$shortPath"
    }

    private fun humanizeSlug(segment: String): String {
        val withoutExt = segment.replace(Regex("""\.(html?|php|aspx?|jsp)$""", RegexOption.IGNORE_CASE), "")
        val words = withoutExt
            .replace('_', ' ')
            .replace('-', ' ')
            .replace('+', ' ')
            .trim()
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }

        if (words.isEmpty()) return ""
        return words.joinToString(" ") { word ->
            if (word.length <= 2 && word.all { it.isUpperCase() }) {
                word
            } else {
                word.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase() else ch.toString() }
            }
        }.take(80)
    }

    private fun extractQueryParam(rawQuery: String?, key: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        return rawQuery.split('&')
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx > 0) pair.substring(0, idx) to pair.substring(idx + 1) else null
            }
            .firstOrNull { it.first == key }
            ?.second
            ?.let { safeDecode(it) }
    }

    private fun safeDecode(value: String): String {
        return try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }
}
