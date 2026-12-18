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
        assertNull(StreamSniffer.isPlayableStreamUrl("https://casibom100.com/video/master.m3u8"))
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
}
