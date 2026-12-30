package com.kumandan.tv

import com.kumandan.tv.core.AppConfig
import com.kumandan.tv.core.BookmarkMigration
import com.kumandan.tv.core.ButtonActionType
import com.kumandan.tv.core.ConfigJsonCodec
import com.kumandan.tv.core.WebBookmark
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigPersistenceCompatibilityTest {

    @Test
    fun legacyRulesJsonRoundTripsWithZeroDataLoss() {
        // Exact v3.0 / v3.1 rules_json payload saved on user's Sony TV
        val legacyRulesJson = """
            [
              {
                "id": "rule_tv_block",
                "label": "TV Tuşu",
                "keyCode": 170,
                "scanCode": 377,
                "matchKeyCodeOnly": true,
                "actionType": "BLOCK_NONE",
                "targetPackage": "",
                "targetAppLabel": "",
                "targetUrl": "",
                "longPressActionType": "SWITCH_HDMI_INPUTS",
                "longPressTargetPackage": "",
                "longPressTargetAppLabel": "",
                "longPressTargetUrl": "",
                "excludedPackages": ["com.google.android.tv"],
                "enabled": true
              },
              {
                "id": "rule_btn8_movie",
                "label": "Amazon Tuşu (BUTTON_8)",
                "keyCode": 195,
                "scanCode": 587,
                "matchKeyCodeOnly": true,
                "actionType": "OPEN_BROWSER_URL",
                "targetPackage": "",
                "targetAppLabel": "",
                "targetUrl": "https://www.hdfilmcehennemi.nl",
                "longPressActionType": "LAUNCH_APP",
                "longPressTargetPackage": "org.xbmc.kodi",
                "longPressTargetAppLabel": "Kodi",
                "longPressTargetUrl": "",
                "excludedPackages": [],
                "enabled": false
              }
            ]
        """.trimIndent()

        val parsed = ConfigJsonCodec.parseRulesArray(JSONArray(legacyRulesJson))
        assertEquals(2, parsed.size)

        val r1 = parsed[0]
        assertEquals("rule_tv_block", r1.id)
        assertEquals(170, r1.keyCode)
        assertEquals(377, r1.scanCode)
        assertTrue(r1.matchKeyCodeOnly)
        assertEquals(ButtonActionType.BLOCK_NONE, r1.actionType)
        assertEquals(ButtonActionType.SWITCH_HDMI_INPUTS, r1.longPressActionType)
        assertEquals(setOf("com.google.android.tv"), r1.excludedPackages)
        assertTrue(r1.enabled)

        val r2 = parsed[1]
        assertEquals(ButtonActionType.OPEN_BROWSER_URL, r2.actionType)
        assertEquals("https://www.hdfilmcehennemi.nl", r2.targetUrl)
        assertEquals(ButtonActionType.LAUNCH_APP, r2.longPressActionType)
        assertEquals("org.xbmc.kodi", r2.longPressTargetPackage)
        assertEquals("Kodi", r2.longPressTargetAppLabel)
        assertFalse(r2.enabled)

        // Round-trip re-serialization must remain identical in structure & values
        val reEncoded = ConfigJsonCodec.rulesToJsonArray(parsed)
        val reparsed = ConfigJsonCodec.parseRulesArray(reEncoded)
        assertEquals(parsed, reparsed)
        assertNull(reparsed[0].targetPackage)
    }

    @Test
    fun legacyConfigJsonWithoutBrowserNavModePreservesAllSettingsAndDefaultsToSmartFocus() {
        val legacyCfgJson = """
            {
              "watchdogEnabled": false,
              "watchdogPackages": ["com.sony.dtv.tvx", "com.sony.dtv.partnerkey"],
              "alwaysBlockLiveTv": true,
              "launcherTakeoverEnabled": true,
              "pinnedPackages": ["com.netflix.ninja", "org.xbmc.kodi"],
              "hiddenPackages": ["com.android.tv.settings"],
              "adBlockEnabled": true,
              "strictRedirectGuard": true,
              "desktopUserAgent": false,
              "browserZoomPercent": 130,
              "cursorSpeedMode": 2,
              "webServerEnabled": true,
              "webServerPort": 8765,
              "webPinEnabled": true,
              "webPinCode": "4921",
              "otaUrl": "https://api.github.com/repos/dallaspage31/androidkumanda/releases/latest"
            }
        """.trimIndent()

        val cfg = ConfigJsonCodec.parseConfigObject(JSONObject(legacyCfgJson))
        assertFalse(cfg.watchdogEnabled)
        assertEquals(listOf("com.sony.dtv.tvx", "com.sony.dtv.partnerkey"), cfg.watchdogPackages)
        assertTrue(cfg.alwaysBlockLiveTv)
        assertTrue(cfg.launcherTakeoverEnabled)
        assertEquals(listOf("com.netflix.ninja", "org.xbmc.kodi"), cfg.pinnedPackages)
        assertEquals(listOf("com.android.tv.settings"), cfg.hiddenPackages)
        assertFalse(cfg.desktopUserAgent)
        assertEquals(130, cfg.browserZoomPercent)
        assertEquals(2, cfg.cursorSpeedMode)
        assertEquals(AppConfig.NAV_MODE_SMART_FOCUS, cfg.browserNavMode)
        assertTrue(cfg.webPinEnabled)
        assertEquals("4921", cfg.webPinCode)

        val reParsed = ConfigJsonCodec.parseConfigObject(ConfigJsonCodec.configToJsonObject(cfg))
        assertEquals(cfg, reParsed)
        assertTrue("Legacy config without autoNativePlayer must default true", reParsed.autoNativePlayer)
        assertEquals(24, reParsed.playerBufferMb)
        assertEquals(
            "Legacy config without browserEngine must default to embedded GeckoView",
            AppConfig.ENGINE_GECKO,
            reParsed.browserEngine
        )

        val webViewCfg = reParsed.copy(browserEngine = AppConfig.ENGINE_WEBVIEW)
        val webViewRoundTrip = ConfigJsonCodec.parseConfigObject(ConfigJsonCodec.configToJsonObject(webViewCfg))
        assertEquals(AppConfig.ENGINE_WEBVIEW, webViewRoundTrip.browserEngine)

        val invalidEngineJson = JSONObject("""{"browserEngine": 99}""")
        assertEquals(AppConfig.ENGINE_WEBVIEW, ConfigJsonCodec.parseConfigObject(invalidEngineJson).browserEngine)
        val negativeEngineJson = JSONObject("""{"browserEngine": -5}""")
        assertEquals(AppConfig.ENGINE_GECKO, ConfigJsonCodec.parseConfigObject(negativeEngineJson).browserEngine)
    }

    @Test
    fun bookmarkMigrationReplacesUntouchedLegacyDefaultsWhilePreservingUserSitesAndMirrors() {
        val existingBookmarks = listOf(
            WebBookmark("bm_yt", "YouTube TV", "https://www.youtube.com/tv", "#EF4444"),
            WebBookmark("bm_puhu", "PuhuTV (Ücretsiz Dizi/Film)", "https://puhutv.com", "#F59E0B"),
            WebBookmark("bm_tabii", "tabii", "https://www.tabii.com", "#10B981"),
            // User already customized a Dizipal mirror domain
            WebBookmark("custom_dizipal", "Dizipal Güncel", "https://dizipal2199.com", "#10B981"),
            // User added a custom personal bookmark
            WebBookmark("custom_iptv", "Favori Film", "https://ozel-arsiv.example.com", "#38BDF8")
        )

        val migrated = BookmarkMigration.migrateToV4(existingBookmarks, AppConfig.DEFAULT_BOOKMARKS)
        val urls = migrated.map { it.url }
        val ids = migrated.map { it.id }

        // Untouched legacy defaults must be removed
        assertFalse(ids.contains("bm_yt"))
        assertFalse(ids.contains("bm_puhu"))
        assertFalse(ids.contains("bm_tabii"))

        // Requested free streaming sites must be present
        assertTrue(urls.contains("https://www.hdfilmcehennemi.nl"))
        assertTrue(urls.contains("https://filmmakinesi.to"))
        assertTrue(urls.contains("https://www.hdfilmizle.to"))
        assertTrue(urls.contains("https://jetfilmizle2.biz"))
        assertTrue(urls.contains("https://www.dizibox.live"))
        assertTrue(urls.contains("https://dizimag.you"))
        assertTrue(urls.contains("https://dizigom2.biz"))
        assertTrue(urls.contains("https://www.ddizi.tel"))

        // User's custom mirror & personal bookmark must survive, and Dizipal must NOT be duplicated
        assertTrue(urls.contains("https://dizipal2199.com"))
        assertFalse(urls.contains("https://dizipal2165.com"))
        assertTrue(urls.contains("https://ozel-arsiv.example.com"))
    }

    @Test
    fun watchHistoryCodecRoundTripsFiltersSearchesAndBuildsMonograms() {
        val sample = listOf(
            com.kumandan.tv.core.WatchHistoryItem(
                url = "hdfilmcehennemi.nl/inception-izle-1080p",
                title = "Inception (2010) 1080p izle",
                siteName = "HDFilmCehennemi",
                updatedAtMs = 1700000123000L,
                positionMs = 1_455_000L,
                durationMs = 8_880_000L
            ),
            com.kumandan.tv.core.WatchHistoryItem(
                url = "https://filmmakinesi.to/film/interstellar",
                title = "Interstellar izle",
                siteName = "FilmMakinesi",
                updatedAtMs = 1700000000000L
            )
        )
        val encoded = ConfigJsonCodec.watchHistoryToJsonArray(sample)
        val decoded = ConfigJsonCodec.parseWatchHistoryArray(encoded)
        assertEquals(2, decoded.size)
        assertEquals("https://hdfilmcehennemi.nl/inception-izle-1080p", decoded[0].url)
        assertEquals("Inception (2010) 1080p izle", decoded[0].title)
        assertEquals(1_455_000L, decoded[0].positionMs)
        assertEquals(8_880_000L, decoded[0].durationMs)
        assertEquals(0L, decoded[1].positionMs)
        assertEquals("FilmMakinesi", decoded[1].siteName)

        // Legacy entry without positionMs/durationMs must parse with 0 defaults
        val legacyArr = JSONArray("""[{"url":"https://www.dizibox.live/show/ep1","title":"Show","siteName":"DiziBOX","updatedAtMs":1000}]""")
        val legacyDecoded = ConfigJsonCodec.parseWatchHistoryArray(legacyArr)
        assertEquals(0L, legacyDecoded[0].positionMs)
        assertEquals(0L, legacyDecoded[0].durationMs)

        // Should skip search engines, root homepages, and Cloudflare interstitial titles
        assertFalse(ConfigJsonCodec.shouldRecordWatchHistory("https://www.google.com/search?q=matrix", "Google"))
        assertFalse(ConfigJsonCodec.shouldRecordWatchHistory("https://www.hdfilmcehennemi.nl/", "HDFilmCehennemi"))
        assertFalse(ConfigJsonCodec.shouldRecordWatchHistory("https://www.hdfilmcehennemi.nl/inception-izle", "Just a moment..."))
        assertTrue(ConfigJsonCodec.shouldRecordWatchHistory("https://www.hdfilmcehennemi.nl/inception-izle", "Inception izle"))

        assertEquals("HC", ConfigJsonCodec.monogramForTitle("HDFilmCehennemi"))
        assertEquals("FM", ConfigJsonCodec.monogramForTitle("FilmMakinesi"))
        assertEquals("DM", ConfigJsonCodec.monogramForTitle("DiziMag"))
        assertEquals("HI", ConfigJsonCodec.monogramForTitle("HDFilmizle"))
        assertEquals("MR", ConfigJsonCodec.monogramForTitle("Matrix Revolutions"))
        assertEquals("IN", ConfigJsonCodec.monogramForTitle("Interstellar"))
    }
}
