package com.kumandan.tv

import com.kumandan.tv.browser.BrowserIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserIdentityTest {

    @Test
    fun preservesUnmodifiedSystemWebViewUaByDefaultAndMatchesRealVersionInDesktopMode() {
        val realWebViewUa =
            "Mozilla/5.0 (Linux; Android 9; BRAVIA 4K GB Build/PTT1.190515.001.S52; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.200 Mobile Safari/537.36"

        assertEquals(131, BrowserIdentity.extractChromiumMajorVersion(realWebViewUa))
        assertEquals("131.0.6778.200", BrowserIdentity.extractChromiumVersion(realWebViewUa))

        // Default mode must NOT modify the system WebView User-Agent
        assertEquals(realWebViewUa, BrowserIdentity.resolveUserAgent(realWebViewUa, desktopMode = false))

        // Explicit desktop mode must use the *installed* Chromium version, never a stale hardcoded 124
        val desktop = BrowserIdentity.resolveUserAgent(realWebViewUa, desktopMode = true)
        assertTrue(desktop.contains("Chrome/131.0.0.0"))
        assertFalse(desktop.contains("Chrome/124.0.0.0"))
        assertTrue(desktop.contains("X11; Linux x86_64"))

        // If version cannot be parsed, keep the original string untouched
        val oddUa = "CustomTVBrowser/1.0"
        assertEquals(oddUa, BrowserIdentity.resolveUserAgent(oddUa, desktopMode = true))
    }

    @Test
    fun detectsChallengePagesAndVerificationInfrastructureAccurately() {
        assertTrue(BrowserIdentity.isVerificationInfraHost("challenges.cloudflare.com"))
        assertTrue(BrowserIdentity.isVerificationInfraHost("static.cloudflareinsights.com"))
        assertTrue(BrowserIdentity.isVerificationInfraHost("newassets.hcaptcha.com"))
        assertTrue(BrowserIdentity.isVerificationInfraHost("www.recaptcha.net"))
        assertFalse(BrowserIdentity.isVerificationInfraHost("doubleclick.net"))

        assertTrue(BrowserIdentity.isVerificationInfraUrl("about:blank"))
        assertTrue(BrowserIdentity.isVerificationInfraUrl("about:srcdoc"))
        assertTrue(BrowserIdentity.isVerificationInfraUrl("https://www.hdfilmcehennemi.nl/cdn-cgi/challenge-platform/h/b/orchestrate/chl_page/v1"))
        assertTrue(BrowserIdentity.isVerificationInfraUrl("https://www.gstatic.com/recaptcha/releases/abc/recaptcha__tr.js"))
        assertFalse(BrowserIdentity.isVerificationInfraUrl("https://cdn.popads.net/pop.js"))

        assertTrue(BrowserIdentity.isChallengePageUrlOrTitle("https://www.dizibox.live/cdn-cgi/challenge-platform/x", ""))
        assertTrue(BrowserIdentity.isChallengePageUrlOrTitle("https://www.dizibox.live/?__cf_chl_tk=abc", ""))
        assertTrue(BrowserIdentity.isChallengePageUrlOrTitle("https://www.dizibox.live/", "Just a moment..."))
        assertTrue(BrowserIdentity.isChallengePageUrlOrTitle("https://www.hdfilmcehennemi.nl/", "Bir dakika lütfen..."))
        assertTrue(BrowserIdentity.isChallengePageUrlOrTitle("https://site.example/", "Attention Required! | Cloudflare"))
        assertFalse(BrowserIdentity.isChallengePageUrlOrTitle("https://www.hdfilmcehennemi.nl/film/matrix", "Matrix (1999) izle"))
    }

    @Test
    fun flagsOutdatedWebViewVersions() {
        assertTrue(BrowserIdentity.isWebViewOutdated(74))
        assertTrue(BrowserIdentity.isWebViewOutdated(106))
        assertFalse(BrowserIdentity.isWebViewOutdated(115))
        assertFalse(BrowserIdentity.isWebViewOutdated(131))
        assertFalse(BrowserIdentity.isWebViewOutdated(null))
    }
}
