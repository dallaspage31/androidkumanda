package com.kumandan.tv.browser

import java.util.Locale

/**
 * Pure (Android-free) stream and subtitle URL sniffer used by BrowserActivity
 * to hand off real HLS/MP4/DASH playback from the constrained Android 9 WebView
 * directly to the native hardware-accelerated Media3 ExoPlayer.
 */
object StreamSniffer {

    enum class StreamKind {
        HLS,
        DASH,
        MP4
    }

    data class CapturedSubtitle(
        val url: String,
        val label: String,
        val language: String,
        val mimeType: String
    )

    data class CapturedStream(
        val url: String,
        val kind: StreamKind,
        val headers: Map<String, String>,
        val score: Int,
        val hostLabel: String
    )

    private val HOP_BY_HOP_OR_BROWSER_HEADERS = setOf(
        "host",
        "connection",
        "content-length",
        "accept-encoding",
        "range",
        "if-range",
        "if-none-match",
        "if-modified-since",
        "sec-fetch-site",
        "sec-fetch-mode",
        "sec-fetch-dest",
        "sec-ch-ua",
        "sec-ch-ua-mobile",
        "sec-ch-ua-platform",
        "upgrade-insecure-requests",
        "priority"
    )

    private val AD_OR_PREVIEW_TOKENS = listOf(
        "doubleclick",
        "googlesyndication",
        "googleadservices",
        "imasdk",
        "/preroll",
        "preroll.",
        "midroll",
        "vast.xml",
        "/vast?",
        "vpaid",
        "popads",
        "adsterra",
        "propellerads",
        "exoclick",
        "clickadu",
        "/adserver/",
        "/ads/",
        "/advert",
        "banner",
        "thumbnail",
        "thumb_",
        "/preview",
        "preview.",
        "teaser",
        "fragman",
        "trailer",
        "sample.",
        "sprite",
        "storyboard",
        "reklam",
        "sponsor",
        "promo",
        "bonus",
        "bahis",
        "casino",
        "outstream",
        "instream",
        "advideo",
        "ad_video",
        "video_ad",
        "postroll",
        "commercial",
        "autoplay_preview"
    )

    private val KNOWN_PLAYER_HOST_TOKENS = listOf(
        "fastplay",
        "setplay",
        "closeload",
        "rapidrame",
        "molystream",
        "vidmoly",
        "japierdolevid",
        "epikplayer",
        "hdfilmcehennemi",
        "vidrame",
        "sibnet",
        "ok.ru",
        "vk.com",
        "myvi",
        "streamtape",
        "filemoon",
        "dood",
        "voe.",
        "mixdrop",
        "videopark"
    )

    fun isPlayableStreamUrl(url: String?): StreamKind? {
        if (url.isNullOrBlank()) return null
        val lower = url.trim().lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null

        val host = AdBlockEngine.extractHost(lower) ?: return null
        if (AdBlockEngine.isAdOrBettingDomain(host)) return null
        if (AD_OR_PREVIEW_TOKENS.any { lower.contains(it) }) return null

        val pathOnly = lower.substringBefore('?').substringBefore('#')

        // Reject segment chunks / init files / images / scripts immediately
        if (pathOnly.endsWith(".ts") ||
            pathOnly.endsWith(".m4s") ||
            pathOnly.endsWith(".cmfv") ||
            pathOnly.endsWith(".cmfa") ||
            pathOnly.endsWith(".key") ||
            pathOnly.endsWith(".jpg") ||
            pathOnly.endsWith(".jpeg") ||
            pathOnly.endsWith(".png") ||
            pathOnly.endsWith(".webp") ||
            pathOnly.endsWith(".gif") ||
            pathOnly.endsWith(".svg") ||
            pathOnly.endsWith(".js") ||
            pathOnly.endsWith(".css") ||
            pathOnly.endsWith(".woff") ||
            pathOnly.endsWith(".woff2") ||
            pathOnly.endsWith(".json") ||
            pathOnly.endsWith(".html") ||
            pathOnly.endsWith(".php")
        ) {
            return null
        }

        // DiziBox molystream HLS endpoint has no .m3u8 extension: /embed/sheila/<id>
        if (host.contains("molystream") && pathOnly.contains("/embed/sheila/")) {
            return StreamKind.HLS
        }

        if (pathOnly.endsWith(".m3u8") ||
            pathOnly.endsWith(".m3u") ||
            lower.contains(".m3u8?") ||
            (lower.contains("format=m3u8") || lower.contains("mime=m3u8"))
        ) {
            return StreamKind.HLS
        }

        if (pathOnly.endsWith(".mpd") || lower.contains(".mpd?")) {
            return StreamKind.DASH
        }

        if (pathOnly.endsWith(".mp4") || pathOnly.endsWith(".mkv") || pathOnly.endsWith(".webm")) {
            // Skip tiny UI clips / hover previews commonly placed under /assets/ or /images/
            if (pathOnly.contains("/assets/") || pathOnly.contains("/static/") || pathOnly.contains("/logo")) {
                return null
            }
            return StreamKind.MP4
        }

        // HDFilmCehennemi fastplay.mom / tokenized HLS playlists served without .m3u8 extension
        if (KNOWN_PLAYER_HOST_TOKENS.any { host.contains(it) }) {
            if (pathOnly.contains("/hls/") || pathOnly.endsWith("/playlist") || pathOnly.contains("/manifest")) {
                return StreamKind.HLS
            }
            if (lower.contains("x-sp") || lower.contains("/stream/")) {
                return StreamKind.HLS
            }
        }

        return null
    }

