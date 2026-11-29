package com.goodwy.smsmessenger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OfflineLinkMetadataTest {

    @Before
    fun setUp() {
        OfflineLinkMetadata.clearCache()
    }

    @Test
    fun extractsMultipleUrlsAndStripsTrailingPunctuation() {
        val text = "Check https://github.com/Goodwy/Messages/issues/113, and also (https://example.org/hello-world)!"
        val urls = OfflineLinkMetadata.extractUrls(text)
        assertEquals(
            listOf(
                "https://github.com/Goodwy/Messages/issues/113",
                "https://example.org/hello-world"
            ),
            urls
        )
    }

    @Test
    fun keepsBalancedParenthesesInWikipediaUrls() {
        val text = "Read https://en.wikipedia.org/wiki/Kotlin_(programming_language)."
        val urls = OfflineLinkMetadata.extractUrls(text)
        assertEquals(listOf("https://en.wikipedia.org/wiki/Kotlin_(programming_language)"), urls)
    }

    @Test
    fun parsesGitHubIssueUrlLocally() {
        val preview = OfflineLinkMetadata.parse("https://github.com/Goodwy/Messages/issues/113")
        assertNotNull(preview)
        assertEquals("GitHub", preview!!.serviceLabel)
        assertEquals(LinkCategory.CODE, preview.category)
        assertEquals("Goodwy/Messages · Issue #113", preview.title)
        assertEquals("github.com", preview.domain)
        assertTrue(preview.isHttps)
    }

    @Test
    fun parsesYouTubeVideoIdLocally() {
        val preview = OfflineLinkMetadata.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertNotNull(preview)
        assertEquals("YouTube", preview!!.serviceLabel)
        assertEquals(LinkCategory.VIDEO, preview.category)
        assertEquals("YouTube Video (dQw4w9WgXcQ)", preview.title)
    }

    @Test
    fun parsesGenericHttpSlugAndMarksNonHttps() {
        val preview = OfflineLinkMetadata.parse("http://www.example.com/blog/offline-privacy-guide.html")
        assertNotNull(preview)
        assertEquals("Web Link", preview!!.serviceLabel)
        assertEquals("Offline Privacy Guide", preview.title)
        assertEquals("example.com", preview.domain)
        assertFalse(preview.isHttps)
    }

    @Test
    fun rejectsUnsupportedSchemesAndMalformedUrls() {
        assertNull(OfflineLinkMetadata.parse("javascript:alert(1)"))
        assertNull(OfflineLinkMetadata.parse("not a url"))
        assertNull(OfflineLinkMetadata.parseFirst("No links in this message"))
    }
}
