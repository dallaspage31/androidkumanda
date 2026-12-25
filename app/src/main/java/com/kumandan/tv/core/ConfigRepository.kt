package com.kumandan.tv.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class ConfigRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val rulesAutoBackupFile = File(appContext.filesDir, "kumandan_rules_autobackup.json")
    private val lock = Any()

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    private val _rules = MutableStateFlow(loadRules())
    val rules: StateFlow<List<ButtonRule>> = _rules.asStateFlow()

    private val _bookmarks = MutableStateFlow(loadBookmarks())
    val bookmarks: StateFlow<List<WebBookmark>> = _bookmarks.asStateFlow()

    private val _watchHistory = MutableStateFlow(loadWatchHistory())
    val watchHistory: StateFlow<List<WatchHistoryItem>> = _watchHistory.asStateFlow()

    fun currentConfig(): AppConfig = _config.value

    fun currentRules(): List<ButtonRule> = _rules.value

    fun currentBookmarks(): List<WebBookmark> = _bookmarks.value

    fun currentWatchHistory(): List<WatchHistoryItem> = _watchHistory.value

    fun recordWatchHistory(url: String, title: String, siteName: String) {
        val normUrl = normalizeUrl(url)
        val normKey = normUrl.trimEnd('/').lowercase()
        val cleanTitle = title.trim().ifBlank { siteName.ifBlank { normUrl } }
        val cleanSite = siteName.trim().ifBlank { "Web" }
        synchronized(lock) {
            val prev = _watchHistory.value.firstOrNull {
                it.url.trimEnd('/').lowercase() == normKey
            }
            val current = _watchHistory.value.filterNot {
                it.url.trimEnd('/').lowercase() == normKey
            }
            val updated = (listOf(
                WatchHistoryItem(
                    url = normUrl,
                    title = cleanTitle,
                    siteName = cleanSite,
                    updatedAtMs = System.currentTimeMillis(),
                    positionMs = prev?.positionMs ?: 0L,
                    durationMs = prev?.durationMs ?: 0L
                )
            ) + current).take(12)
            saveWatchHistoryLocked(updated)
            _watchHistory.value = updated
        }
    }

    fun updateWatchProgress(
        pageUrl: String,
        title: String,
        siteName: String,
        positionMs: Long,
        durationMs: Long
    ) {
        if (pageUrl.isBlank()) return
        val normUrl = normalizeUrl(pageUrl)
        val normKey = normUrl.trimEnd('/').lowercase()
        val safePos = if (durationMs > 60_000L && positionMs >= durationMs - 30_000L) 0L else positionMs.coerceAtLeast(0L)
        val safeDur = durationMs.coerceAtLeast(0L)
        synchronized(lock) {
            val prev = _watchHistory.value.firstOrNull {
                it.url.trimEnd('/').lowercase() == normKey
            }
            val rest = _watchHistory.value.filterNot {
                it.url.trimEnd('/').lowercase() == normKey
            }
            val updated = (listOf(
                WatchHistoryItem(
                    url = normUrl,
                    title = title.trim().ifBlank { prev?.title ?: normUrl },
                    siteName = siteName.trim().ifBlank { prev?.siteName ?: "Web" },
                    updatedAtMs = System.currentTimeMillis(),
                    positionMs = safePos,
                    durationMs = safeDur
                )
            ) + rest).take(12)
            saveWatchHistoryLocked(updated)
            _watchHistory.value = updated
        }
    }

    fun getSavedPositionMs(pageUrl: String): Long {
        if (pageUrl.isBlank()) return 0L
        val normKey = normalizeUrl(pageUrl).trimEnd('/').lowercase()
        val item = _watchHistory.value.firstOrNull {
            it.url.trimEnd('/').lowercase() == normKey
        } ?: return 0L
        if (item.durationMs > 60_000L && item.positionMs >= item.durationMs - 30_000L) {
            return 0L
        }
        return if (item.positionMs >= 15_000L) item.positionMs else 0L
    }

    fun removeWatchHistory(url: String) {
        val normKey = normalizeUrl(url).trimEnd('/').lowercase()
        synchronized(lock) {
            val updated = _watchHistory.value.filterNot {
                it.url.trimEnd('/').lowercase() == normKey
            }
            if (updated.size != _watchHistory.value.size) {
                saveWatchHistoryLocked(updated)
                _watchHistory.value = updated
            }
        }
    }

    fun clearWatchHistory() {
        synchronized(lock) {
            saveWatchHistoryLocked(emptyList(), commit = true)
            _watchHistory.value = emptyList()
        }
    }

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
            val legacyRemoved = current.removeAll { BookmarkMigration.isUntouchedLegacyDefault(it) }

            val existingIds = current.map { it.id }.toMutableSet()
            val existingUrls = current.map { it.url.trimEnd('/').lowercase() }.toMutableSet()
            val existingBrands = current.map { BookmarkMigration.brandLabel(it.url) }
                .filter { it.isNotEmpty() }
                .toMutableSet()

            var added = 0
            for (def in AppConfig.DEFAULT_BOOKMARKS) {
                val norm = def.url.trimEnd('/').lowercase()
                val brand = BookmarkMigration.brandLabel(def.url)
                if (def.id !in existingIds &&
                    norm !in existingUrls &&
                    (brand.isEmpty() || brand !in existingBrands)
                ) {
                    current.add(def)
                    existingIds.add(def.id)
                    existingUrls.add(norm)
                    if (brand.isNotEmpty()) existingBrands.add(brand)
                    added++
                }
            }
            if (added > 0 || legacyRemoved) {
                prefs.edit().putBoolean(KEY_BOOKMARKS_MIGRATED_V4, true).apply()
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
            try {
                if (rulesAutoBackupFile.exists()) {
                    rulesAutoBackupFile.delete()
                }
            } catch (_: Throwable) {
            }
            saveConfigLocked(defaults, commit = true)
            _rules.value = emptyList()
            _config.value = defaults
        }
        return defaults
    }

    fun exportBackupJson(): JSONObject {
        synchronized(lock) {
            return JSONObject().apply {
                put("backupVersion", 4)
                put("config", configToJsonObject(_config.value))
                put("rules", rulesToJsonArray())
                put("bookmarks", bookmarksToJsonArray())
                put("watchHistory", watchHistoryToJsonArray())
            }
        }
    }

    fun importBackupJson(obj: JSONObject): Boolean {
        return try {
            synchronized(lock) {
                val cfgObj = obj.optJSONObject("config")
                val rulesArr = obj.optJSONArray("rules")
                val bmArr = obj.optJSONArray("bookmarks")
                val whArr = obj.optJSONArray("watchHistory")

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
                if (whArr != null) {
                    val parsedWh = ConfigJsonCodec.parseWatchHistoryArray(whArr)
                    saveWatchHistoryLocked(parsedWh, commit = true)
                    _watchHistory.value = parsedWh
                }
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun loadConfig(): AppConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null)
        val parsed = if (raw == null) {
            AppConfig()
        } else {
            try {
                parseConfigObject(JSONObject(raw))
            } catch (_: Throwable) {
                AppConfig()
            }
        }
        val migratedV42 = prefs.getBoolean(KEY_BROWSER_MIGRATED_V42, false)
        if (!migratedV42) {
            prefs.edit().putBoolean(KEY_BROWSER_MIGRATED_V42, true).apply()
            if (raw != null && (parsed.desktopUserAgent || !parsed.strictRedirectGuard)) {
                val fixed = parsed.copy(desktopUserAgent = false, strictRedirectGuard = true)
                saveConfigLocked(fixed)
                return fixed
            }
        }
        return parsed
    }

    private fun parseConfigObject(obj: JSONObject): AppConfig = ConfigJsonCodec.parseConfigObject(obj)

    private fun configToJsonObject(cfg: AppConfig): JSONObject = ConfigJsonCodec.configToJsonObject(cfg)

    private fun saveConfigLocked(cfg: AppConfig, commit: Boolean = false) {
        val editor = prefs.edit().putString(KEY_CONFIG_JSON, configToJsonObject(cfg).toString())
        if (commit) editor.commit() else editor.apply()
    }

    private fun loadRules(): List<ButtonRule> {
        val raw = prefs.getString(KEY_RULES_JSON, null)
        if (!raw.isNullOrBlank()) {
            try {
                val parsed = parseRulesArray(JSONArray(raw))
                if (parsed.isNotEmpty() && !rulesAutoBackupFile.exists()) {
                    writeRulesAutoBackup(raw)
                }
                return parsed
            } catch (_: Throwable) {
            }
        }

        // Recover automatically from internal backup snapshot if preferences JSON is missing or corrupted
        try {
            if (rulesAutoBackupFile.exists()) {
                val backupText = rulesAutoBackupFile.readText(Charsets.UTF_8)
                if (backupText.isNotBlank()) {
                    val recovered = parseRulesArray(JSONArray(backupText))
                    if (recovered.isNotEmpty()) {
                        saveRulesLocked(recovered, commit = true)
                        return recovered
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return emptyList()
    }

    private fun parseRulesArray(arr: JSONArray): List<ButtonRule> = ConfigJsonCodec.parseRulesArray(arr)

    private fun saveRulesLocked(rules: List<ButtonRule>, commit: Boolean = false) {
        val arrStr = rulesToJsonArray(rules).toString()
        val editor = prefs.edit().putString(KEY_RULES_JSON, arrStr)
        if (commit) editor.commit() else editor.apply()
        if (rules.isNotEmpty()) {
            writeRulesAutoBackup(arrStr)
        }
    }

    private fun writeRulesAutoBackup(jsonText: String) {
        try {
            rulesAutoBackupFile.parentFile?.mkdirs()
            rulesAutoBackupFile.writeText(jsonText, Charsets.UTF_8)
        } catch (_: Throwable) {
        }
    }

    private fun loadBookmarks(): List<WebBookmark> {
        val raw = prefs.getString(KEY_BOOKMARKS_JSON, null)
        if (raw == null) {
            prefs.edit()
                .putBoolean(KEY_BOOKMARKS_SEEDED_V3, true)
                .putBoolean(KEY_BOOKMARKS_MIGRATED_V4, true)
                .apply()
            saveBookmarksLocked(AppConfig.DEFAULT_BOOKMARKS)
            return AppConfig.DEFAULT_BOOKMARKS
        }
        return try {
            val loaded = parseBookmarksArray(JSONArray(raw))
            val migratedV4 = prefs.getBoolean(KEY_BOOKMARKS_MIGRATED_V4, false)
            if (!migratedV4) {
                val migrated = BookmarkMigration.migrateToV4(loaded, AppConfig.DEFAULT_BOOKMARKS)
                prefs.edit()
                    .putBoolean(KEY_BOOKMARKS_SEEDED_V3, true)
                    .putBoolean(KEY_BOOKMARKS_MIGRATED_V4, true)
                    .apply()
                saveBookmarksLocked(migrated)
                return migrated
            }
            loaded
        } catch (_: Throwable) {
            AppConfig.DEFAULT_BOOKMARKS
        }
    }

    private fun parseBookmarksArray(arr: JSONArray): List<WebBookmark> =
        ConfigJsonCodec.parseBookmarksArray(arr)

    private fun saveBookmarksLocked(list: List<WebBookmark>, commit: Boolean = false) {
        val arr = bookmarksToJsonArray(list)
        val editor = prefs.edit().putString(KEY_BOOKMARKS_JSON, arr.toString())
        if (commit) editor.commit() else editor.apply()
    }

    private fun loadWatchHistory(): List<WatchHistoryItem> {
        val raw = prefs.getString(KEY_WATCH_HISTORY_JSON, null) ?: return emptyList()
        return try {
            ConfigJsonCodec.parseWatchHistoryArray(JSONArray(raw))
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun saveWatchHistoryLocked(list: List<WatchHistoryItem>, commit: Boolean = false) {
        val arr = watchHistoryToJsonArray(list)
        val editor = prefs.edit().putString(KEY_WATCH_HISTORY_JSON, arr.toString())
        if (commit) editor.commit() else editor.apply()
    }

    fun rulesToJsonArray(list: List<ButtonRule> = _rules.value): JSONArray =
        ConfigJsonCodec.rulesToJsonArray(list)

    fun bookmarksToJsonArray(list: List<WebBookmark> = _bookmarks.value): JSONArray =
        ConfigJsonCodec.bookmarksToJsonArray(list)

    fun watchHistoryToJsonArray(list: List<WatchHistoryItem> = _watchHistory.value): JSONArray =
        ConfigJsonCodec.watchHistoryToJsonArray(list)

    companion object {
        private const val PREFS_NAME = "kumandan_prefs"
        private const val KEY_CONFIG_JSON = "config_json"
        private const val KEY_RULES_JSON = "rules_json"
        private const val KEY_BOOKMARKS_JSON = "bookmarks_json"
        private const val KEY_WATCH_HISTORY_JSON = "watch_history_json"
        private const val KEY_BOOKMARKS_SEEDED_V3 = "bookmarks_seeded_v3"
        private const val KEY_BOOKMARKS_MIGRATED_V4 = "bookmarks_migrated_v4"
        private const val KEY_BROWSER_MIGRATED_V42 = "browser_migrated_v42"

        fun normalizeUrl(raw: String): String = ConfigJsonCodec.normalizeUrl(raw)
    }
}
