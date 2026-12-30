package com.kumandan.tv.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure (Android-free) JSON codec for everything Kumandan persists.
 *
 * IMPORTANT: The field names written here are the on-disk format of the user's saved
 * button rules, config and bookmarks. Never rename or drop a field; only add new optional
 * fields with safe defaults so that settings created by older versions keep loading.
 */
object ConfigJsonCodec {

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "https://www.google.com"
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun parseStringList(arr: JSONArray?): List<String>? {
        if (arr == null) return null
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }

    // ---------------------------------------------------------------- Config

    fun parseConfigObject(obj: JSONObject): AppConfig {
        val watchdogList = parseStringList(obj.optJSONArray("watchdogPackages"))
            ?: AppConfig.DEFAULT_WATCHDOG_PACKAGES
        val pinnedList = parseStringList(obj.optJSONArray("pinnedPackages")) ?: emptyList()
        val hiddenList = parseStringList(obj.optJSONArray("hiddenPackages")) ?: emptyList()
        val rawOta = obj.optString("otaUrl", "").trim()
        val zoom = obj.optInt("browserZoomPercent", 100).coerceIn(80, 180)
        val cursorSpeed = obj.optInt("cursorSpeedMode", 1).coerceIn(0, 2)
        val navMode = obj.optInt("browserNavMode", AppConfig.NAV_MODE_SMART_FOCUS)
            .coerceIn(AppConfig.NAV_MODE_SMART_FOCUS, AppConfig.NAV_MODE_CURSOR)
        val engine = obj.optInt("browserEngine", AppConfig.ENGINE_GECKO)
            .coerceIn(AppConfig.ENGINE_GECKO, AppConfig.ENGINE_WEBVIEW)

        return AppConfig(
            watchdogEnabled = obj.optBoolean("watchdogEnabled", true),
            watchdogPackages = watchdogList,
            alwaysBlockLiveTv = obj.optBoolean("alwaysBlockLiveTv", false),
            launcherTakeoverEnabled = obj.optBoolean("launcherTakeoverEnabled", false),
            pinnedPackages = pinnedList,
            hiddenPackages = hiddenList,
            adBlockEnabled = obj.optBoolean("adBlockEnabled", true),
            strictRedirectGuard = obj.optBoolean("strictRedirectGuard", true),
            desktopUserAgent = obj.optBoolean("desktopUserAgent", false),
            browserZoomPercent = zoom,
            cursorSpeedMode = cursorSpeed,
            browserNavMode = navMode,
            browserEngine = engine,
            autoNativePlayer = obj.optBoolean("autoNativePlayer", true),
            playerBufferMb = BufferAdvisor.normalizeMb(obj.optInt("playerBufferMb", BufferAdvisor.DEFAULT_BUFFER_MB)),
            webServerEnabled = obj.optBoolean("webServerEnabled", true),
            webServerPort = obj.optInt("webServerPort", 8765).coerceIn(1024, 65535),
            webPinEnabled = obj.optBoolean("webPinEnabled", false),
            webPinCode = obj.optString("webPinCode", "").trim(),
            otaUrl = rawOta.ifBlank { AppConfig.DEFAULT_OTA_URL }
        )
    }

    fun configToJsonObject(cfg: AppConfig): JSONObject {
        return JSONObject().apply {
            put("watchdogEnabled", cfg.watchdogEnabled)
            put("watchdogPackages", JSONArray(cfg.watchdogPackages))
            put("alwaysBlockLiveTv", cfg.alwaysBlockLiveTv)
            put("launcherTakeoverEnabled", cfg.launcherTakeoverEnabled)
            put("pinnedPackages", JSONArray(cfg.pinnedPackages))
            put("hiddenPackages", JSONArray(cfg.hiddenPackages))
            put("adBlockEnabled", cfg.adBlockEnabled)
            put("strictRedirectGuard", cfg.strictRedirectGuard)
            put("desktopUserAgent", cfg.desktopUserAgent)
            put("browserZoomPercent", cfg.browserZoomPercent)
            put("cursorSpeedMode", cfg.cursorSpeedMode)
            put("browserNavMode", cfg.browserNavMode)
            put("browserEngine", cfg.browserEngine)
            put("autoNativePlayer", cfg.autoNativePlayer)
            put("playerBufferMb", BufferAdvisor.normalizeMb(cfg.playerBufferMb))
            put("webServerEnabled", cfg.webServerEnabled)
            put("webServerPort", cfg.webServerPort)
            put("webPinEnabled", cfg.webPinEnabled)
            put("webPinCode", cfg.webPinCode)
            put("otaUrl", cfg.otaUrl)
        }
    }