    fun isSubtitleUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.trim().lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val host = AdBlockEngine.extractHost(lower) ?: return false
        if (AdBlockEngine.isAdOrBettingDomain(host)) return false
        if (lower.contains("sprite") || lower.contains("thumb") || lower.contains("storyboard")) return false
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        return pathOnly.endsWith(".vtt") || pathOnly.endsWith(".srt")
    }

    fun buildSubtitle(url: String): CapturedSubtitle? {
        if (!isSubtitleUrl(url)) return null
        val lower = url.lowercase(Locale.US)
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        val isSrt = pathOnly.endsWith(".srt")
        val mime = if (isSrt) "application/x-subrip" else "text/vtt"
        val (lang, label) = when {
            lower.contains("tur") || lower.contains("/tr") || lower.contains("_tr") || lower.contains(".tr.") || lower.contains("altyazi") ->
                "tr" to "Türkçe"
            lower.contains("eng") || lower.contains("/en") || lower.contains("_en") || lower.contains(".en.") ->
                "en" to "English"
            else -> "tr" to "Altyazı"
        }
        return CapturedSubtitle(url = url, label = label, language = lang, mimeType = mime)
    }

    fun sanitizeHeaders(
        rawHeaders: Map<String, String>?,
        fallbackReferer: String? = null,
        fallbackUserAgent: String? = null,
        cookieHeader: String? = null
    ): Map<String, String> {
        val clean = LinkedHashMap<String, String>()
        if (rawHeaders != null) {
            for ((k, v) in rawHeaders) {
                val key = k.trim()
                val value = v.trim()
                if (key.isEmpty() || value.isEmpty()) continue
                if (key.lowercase(Locale.US) in HOP_BY_HOP_OR_BROWSER_HEADERS) continue
                clean[key] = value
            }
        }
        val hasReferer = clean.keys.any { it.equals("Referer", ignoreCase = true) }
        if (!hasReferer && !fallbackReferer.isNullOrBlank()) {
            clean["Referer"] = fallbackReferer.trim()
        }
        val hasOrigin = clean.keys.any { it.equals("Origin", ignoreCase = true) }
        if (!hasOrigin) {
            val ref = clean.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
            val origin = extractOrigin(ref)
            if (origin != null) {
                clean["Origin"] = origin
            }
        }
        val hasUa = clean.keys.any { it.equals("User-Agent", ignoreCase = true) }
        if (!hasUa && !fallbackUserAgent.isNullOrBlank()) {
            clean["User-Agent"] = fallbackUserAgent.trim()
        }
        val hasCookie = clean.keys.any { it.equals("Cookie", ignoreCase = true) }
        if (!hasCookie && !cookieHeader.isNullOrBlank()) {
            clean["Cookie"] = cookieHeader.trim()
        }
        return clean
    }

    fun extractOrigin(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val schemeIdx = url.indexOf("://")
        if (schemeIdx <= 0) return null
        val slashIdx = url.indexOf('/', schemeIdx + 3)
        return if (slashIdx > 0) url.substring(0, slashIdx) else url.substringBefore('?').substringBefore('#')
    }

    fun scoreStream(url: String, kind: StreamKind, headers: Map<String, String>): Int {
        val lower = url.lowercase(Locale.US)
        var score = when (kind) {
            StreamKind.HLS -> 60
            StreamKind.DASH -> 50
            StreamKind.MP4 -> 40
        }
        if (lower.contains("master.m3u8") || lower.contains("playlist.m3u8")) score += 35
        else if (lower.contains("index.m3u8")) score += 25
        else if (lower.contains("/embed/sheila/")) score += 30
        if (lower.contains("1080")) score += 15
        else if (lower.contains("720")) score += 8
        // Demote audio-only / subtitle / low-res variant sub-playlists
        if (lower.contains("audio") && !lower.contains("master")) score -= 45
        if (lower.contains("sub") && lower.contains(".m3u8")) score -= 50
        if (lower.contains("360p") || lower.contains("240p") || lower.contains("144p")) score -= 20
        if (headers.keys.any { it.equals("X-Sp", ignoreCase = true) }) score += 20
        if (headers.keys.any { it.equals("Referer", ignoreCase = true) }) score += 5
        val host = AdBlockEngine.extractHost(lower).orEmpty()
        if (KNOWN_PLAYER_HOST_TOKENS.any { host.contains(it) }) score += 15
        return score
    }

    fun evaluateRequest(
        url: String?,
        requestHeaders: Map<String, String>?,
        pageUrl: String?,
        fallbackUserAgent: String?,
        cookieHeader: String? = null
    ): CapturedStream? {
        val kind = isPlayableStreamUrl(url) ?: return null
        val safeUrl = url!!.trim()
        val headers = sanitizeHeaders(
            rawHeaders = requestHeaders,
            fallbackReferer = pageUrl,
            fallbackUserAgent = fallbackUserAgent,
            cookieHeader = cookieHeader
        )
        val host = AdBlockEngine.extractHost(safeUrl) ?: "stream"
        val hostLabel = host.removePrefix("www.").removePrefix("cdn-").removePrefix("cdn.")
            .substringBefore('.')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        return CapturedStream(
            url = safeUrl,
            kind = kind,
            headers = headers,
            score = scoreStream(safeUrl, kind, headers),
            hostLabel = hostLabel
        )
    }

    /**
     * Prevents short ad/sponsor/promo MP4 clips on arbitrary domains from automatically
     * hijacking playback. Generic MP4s remain manually launchable via the toolbar button.
     */
    fun shouldAutoOpenStream(stream: CapturedStream): Boolean {
        if (stream.kind == StreamKind.HLS || stream.kind == StreamKind.DASH) {
            return true
        }
        val host = AdBlockEngine.extractHost(stream.url).orEmpty()
        return KNOWN_PLAYER_HOST_TOKENS.any { host.contains(it) }
    }

    fun formatTimeMs(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L)) / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    fun mimeTypeFor(kind: StreamKind): String {
        return when (kind) {
            StreamKind.HLS -> "application/x-mpegURL"
            StreamKind.DASH -> "application/dash+xml"
            StreamKind.MP4 -> "video/mp4"
        }
    }

    /**
     * Converts header map into the "Key1", "Val1", "Key2", "Val2" StringArray convention
     * accepted by MX Player, Just Player, Nova Video Player, and MPV/VLC variants.
     */
    fun flattenHeaders(headers: Map<String, String>): Array<String> {
        val out = ArrayList<String>(headers.size * 2)
        for ((k, v) in headers) {
            out.add(k)
            out.add(v)
        }
        return out.toTypedArray()
    }

    /**
     * Strips sensitive values (cookies, auth/X-Sp tokens, query params) so stream diagnostics
     * can be safely inspected in the LAN web console (/api/logs).
     */
    fun extractSafeUrlForLog(url: String?): String {
        if (url.isNullOrBlank()) return "(yok)"
        val noQuery = url.trim().substringBefore('?').substringBefore('#')
        val host = AdBlockEngine.extractHost(noQuery) ?: "unknown"
        val afterHost = noQuery.substringAfter(host, "")
        val shortPath = if (afterHost.length > 36) afterHost.take(36) + "…" else afterHost
        return "$host$shortPath"
    }

    fun redactHeadersForLog(headers: Map<String, String>): String {
        if (headers.isEmpty()) return "none"
        return headers.entries.joinToString(", ") { (k, v) ->
            val kl = k.lowercase(Locale.US)
            when {
                kl == "referer" || kl == "origin" -> "$k=${AdBlockEngine.extractHost(v) ?: "set"}"
                kl == "user-agent" -> "$k=set"
                kl == "cookie" || kl == "authorization" || kl == "x-sp" || kl.contains("token") -> "$k=[gizli]"
                else -> k
            }
        }
    }

    fun serializeStreamsJson(streams: List<CapturedStream>): String {
        val arr = org.json.JSONArray()
        for (s in streams) {
            val hObj = org.json.JSONObject()
            for ((k, v) in s.headers) hObj.put(k, v)
            arr.put(
                org.json.JSONObject().apply {
                    put("url", s.url)
                    put("kind", s.kind.name)
                    put("score", s.score)
                    put("hostLabel", s.hostLabel)
                    put("headers", hObj)
                }
            )
        }
        return arr.toString()
    }

    fun parseStreamsJson(raw: String?): List<CapturedStream> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("url").trim()
                    if (u.isEmpty()) continue
                    val kind = try {
                        StreamKind.valueOf(o.optString("kind", StreamKind.HLS.name))
                    } catch (_: Throwable) {
                        StreamKind.HLS
                    }
                    val hObj = o.optJSONObject("headers")
                    val headers = LinkedHashMap<String, String>()
                    if (hObj != null) {
                        val it = hObj.keys()
                        while (it.hasNext()) {
                            val k = it.next()
                            val v = hObj.optString(k)
                            if (k.isNotBlank() && v.isNotBlank()) headers[k] = v
                        }
                    }
                    add(
                        CapturedStream(
                            url = u,
                            kind = kind,
                            headers = headers,
                            score = o.optInt("score", 50),
                            hostLabel = o.optString("hostLabel", "Stream").ifBlank { "Stream" }
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
