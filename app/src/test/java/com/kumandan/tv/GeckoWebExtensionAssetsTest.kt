package com.kumandan.tv

import com.kumandan.tv.browser.GeckoRuntimeHost
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GeckoWebExtensionAssetsTest {

    private fun resolveExtDir(): File {
        val candidates = listOf(
            File("src/main/assets/kumandan_ext"),
            File("app/src/main/assets/kumandan_ext")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate assets/kumandan_ext from ${File(".").absolutePath}")
    }

    @Test
    fun manifestAndScriptsAreValidAndMatchGeckoRuntimeHostConstants() {
        val extDir = resolveExtDir()
        val manifestFile = File(extDir, "manifest.json")
        val bgFile = File(extDir, "background.js")
        val contentFile = File(extDir, "content.js")

        assertTrue("manifest.json must exist", manifestFile.isFile)
        assertTrue("background.js must exist", bgFile.isFile)
        assertTrue("content.js must exist", contentFile.isFile)

        val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
        assertEquals(2, manifest.getInt("manifest_version"))
        val geckoId = manifest
            .getJSONObject("browser_specific_settings")
            .getJSONObject("gecko")
            .getString("id")
        assertEquals(GeckoRuntimeHost.EXTENSION_ID, geckoId)

        val permsArr = manifest.getJSONArray("permissions")
        val perms = (0 until permsArr.length()).map { permsArr.getString(it) }.toSet()
        assertTrue(perms.contains("webRequest"))
        assertTrue(perms.contains("webRequestBlocking"))
        assertTrue(perms.contains("nativeMessaging"))
        assertTrue(perms.contains("nativeMessagingFromContent"))
        assertTrue(perms.contains("geckoViewAddons"))
        assertTrue(perms.contains("<all_urls>"))

        val bgSrc = bgFile.readText(Charsets.UTF_8)
        assertTrue(bgSrc.contains(GeckoRuntimeHost.NATIVE_BG_APP))
        assertTrue(bgSrc.contains("onBeforeRequest"))
        assertTrue(bgSrc.contains("onSendHeaders"))
        assertTrue("background.js must never block verification infra", bgSrc.contains("challenges.cloudflare.com"))

        val contentSrc = contentFile.readText(Charsets.UTF_8)
        assertTrue(contentSrc.contains(GeckoRuntimeHost.NATIVE_PAGE_APP))
        assertTrue("content.js must bail out cleanly on challenge pages", contentSrc.contains("isChallengePage"))
        assertTrue(contentSrc.contains("smart_move"))
        assertTrue(contentSrc.contains("smart_activate"))
        assertTrue(contentSrc.contains("find_episodes"))
        assertTrue(contentSrc.contains("player_cmd"))
        assertFalse("content.js must not attempt to solve or auto-click CAPTCHAs", contentSrc.contains("turnstile-bypass"))
    }
}