    // ---------------------------------------------------------------- Rules

    fun parseRulesArray(arr: JSONArray): List<ButtonRule> {
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                if (id.isBlank()) continue
                val keyCode = obj.optInt("keyCode", 0)
                val scanCode = obj.optInt("scanCode", 0)
                val longRaw = obj.optString("longPressActionType", "").trim()
                val longAction = if (longRaw.isNotEmpty()) {
                    ButtonActionType.fromNameOrDefault(longRaw)
                } else {
                    null
                }
                val excludedSet = parseStringList(obj.optJSONArray("excludedPackages"))?.toSet() ?: emptySet()

                add(
                    ButtonRule(
                        id = id,
                        label = obj.optString("label", "Tuş"),
                        keyCode = keyCode,
                        scanCode = scanCode,
                        matchKeyCodeOnly = obj.optBoolean("matchKeyCodeOnly", keyCode > 0),
                        actionType = ButtonActionType.fromNameOrDefault(obj.optString("actionType", "")),
                        targetPackage = obj.optString("targetPackage", "").ifBlank { null },
                        targetAppLabel = obj.optString("targetAppLabel", "").ifBlank { null },
                        targetUrl = obj.optString("targetUrl", "").ifBlank { null },
                        longPressActionType = longAction,
                        longPressTargetPackage = obj.optString("longPressTargetPackage", "").ifBlank { null },
                        longPressTargetAppLabel = obj.optString("longPressTargetAppLabel", "").ifBlank { null },
                        longPressTargetUrl = obj.optString("longPressTargetUrl", "").ifBlank { null },
                        excludedPackages = excludedSet,
                        enabled = obj.optBoolean("enabled", true)
                    )
                )
            }
        }
    }

    fun rulesToJsonArray(list: List<ButtonRule>): JSONArray {
        val arr = JSONArray()
        for (r in list) {
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("label", r.label)
                    put("keyCode", r.keyCode)
                    put("scanCode", r.scanCode)
                    put("matchKeyCodeOnly", r.matchKeyCodeOnly)
                    put("actionType", r.actionType.name)
                    put("actionTitleTr", r.actionType.titleTr)
                    put("targetPackage", r.targetPackage ?: "")
                    put("targetAppLabel", r.targetAppLabel ?: "")
                    put("targetUrl", r.targetUrl ?: "")
                    put("longPressActionType", r.longPressActionType?.name ?: "")
                    put("longPressActionTitleTr", r.longPressActionType?.titleTr ?: "")
                    put("longPressTargetPackage", r.longPressTargetPackage ?: "")
                    put("longPressTargetAppLabel", r.longPressTargetAppLabel ?: "")
                    put("longPressTargetUrl", r.longPressTargetUrl ?: "")
                    put("excludedPackages", JSONArray(r.excludedPackages.toList()))
                    put("enabled", r.enabled)
                }
            )
        }
        return arr
    }

    // ---------------------------------------------------------------- Bookmarks

    fun parseBookmarksArray(arr: JSONArray): List<WebBookmark> {
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val url = obj.optString("url")
                if (id.isBlank() || url.isBlank()) continue
                add(
                    WebBookmark(
                        id = id,
                        title = obj.optString("title", url),
                        url = normalizeUrl(url),
                        colorHex = obj.optString("colorHex", "#0EA5E9")
                    )
                )
            }
        }
    }

    fun bookmarksToJsonArray(list: List<WebBookmark>): JSONArray {
        val arr = JSONArray()
        for (b in list) {
            arr.put(
                JSONObject().apply {
                    put("id", b.id)
                    put("title", b.title)
                    put("url", b.url)
                    put("colorHex", b.colorHex)
                }
            )
        }
        return arr
    }

    // ---------------------------------------------------------------- Watch History & Monograms

    fun parseWatchHistoryArray(arr: JSONArray): List<WatchHistoryItem> {
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url").trim()
                if (url.isBlank()) continue
                add(
                    WatchHistoryItem(
                        url = normalizeUrl(url),
                        title = obj.optString("title", url).ifBlank { url },
                        siteName = obj.optString("siteName", "").ifBlank { "Web" },
                        updatedAtMs = obj.optLong("updatedAtMs", 0L),
                        positionMs = obj.optLong("positionMs", 0L).coerceAtLeast(0L),
                        durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L)
                    )
                )
            }
        }
    }

    fun watchHistoryToJsonArray(list: List<WatchHistoryItem>): JSONArray {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("url", item.url)
                    put("title", item.title)
                    put("siteName", item.siteName)
                    put("updatedAtMs", item.updatedAtMs)
                    if (item.positionMs > 0L) put("positionMs", item.positionMs)
                    if (item.durationMs > 0L) put("durationMs", item.durationMs)
                }
            )
        }
        return arr
    }

    fun shouldRecordWatchHistory(url: String, pageTitle: String?): Boolean {
        val trimmed = url.trim()
        val lower = trimmed.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false

        val afterScheme = lower.substringAfter("://")
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore(':')
        if (host.isEmpty()) return false

        val searchHosts = listOf("google.", "bing.", "yandex.", "duckduckgo.", "yahoo.")
        if (searchHosts.any { host.contains(it) }) return false

        val pathAndQuery = afterScheme.substringAfter('/', "")
        val cleanPath = pathAndQuery.substringBefore('?').substringBefore('#').trim('/')
        if (cleanPath.length < 4) return false

        val lowerPath = "/$cleanPath"
        if (lowerPath.startsWith("/arama") || lowerPath.startsWith("/search") || lowerPath.contains("filmara.php")) {
            return false
        }
        if (pathAndQuery.contains("?s=") || pathAndQuery.contains("&s=") || pathAndQuery.contains("?q=")) {
            return false
        }
        if (cleanPath.endsWith(".css") || cleanPath.endsWith(".js") || cleanPath.endsWith(".png") || cleanPath.endsWith(".jpg")) {
            return false
        }

        val titleLower = pageTitle.orEmpty().trim().lowercase()
        if (titleLower.contains("just a moment") ||
            titleLower.contains("bir dakika") ||
            titleLower.contains("attention required") ||
            titleLower.contains("access denied")
        ) {
            return false
        }
        return true
    }

    fun monogramForTitle(title: String): String {
        val clean = title.substringBefore('(').trim()
        if (clean.isEmpty()) return "TV"
        val lower = clean.lowercase()
        return when {
            lower.contains("hdfilmcehennemi") -> "HC"
            lower.contains("filmmakinesi") -> "FM"
            lower.contains("hdfilmizle") -> "HI"
            lower.contains("jetfilm") -> "JF"
            lower.contains("dizibox") -> "DB"
            lower.contains("dizimag") -> "DM"
            lower.contains("dizipal") -> "DP"
            lower.contains("dizigom") -> "DG"
            lower.contains("ddizi") -> "DD"
            else -> {
                val words = clean.split(Regex("[\\s._-]+")).filter { it.isNotEmpty() }
                if (words.size >= 2) {
                    "${words[0].first().uppercaseChar()}${words[1].first().uppercaseChar()}"
                } else {
                    clean.take(2).uppercase()
                }
            }
        }
    }
}
