package com.kumandan.tv.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class ConfigRepository(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    private val _rules = MutableStateFlow(loadRules())
    val rules: StateFlow<List<ButtonRule>> = _rules.asStateFlow()

    private val _bookmarks = MutableStateFlow(loadBookmarks())
    val bookmarks: StateFlow<List<WebBookmark>> = _bookmarks.asStateFlow()

    fun currentConfig(): AppConfig = _config.value

    fun currentRules(): List<ButtonRule> = _rules.value

    fun currentBookmarks(): List<WebBookmark> = _bookmarks.value

    fun updateConfig(transform: (AppConfig) -> AppConfig): AppConfig {
        val updated: AppConfig
        synchronized(lock) {
            updated = transform(_config.value)
            saveConfigLocked(updated)
            _config.value = updated
        }
        return updated
    }

    fun saveRules(newRules: List<ButtonRule>) {
        synchronized(lock) {
            val copy = newRules.toList()
            saveRulesLocked(copy)
            _rules.value = copy
        }
    }

    fun upsertRule(rule: ButtonRule) {
        synchronized(lock) {
            val current = _rules.value.toMutableList()
            val idx = current.indexOfFirst {
                it.id == rule.id ||
                    (it.keyCode == rule.keyCode && it.scanCode == rule.scanCode)
            }
            if (idx >= 0) {
                current[idx] = rule
            } else {
                current.add(rule)
            }
            saveRulesLocked(current)
            _rules.value = current
        }
    }

    fun deleteRule(ruleId: String): Boolean {
        synchronized(lock) {
            val current = _rules.value.toMutableList()
            val removed = current.removeAll { it.id == ruleId }
            if (removed) {
                saveRulesLocked(current)
                _rules.value = current
            }
            return removed
        }
    }

    fun toggleRuleEnabled(ruleId: String): ButtonRule? {
        synchronized(lock) {
            val current = _rules.value.toMutableList()
            val idx = current.indexOfFirst { it.id == ruleId }
            if (idx < 0) return null
            val toggled = current[idx].copy(enabled = !current[idx].enabled)
            current[idx] = toggled
            saveRulesLocked(current)
            _rules.value = current
            return toggled
        }
    }

    fun upsertBookmark(bookmark: WebBookmark) {
        synchronized(lock) {
            val normalizedUrl = normalizeUrl(bookmark.url)
            val clean = bookmark.copy(
                title = bookmark.title.trim().ifBlank { normalizedUrl },
                url = normalizedUrl
            )
            val current = _bookmarks.value.toMutableList()
            val idx = current.indexOfFirst { it.id == clean.id }
            if (idx >= 0) {
                current[idx] = clean
            } else {
                current.add(clean)
            }
            saveBookmarksLocked(current)
            _bookmarks.value = current
        }
    }

    fun updateBookmarkUrl(id: String, newUrl: String): WebBookmark? {
        val cleanUrl = normalizeUrl(newUrl)
        synchronized(lock) {
            val current = _bookmarks.value.toMutableList()
            val idx = current.indexOfFirst { it.id == id }
            if (idx < 0) return null
            val updated = current[idx].copy(url = cleanUrl)
            current[idx] = updated
            saveBookmarksLocked(current)
            _bookmarks.value = current
            return updated
        }
    }

    fun deleteBookmark(id: String): Boolean {
        synchronized(lock) {
            val current = _bookmarks.value.toMutableList()
            val removed = current.removeAll { it.id == id }
            if (removed) {
                saveBookmarksLocked(current)
                _bookmarks.value = current
            }
            return removed
        }
    }

    fun moveBookmark(id: String, delta: Int): Boolean {
        if (delta == 0) return false
        synchronized(lock) {
            val current = _bookmarks.value.toMutableList()
            val idx = current.indexOfFirst { it.id == id }
            if (idx < 0) return false
            val targetIdx = (idx + delta).coerceIn(0, current.lastIndex)
            if (targetIdx == idx) return false
            val item = current.removeAt(idx)
            current.add(targetIdx, item)
            saveBookmarksLocked(current)
            _bookmarks.value = current
            return true
        }
    }

    fun restoreDefaultBookmarks(): Int {
        synchronized(lock) {
            val current = _bookmarks.value.toMutableList()
            val existingUrls = current.map { it.url.trimEnd('/').lowercase() }.toMutableSet()
            var added = 0
            for (def in AppConfig.DEFAULT_BOOKMARKS) {
                val norm = def.url.trimEnd('/').lowercase()
                if (norm !in existingUrls && current.none { it.id == def.id }) {
                    current.add(def)
                    existingUrls.add(norm)
                    added++
                }
            }
            if (added > 0) {
                saveBookmarksLocked(current)
                _bookmarks.value = current
            }
            return added
        }
    }

    fun movePinnedApp(pkg: String, delta: Int): Boolean {
        if (delta == 0) return false
        synchronized(lock) {
            val curCfg = _config.value
            val list = curCfg.pinnedPackages.toMutableList()
            val idx = list.indexOf(pkg)
            if (idx < 0) return false
            val targetIdx = (idx + delta).coerceIn(0, list.lastIndex)
            if (targetIdx == idx) return false
            val item = list.removeAt(idx)
            list.add(targetIdx, item)
            val updated = curCfg.copy(pinnedPackages = list)
            saveConfigLocked(updated)
            _config.value = updated
            return true
        }
    }

    fun resetAllToDefaults(): AppConfig {
        val defaults: AppConfig
        synchronized(lock) {
            val cur = _config.value
            defaults = AppConfig(
                webServerEnabled = true,
                webServerPort = cur.webServerPort,
                launcherTakeoverEnabled = false,
                alwaysBlockLiveTv = false,
                pinnedPackages = cur.pinnedPackages,
                otaUrl = cur.otaUrl.ifBlank { AppConfig.DEFAULT_OTA_URL }
            )
            saveRulesLocked(emptyList(), commit = true)
            saveConfigLocked(defaults, commit = true)
            _rules.value = emptyList()
            _config.value = defaults
        }
        return defaults
    }

    fun exportBackupJson(): JSONObject {
        synchronized(lock) {
            return JSONObject().apply {
                put("backupVersion", 3)
                put("config", configToJsonObject(_config.value))
                put("rules", rulesToJsonArray())
                put("bookmarks", bookmarksToJsonArray())
            }
        }
    }

    fun importBackupJson(obj: JSONObject): Boolean {
        return try {
            synchronized(lock) {
                val cfgObj = obj.optJSONObject("config")
                val rulesArr = obj.optJSONArray("rules")
                val bmArr = obj.optJSONArray("bookmarks")

                if (cfgObj != null) {
                    val parsedCfg = parseConfigObject(cfgObj)
                    saveConfigLocked(parsedCfg, commit = true)
                    _config.value = parsedCfg
                }
                if (rulesArr != null) {
                    val parsedRules = parseRulesArray(rulesArr)
                    saveRulesLocked(parsedRules, commit = true)
                    _rules.value = parsedRules
                }
                if (bmArr != null) {
                    val parsedBms = parseBookmarksArray(bmArr)
                    saveBookmarksLocked(parsedBms, commit = true)
                    _bookmarks.value = parsedBms
                }
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun loadConfig(): AppConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null) ?: return AppConfig()
        return try {
            parseConfigObject(JSONObject(raw))
        } catch (_: Throwable) {
            AppConfig()
        }
    }

    private fun parseConfigObject(obj: JSONObject): AppConfig {
        val watchdogList = parseStringList(obj.optJSONArray("watchdogPackages"))
            ?: AppConfig.DEFAULT_WATCHDOG_PACKAGES
        val pinnedList = parseStringList(obj.optJSONArray("pinnedPackages")) ?: emptyList()
        val hiddenList = parseStringList(obj.optJSONArray("hiddenPackages")) ?: emptyList()
        val rawOta = obj.optString("otaUrl", "").trim()
        val zoom = obj.optInt("browserZoomPercent", 100).coerceIn(80, 180)
        val cursorSpeed = obj.optInt("cursorSpeedMode", 1).coerceIn(0, 2)

        return AppConfig(
            watchdogEnabled = obj.optBoolean("watchdogEnabled", true),
            watchdogPackages = watchdogList,
            alwaysBlockLiveTv = obj.optBoolean("alwaysBlockLiveTv", false),
            launcherTakeoverEnabled = obj.optBoolean("launcherTakeoverEnabled", false),
            pinnedPackages = pinnedList,
            hiddenPackages = hiddenList,
            adBlockEnabled = obj.optBoolean("adBlockEnabled", true),
            strictRedirectGuard = obj.optBoolean("strictRedirectGuard", true),
            desktopUserAgent = obj.optBoolean("desktopUserAgent", true),
            browserZoomPercent = zoom,
            cursorSpeedMode = cursorSpeed,
            webServerEnabled = obj.optBoolean("webServerEnabled", true),
            webServerPort = obj.optInt("webServerPort", 8765).coerceIn(1024, 65535),
            webPinEnabled = obj.optBoolean("webPinEnabled", false),
            webPinCode = obj.optString("webPinCode", "").trim(),
            otaUrl = rawOta.ifBlank { AppConfig.DEFAULT_OTA_URL }
        )
    }

    private fun parseStringList(arr: JSONArray?): List<String>? {
        if (arr == null) return null
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }

    private fun configToJsonObject(cfg: AppConfig): JSONObject {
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
            put("webServerEnabled", cfg.webServerEnabled)
            put("webServerPort", cfg.webServerPort)
            put("webPinEnabled", cfg.webPinEnabled)
            put("webPinCode", cfg.webPinCode)
            put("otaUrl", cfg.otaUrl)
        }
    }

    private fun saveConfigLocked(cfg: AppConfig, commit: Boolean = false) {
        val editor = prefs.edit().putString(KEY_CONFIG_JSON, configToJsonObject(cfg).toString())
        if (commit) editor.commit() else editor.apply()
    }

    private fun loadRules(): List<ButtonRule> {
        val raw = prefs.getString(KEY_RULES_JSON, null) ?: return emptyList()
        return try {
            parseRulesArray(JSONArray(raw))
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun parseRulesArray(arr: JSONArray): List<ButtonRule> {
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

    private fun saveRulesLocked(rules: List<ButtonRule>, commit: Boolean = false) {
        val arr = rulesToJsonArray(rules)
        val editor = prefs.edit().putString(KEY_RULES_JSON, arr.toString())
        if (commit) editor.commit() else editor.apply()
    }

    private fun loadBookmarks(): List<WebBookmark> {
        val raw = prefs.getString(KEY_BOOKMARKS_JSON, null)
        if (raw == null) {
            prefs.edit().putBoolean(KEY_BOOKMARKS_SEEDED_V3, true).apply()
            return AppConfig.DEFAULT_BOOKMARKS
        }
        return try {
            val loaded = parseBookmarksArray(JSONArray(raw))
            val seededV3 = prefs.getBoolean(KEY_BOOKMARKS_SEEDED_V3, false)
            if (!seededV3) {
                prefs.edit().putBoolean(KEY_BOOKMARKS_SEEDED_V3, true).apply()
                val oldDefaults = setOf("bm_yt", "bm_google", "bm_wiki")
                if (loaded.isEmpty() || loaded.all { it.id in oldDefaults }) {
                    saveBookmarksLocked(AppConfig.DEFAULT_BOOKMARKS)
                    return AppConfig.DEFAULT_BOOKMARKS
                }
            }
            loaded
        } catch (_: Throwable) {
            AppConfig.DEFAULT_BOOKMARKS
        }
    }

    private fun parseBookmarksArray(arr: JSONArray): List<WebBookmark> {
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

    private fun saveBookmarksLocked(list: List<WebBookmark>, commit: Boolean = false) {
        val arr = bookmarksToJsonArray(list)
        val editor = prefs.edit().putString(KEY_BOOKMARKS_JSON, arr.toString())
        if (commit) editor.commit() else editor.apply()
    }

    fun rulesToJsonArray(list: List<ButtonRule> = _rules.value): JSONArray {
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

    fun bookmarksToJsonArray(list: List<WebBookmark> = _bookmarks.value): JSONArray {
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

    companion object {
        private const val PREFS_NAME = "kumandan_prefs"
        private const val KEY_CONFIG_JSON = "config_json"
        private const val KEY_RULES_JSON = "rules_json"
        private const val KEY_BOOKMARKS_JSON = "bookmarks_json"
        private const val KEY_BOOKMARKS_SEEDED_V3 = "bookmarks_seeded_v3"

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
    }
}
