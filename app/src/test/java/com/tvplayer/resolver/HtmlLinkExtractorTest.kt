package com.tvplayer.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlLinkExtractorTest {
    @Test
    fun resolvesRelativeUrl() {
        assertEquals(
            "https://example.com/player/embed/abc",
            HtmlLinkExtractor.normalizeUrl("/player/embed/abc", "https://example.com/page")
        )
    }

    @Test
    fun decodesAmpEntityDuringUrlNormalization() {
        assertEquals(
            "https://example.com/king.php?a=1&b=2",
            HtmlLinkExtractor.normalizeUrl("https://example.com/king.php?a=1&amp;b=2", "https://example.com/")
        )
    }

    @Test
    fun findsKingIframe() {
        val html = "<html><iframe src='https://example.com/king.php?id=123'></iframe></html>"
        assertEquals(
            "https://example.com/king.php?id=123",
            HtmlLinkExtractor.extractKingIframeUrl(html, "https://example.com/watch")
        )
    }

    @Test
    fun findsKingIframeFromDataSrc() {
        val html = "<html><iframe data-src='/king.php?id=456'></iframe></html>"
        assertEquals(
            "https://example.com/king.php?id=456",
            HtmlLinkExtractor.extractKingIframeUrl(html, "https://example.com/watch")
        )
    }

    @Test
    fun findsEmbedIframeFromDataSrc() {
        val html = "<html><iframe data-src='https://player.example.org/embed/abc123'></iframe></html>"
        assertEquals(
            "https://player.example.org/embed/abc123",
            HtmlLinkExtractor.extractLayer3EmbedUrl(html, "https://example.com/watch")
        )
    }

    @Test
    fun prefersKnownPlayerAndFiltersAdvertisingIframe() {
        val html = """
            <iframe src="https://ads.doubleclick.net/embed/tracker"></iframe>
            <iframe src="https://fallback.example.org/embed/fallback1"></iframe>
            <iframe data-src="https://dbx.molystream.org/embed/player123"></iframe>
        """.trimIndent()

        val candidates = HtmlLinkExtractor.extractLayer3EmbedCandidates(html, "https://example.com/wrapper")
        assertEquals("https://dbx.molystream.org/embed/player123", candidates.first())
        assertFalse(candidates.any { it.contains("doubleclick", ignoreCase = true) })
        assertTrue(candidates.any { it.contains("fallback1") })
    }

    @Test
    fun findsJsEscapedMolyEmbedUrl() {
        val html = """const player = "https:\/\/dbx.molystream.org\/embed\/abc123";"""
        val candidates = HtmlLinkExtractor.extractLayer3EmbedCandidates(html, "https://example.com/wrapper")
        assertTrue(candidates.contains("https://dbx.molystream.org/embed/abc123"))
    }

    @Test
    fun extractsPlaylistCandidate() {
        val html = "const stream = 'https://cdn.example.net/video/index.m3u8';"
        assertTrue(HtmlLinkExtractor.extractMasterCandidatesFromSource(html).any { it.endsWith("index.m3u8") })
    }

    @Test
    fun normalizesJavaScriptEscapedSlashes() {
        assertEquals(
            "https://dbx.molystream.org/embed/abc123",
            HtmlLinkExtractor.normalizeUrl(
                "https:\\/\\/dbx.molystream.org\\/embed\\/abc123",
                "https://example.com"
            )
        )
    }

    @Test
    fun findsKingUrlInDoubleEscapedJavaScriptHtml() {
        val html = """const frame = "https:\\/\\/media.example.com\\/king.php?id=789&amp;mode=tv";"""
        assertEquals(
            "https://media.example.com/king.php?id=789&mode=tv",
            HtmlLinkExtractor.extractKingIframeUrl(html, "https://example.com/watch")
        )
    }

    @Test
    fun findsMolyEmbedInDoubleEscapedJavaScriptHtml() {
        val html = """const player = "https:\\/\\/dbx.molystream.org\\/embed\\/abc123";"""
        assertTrue(
            HtmlLinkExtractor.extractLayer3EmbedCandidates(html, "https://example.com/watch")
                .contains("https://dbx.molystream.org/embed/abc123")
        )
    }

    @Test
    fun extractsDoubleEscapedPlaylistCandidateAndDecodesAmpEntity() {
        val html = """const stream = "https:\\/\\/cdn.example.net\\/video\\/index.m3u8?token=1&amp;x=2";"""
        assertTrue(
            HtmlLinkExtractor.extractMasterCandidatesFromSource(html)
                .any { it == "https://cdn.example.net/video/index.m3u8?token=1&x=2" }
        )
    }

    @Test
    fun keepsPlayerUrlWhenAdKeywordAppearsOnlyInPath() {
        val html = """<iframe src="https://player.example.org/embed/analytics-video"></iframe>"""
        assertTrue(
            HtmlLinkExtractor.extractLayer3EmbedCandidates(html, "https://example.com/wrapper")
                .contains("https://player.example.org/embed/analytics-video")
        )
    }
}
