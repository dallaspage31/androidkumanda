package com.kumandan.tv

import com.kumandan.tv.browser.StreamSniffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamSnifferTest {

    @Test
    fun capturesHdFilmCehennemiFastplayWithXSpAndReferer() {
        val captured = StreamSniffer.evaluateRequest(
            url = "https://fastplay.mom/hls/abc123/master.m3u8",
            requestHeaders = mapOf(
                "X-Sp" to "1734520000.k9a2z.31892381",
                "Referer" to "https://fastplay.mom/video/abc123",
                "User-Agent" to "Mozilla/5.0 Chrome/124",
                "Range" to "bytes=0-100",
                "Host" to "fastplay.mom"
            ),
            pageUrl = "https://www.hdfilmcehennemi.nl/dizi/dexter-resurrection-69/sezon-2/bolum-6-hd12/",
            fallbackUserAgent = "Mozilla/5.0 Fallback",
            cookieHeader = "session=xyz"
        )
        assertNotNull(captured)
        assertEquals(StreamSniffer.StreamKind.HLS, captured!!.kind)
        assertEquals("1734520000.k9a2z.31892381", captured.headers["X-Sp"])
        assertEquals("https://fastplay.mom/video/abc123", captured.headers["Referer"])
        assertEquals("https://fastplay.mom", captured.headers["Origin"])
        assertEquals("session=xyz", captured.headers["Cookie"])
        assertFalse("Hop-by-hop Range must be stripped", captured.headers.containsKey("Range"))
        assertFalse("Hop-by-hop Host must be stripped", captured.headers.containsKey("Host"))
    }

    @Test
    fun capturesDiziBoxMolystreamSheilaEndpointWithoutExtension() {
        val captured = StreamSniffer.evaluateRequest(
            url = "https://molystream.org/embed/sheila/987654",
            requestHeaders = mapOf("Referer" to "https://molystream.org/embed/987654"),
            pageUrl = "https://www.dizibox.live/dexter-resurrection-2-sezon-6-bolum-izle/2/",
            fallbackUserAgent = "Mozilla/5.0 Chrome/124"
        )
        assertNotNull(captured)
        assertEquals(StreamSniffer.StreamKind.HLS, captured!!.kind)
        assertEquals("https://molystream.org/embed/987654", captured.headers["Referer"])
        assertEquals("Mozilla/5.0 Chrome/124", captured.headers["User-Agent"])
    }

    @Test
    fun rejectsSegmentsAdsPreviewsAndStaticAssets() {
        assertNull(StreamSniffer.isPlayableStreamUrl("https://fastplay.mom/hls/audio_tr/seg-12.ts"))
        assertNull(StreamSniffer.isPlayableStreamUrl("https://cdn.example/video/chunk-44.m4s?sig=1"))
        assertNull(StreamSniffer.isPlayableStreamUrl("https://doubleclick.net/vast/preroll.mp4"))
        assertNull(StreamSniffer.isPlayableStreamUrl("https://site.com/trailer/fragman.mp4"))
        assertNull(StreamSniffer.isPlayableStreamUrl("https://site.com/assets/hover-preview.mp4"))
        assertNull(StreamSniffer.isPlayableStreamUrl("https://cdn.other.net/media/reklam_720p.mp4"))
        assertNull(StreamSniffer.isPlayableStreamUrl("https://cdn.other.net/media/sponsor_intro.mp4"))
        assertNull(StreamSniffer.isPlayableStreamUrl("https://casibom100.com/video/master.m3u8"))

        val genericMp4 = StreamSniffer.evaluateRequest(
            "https://unknown-cdn.example/clip/movie.mp4",
            emptyMap(),
            "https://site.example/watch",
            "Mozilla/5.0"
        )!!
        assertFalse("Unknown-host generic MP4 must not auto-open", StreamSniffer.shouldAutoOpenStream(genericMp4))

        val knownMp4 = StreamSniffer.evaluateRequest(
            "https://fastplay.mom/files/movie.mp4",
            emptyMap(),
            "https://www.hdfilmcehennemi.nl/film/a",
            "Mozilla/5.0"
        )!!
        assertTrue(StreamSniffer.shouldAutoOpenStream(knownMp4))

        val hls = StreamSniffer.evaluateRequest(
            "https://cdn.random.example/hls/master.m3u8",
            emptyMap(),
            "https://site.example/watch",
            "Mozilla/5.0"
        )!!
        assertTrue(StreamSniffer.shouldAutoOpenStream(hls))
    }

    @Test
    fun prioritizesMasterPlaylistOverSubVariantAndAudioPlaylists() {
        val master = StreamSniffer.evaluateRequest(
            "https://epikplayer.xyz/hls/dexter/master.m3u8",
            mapOf("Referer" to "https://epikplayer.xyz/e/1"),
            "https://dizimag.you/dexter-resurrection-2-sezon-6-bolum-fttf-83873/",
            "Mozilla/5.0"
        )!!
        val audioOnly = StreamSniffer.evaluateRequest(
            "https://epikplayer.xyz/hls/dexter/audio_tr.m3u8",
            mapOf("Referer" to "https://epikplayer.xyz/e/1"),
            "https://dizimag.you/dexter-resurrection-2-sezon-6-bolum-fttf-83873/",
            "Mozilla/5.0"
        )!!
        assertTrue(master.score > audioOnly.score)
    }

    @Test
    fun detectsSubtitlesAndFormatsTimestamps() {
        val trVtt = StreamSniffer.buildSubtitle("https://epikplayer.xyz/subs/dexter_tr.vtt")
        assertNotNull(trVtt)
        assertEquals("tr", trVtt!!.language)
        assertEquals("text/vtt", trVtt.mimeType)

        val enSrt = StreamSniffer.buildSubtitle("https://cdn.site/sub/en_full.srt?v=1")
        assertNotNull(enSrt)
        assertEquals("en", enSrt!!.language)
        assertEquals("application/x-subrip", enSrt.mimeType)

        assertNull(StreamSniffer.buildSubtitle("https://cdn.site/sprite/thumbnails.vtt"))

        assertEquals("00:00", StreamSniffer.formatTimeMs(0L))
        assertEquals("04:05", StreamSniffer.formatTimeMs(245_000L))
        assertEquals("1:02:03", StreamSniffer.formatTimeMs(3_723_000L))

        val flat = StreamSniffer.flattenHeaders(mapOf("Referer" to "https://a.com", "X-Sp" to "tok"))
        assertEquals(4, flat.size)
        assertEquals("Referer", flat[0])
        assertEquals("https://a.com", flat[1])
    }

    @Test
    fun redactsSensitiveHeadersAndRoundTripsStreamsList() {
        val safeUrl = StreamSniffer.extractSafeUrlForLog("https://fastplay.mom/hls/abc123/master.m3u8?token=SECRET123")
        assertFalse(safeUrl.contains("SECRET123"))
        assertTrue(safeUrl.startsWith("fastplay.mom/hls/abc123"))

        val redacted = StreamSniffer.redactHeadersForLog(
            mapOf(
                "Referer" to "https://fastplay.mom/video/secret-id",
                "Origin" to "https://fastplay.mom",
                "X-Sp" to "1734520000.k9a2z.31892381",
                "Cookie" to "cf_clearance=TOP_SECRET",
                "User-Agent" to "Mozilla/5.0 Chrome/124"
            )
        )
        assertFalse(redacted.contains("TOP_SECRET"))
        assertFalse(redacted.contains("31892381"))
        assertFalse(redacted.contains("secret-id"))
        assertTrue(redacted.contains("X-Sp=[gizli]"))
        assertTrue(redacted.contains("Cookie=[gizli]"))
        assertTrue(redacted.contains("Referer=fastplay.mom"))

        val list = listOf(
            StreamSniffer.evaluateRequest(
                "https://fastplay.mom/hls/a/master.m3u8",
                mapOf("X-Sp" to "tok1", "Referer" to "https://fastplay.mom/v/a"),
                "https://www.hdfilmcehennemi.nl/film-a",
                "Mozilla/5.0"
            )!!,
            StreamSniffer.evaluateRequest(
                "https://molystream.org/embed/sheila/9876",
                mapOf("Referer" to "https://molystream.org/embed/9876"),
                "https://www.dizibox.live/show/ep1",
                "Mozilla/5.0"
            )!!
        )
        val roundTripped = StreamSniffer.parseStreamsJson(StreamSniffer.serializeStreamsJson(list))
        assertEquals(2, roundTripped.size)
        assertEquals("tok1", roundTripped[0].headers["X-Sp"])
        assertEquals("https://molystream.org/embed/sheila/9876", roundTripped[1].url)
    }
}
