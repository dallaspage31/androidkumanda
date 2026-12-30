package com.kumandan.tv

import com.kumandan.tv.browser.AdBlockEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockEngineTest {

    @Test
    fun blocksAdDomainsAndSubdomainsButAllowsContentAndMedia() {
        assertTrue(AdBlockEngine.shouldBlockRequest("https://ads.doubleclick.net/pixel.js", adBlockEnabled = true))
        assertTrue(AdBlockEngine.shouldBlockRequest("https://cdn.popads.net/pop.js", adBlockEnabled = true))
        assertTrue(AdBlockEngine.shouldBlockRequest("https://imasdk.googleapis.com/js/sdkloader/ima3.js", adBlockEnabled = true))
        assertTrue(AdBlockEngine.shouldBlockRequest("https://example.com/pagead/view.js", adBlockEnabled = true))
        assertTrue(AdBlockEngine.shouldBlockRequest("https://cdn.moatads.com/track.js", adBlockEnabled = true))

        // Respect toggle off
        assertFalse(AdBlockEngine.shouldBlockRequest("https://ads.doubleclick.net/pixel.js", adBlockEnabled = false))

        // Preserve media segments and playlists
        assertTrue(AdBlockEngine.isMediaStreamUrl("https://cdn.example.com/video/index.m3u8?token=abc"))
        assertFalse(AdBlockEngine.shouldBlockRequest("https://cdn.example.com/ads/segment_01.ts?t=1", adBlockEnabled = true))
        assertFalse(AdBlockEngine.shouldBlockRequest("https://www.youtube.com/tv", adBlockEnabled = true))
    }

    @Test
    fun blocksPopupsAndCrossDomainHijacksWhileAllowingSameRootAndSafeDomains() {
        val current = "https://www.example.com/watch/123"

        // Block intent:// and market:// popups
        assertTrue(AdBlockEngine.shouldBlockNavigation("intent://open#Intent;end", current, adBlockEnabled = true, strictRedirectGuard = true))
        assertTrue(AdBlockEngine.shouldBlockNavigation("market://details?id=bad", current, adBlockEnabled = true, strictRedirectGuard = true))

        // Block ad domain navigation even with user gesture
        assertTrue(
            AdBlockEngine.shouldBlockNavigation(
                "https://popcash.net/go",
                current,
                adBlockEnabled = true,
                strictRedirectGuard = true,
                isUserGesture = true,
                isRedirect = false
            )
        )

        // Block random off-domain redirect when strictRedirectGuard=true
        assertTrue(AdBlockEngine.shouldBlockNavigation("https://random-promo-redirect.xyz/bonus", current, adBlockEnabled = true, strictRedirectGuard = true))

        // Allow same registrable root domain (www -> m / player subdomain)
        assertFalse(AdBlockEngine.shouldBlockNavigation("https://m.example.com/watch/123", current, adBlockEnabled = true, strictRedirectGuard = true))

        // Allow safe known domains (Google/YouTube/Vimeo)
        assertFalse(AdBlockEngine.shouldBlockNavigation("https://www.youtube.com/watch?v=123", current, adBlockEnabled = true, strictRedirectGuard = true))

        // Allow cross-domain when strictRedirectGuard=false (if not an ad domain)
        assertFalse(AdBlockEngine.shouldBlockNavigation("https://other-site.org/page", current, adBlockEnabled = true, strictRedirectGuard = false))
    }

    @Test
    fun allowsUserClickedSearchResultsButBlocksAutomaticRedirectsAndAdLinksFromSearch() {
        val googleSearch = "https://www.google.com/search?q=belgesel"
        val bingSearch = "https://www.bing.com/search?q=belgesel"
        val yandexSearch = "https://yandex.com.tr/search/?text=belgesel"

        // User-clicked search result (non-redirect) should be allowed
        assertFalse(
            AdBlockEngine.shouldBlockNavigation(
                targetUrl = "https://www.imdb.com/title/tt0111161/",
                currentPageUrl = googleSearch,
                adBlockEnabled = true,
                strictRedirectGuard = true,
                isUserGesture = true,
                isRedirect = false
            )
        )
        assertFalse(
            AdBlockEngine.shouldBlockNavigation(
                targetUrl = "https://www.bbc.co.uk/news",
                currentPageUrl = bingSearch,
                adBlockEnabled = true,
                strictRedirectGuard = true,
                isUserGesture = true,
                isRedirect = false
            )
        )
        assertFalse(
            AdBlockEngine.shouldBlockNavigation(
                targetUrl = "https://tr.khanacademy.org/",
                currentPageUrl = yandexSearch,
                adBlockEnabled = true,
                strictRedirectGuard = true,
                isUserGesture = true,
                isRedirect = false
            )
        )

        // Non-gesture or HTTP redirect from search engine to arbitrary third-party domain is blocked
        assertTrue(
            AdBlockEngine.shouldBlockNavigation(
                targetUrl = "https://random-redirect.xyz/offer",
                currentPageUrl = googleSearch,
                adBlockEnabled = true,
                strictRedirectGuard = true,
                isUserGesture = false,
                isRedirect = false
            )
        )
        assertTrue(
            AdBlockEngine.shouldBlockNavigation(
                targetUrl = "https://random-redirect.xyz/offer",
                currentPageUrl = googleSearch,
                adBlockEnabled = true,
                strictRedirectGuard = true,
                isUserGesture = true,
                isRedirect = true
            )
        )

        // Ad domains always blocked even on user gesture from search
        assertTrue(
            AdBlockEngine.shouldBlockNavigation(
                targetUrl = "https://www.googleadservices.com/pagead/aclk",
                currentPageUrl = googleSearch,
                adBlockEnabled = true,
                strictRedirectGuard = true,
                isUserGesture = true,
                isRedirect = false
            )
        )
    }

    @Test
    fun detectsSuspiciousBettingAndAdHostsWhileAllowingLegitimateSites() {
        assertTrue(AdBlockEngine.isSuspiciousAdOrBettingHost("meritking914.com"))
        assertTrue(AdBlockEngine.isSuspiciousAdOrBettingHost("casibom482.com"))
        assertTrue(AdBlockEngine.isSuspiciousAdOrBettingHost("denemebonus2026.xyz"))
        assertTrue(AdBlockEngine.isSuspiciousAdOrBettingHost("kralbahis77.com"))
        assertTrue(AdBlockEngine.isSuspiciousAdOrBettingHost("ad.example-cdn.net"))

        assertFalse(AdBlockEngine.isSuspiciousAdOrBettingHost("google.com"))
        assertFalse(AdBlockEngine.isSuspiciousAdOrBettingHost("tabii.com"))
        assertFalse(AdBlockEngine.isSuspiciousAdOrBettingHost("puhutv.com"))
        assertFalse(AdBlockEngine.isSuspiciousAdOrBettingHost("alphabet.com"))
    }

    @Test
    fun allowsVerificationInfraAndSeparatesSubframeFiltering() {
        val current = "https://www.hdfilmcehennemi.nl/film/test"
        assertFalse(AdBlockEngine.shouldBlockRequest("https://challenges.cloudflare.com/turnstile/v0/api.js", adBlockEnabled = true))
        assertFalse(AdBlockEngine.shouldBlockRequest("https://www.hdfilmcehennemi.nl/cdn-cgi/challenge-platform/scripts/jsd/main.js", adBlockEnabled = true))
        assertFalse(AdBlockEngine.shouldBlockNavigation("about:srcdoc", current, adBlockEnabled = true, strictRedirectGuard = true))
        assertFalse(AdBlockEngine.shouldBlockNavigation("https://challenges.cloudflare.com/cdn-cgi/challenge-platform/h/b/turnstile", current, adBlockEnabled = true, strictRedirectGuard = true))

        // Subframes: allow arbitrary player CDN iframes, block ad/betting iframes & bad schemes
        assertFalse(AdBlockEngine.shouldBlockSubframeNavigation("https://new-video-cdn.example/embed/abc", adBlockEnabled = true))
        assertFalse(AdBlockEngine.shouldBlockSubframeNavigation("about:srcdoc", adBlockEnabled = true))
        assertTrue(AdBlockEngine.shouldBlockSubframeNavigation("https://popads.net/iframe", adBlockEnabled = true))
        assertTrue(AdBlockEngine.shouldBlockSubframeNavigation("https://casibom888.com/banner", adBlockEnabled = true))
        assertTrue(AdBlockEngine.shouldBlockSubframeNavigation("intent://open#Intent;end", adBlockEnabled = true))
    }

    @Test
    fun detectsLikelyMirrorDomainSwitches() {
        assertTrue(AdBlockEngine.isLikelyMirrorDomainSwitch("ornekfilm12.com", "ornekfilm13.com"))
        assertTrue(AdBlockEngine.isLikelyMirrorDomainSwitch("dizisite.org", "dizisite2.org"))
        assertTrue(AdBlockEngine.isLikelyMirrorDomainSwitch("www.hdfilmcehennemi.nl", "www.hdfilmcehennemi.land"))
        assertTrue(AdBlockEngine.isLikelyMirrorDomainSwitch("dizipal2165.com", "dizipal2166.com"))
        assertTrue(AdBlockEngine.isLikelyMirrorDomainSwitch("www.dizibox.live", "www.dizibox.tv"))

        // Mirror navigation must pass strictRedirectGuard so shortcut banner can appear
        assertFalse(
            AdBlockEngine.shouldBlockNavigation(
                targetUrl = "https://www.hdfilmcehennemi.land/film-izle",
                currentPageUrl = "https://www.hdfilmcehennemi.nl/",
                adBlockEnabled = true,
                strictRedirectGuard = true,
                isUserGesture = true,
                isRedirect = true
            )
        )

        // Betting / ad domains must NEVER be treated as mirror domains
        assertFalse(AdBlockEngine.isLikelyMirrorDomainSwitch("casibom100.com", "casibom101.com"))
        assertFalse(AdBlockEngine.isLikelyMirrorDomainSwitch("youtube.com", "youtube.com"))
        assertFalse(AdBlockEngine.isLikelyMirrorDomainSwitch("google.com", "film.com"))
    }

    @Test
    fun cosmeticHideJsIsAndroid9CompatibleAndDoesNotTamperWindowOpen() {
        val js = AdBlockEngine.COSMETIC_HIDE_JS
        assertFalse("Must not use CSS :has() on Android 9 WebView", js.contains(":has("))
        assertFalse("Must not use CSS :is() on Android 9 WebView", js.contains(":is("))
        assertFalse("Must not use CSS :where() on Android 9 WebView", js.contains(":where("))
        assertFalse("Must not monkey-patch window.open (triggers anti-bot checks)", js.contains("window.open"))
        assertTrue("PRE_INJECT_GUARD_JS must stay empty", AdBlockEngine.PRE_INJECT_GUARD_JS.isEmpty())
        assertTrue("Must skip Shadow DOM containers", js.contains("shadowRoot"))
        assertTrue("Must skip turnstile containers", js.contains("turnstile"))
        assertNotNull(js)
    }

    @Test
    fun extractsHostAndRegistrableRootAccurately() {
        assertEquals("www.example.com", AdBlockEngine.extractHost("https://www.example.com:8443/path?x=1"))
        assertEquals("example.com", AdBlockEngine.registrableRoot("sub.m.example.com"))
        assertEquals("site.com.tr", AdBlockEngine.registrableRoot("cdn.site.com.tr"))
    }

    @Test
    fun demuxedHlsSegmentsFastPathCleanlyAndCosmeticJsHasNoContinuousObservers() {
        assertFalse(
            AdBlockEngine.shouldBlockRequest(
                "https://cdn-tr.hdfilmcehennemi.mobi/hls/audio_tr/seg-12.ts?token=abc&vast=0",
                adBlockEnabled = true
            )
        )
        assertFalse(
            AdBlockEngine.shouldBlockRequest(
                "https://stream.vidcdn.example/master/track_v1/chunk-44.m4s?sig=1",
                adBlockEnabled = true
            )
        )
        assertTrue(
            AdBlockEngine.shouldBlockRequest(
                "https://doubleclick.net/hls/ad-seg-1.ts",
                adBlockEnabled = true
            )
        )

        val cosmeticJs = AdBlockEngine.COSMETIC_HIDE_JS
        assertFalse("Must not use heavy MutationObserver", cosmeticJs.contains("MutationObserver"))
        assertFalse("Must not poll continuously with setInterval", cosmeticJs.contains("setInterval"))
        assertTrue("Must skip scanning when document.fullscreenElement is active", cosmeticJs.contains("fullscreenElement"))
    }

    @Test
    fun blocksCloakedSameDomainAdPopupsAndRedirectsWithoutFalsePositivesOnMovieSlugs() {
        val current = "https://www.hdfilmcehennemi.nl/film/dexter-resurrection/"

        // Cloaked affiliate/betting redirect endpoints on same domain
        assertTrue(AdBlockEngine.isCloakedAdRedirectPath("https://www.hdfilmcehennemi.nl/git/bet123"))
        assertTrue(AdBlockEngine.isCloakedAdRedirectPath("https://www.dizibox.live/go/sponsor1"))
        assertTrue(AdBlockEngine.isCloakedAdRedirectPath("https://www.dizimag.you/out.php?id=99"))
        assertTrue(AdBlockEngine.isCloakedAdRedirectPath("https://www.hdfilmcehennemi.nl/reklam/ust-banner"))
        assertTrue(AdBlockEngine.isCloakedAdRedirectPath("https://www.hdfilmcehennemi.nl/sponsor/promo"))

        // Popup/redirect to same-domain cloaked ad path must be blocked
        assertTrue(
            AdBlockEngine.shouldBlockNavigation(
                targetUrl = "https://www.hdfilmcehennemi.nl/git/bet123",
                currentPageUrl = current,
                adBlockEnabled = true,
                strictRedirectGuard = true,
                isUserGesture = true,
                isRedirect = false,
                isPopup = true
            )
        )
        assertTrue(
            AdBlockEngine.shouldBlockNavigation(
                targetUrl = "https://www.hdfilmcehennemi.nl/out.php?id=5",
                currentPageUrl = current,
                adBlockEnabled = true,
                strictRedirectGuard = true,
                isUserGesture = true,
                isRedirect = true,
                isPopup = false
            )
        )

        // Legitimate movie/series slugs containing similar substrings must NEVER match
        assertFalse(AdBlockEngine.isCloakedAdRedirectPath("https://www.hdfilmcehennemi.nl/film/goodfellas-izle/"))
        assertFalse(AdBlockEngine.isCloakedAdRedirectPath("https://www.hdfilmcehennemi.nl/dizi/outlander/sezon-1/bolum-1/"))
        assertFalse(AdBlockEngine.isCloakedAdRedirectPath("https://www.hdfilmcehennemi.nl/film/gone-girl/"))
        assertFalse(AdBlockEngine.isCloakedAdRedirectPath("https://www.hdfilmcehennemi.nl/dizi/clickbait/"))
        assertFalse(
            AdBlockEngine.shouldBlockNavigation(
                targetUrl = "https://www.hdfilmcehennemi.nl/dizi/outlander/sezon-1/bolum-2/",
                currentPageUrl = current,
                adBlockEnabled = true,
                strictRedirectGuard = true,
                isUserGesture = true,
                isRedirect = false,
                isPopup = true
            )
        )
    }

    @Test
    fun exportsConsistentExtensionConfigJsonForGeckoWebExtension() {
        val enabledCfg = AdBlockEngine.exportExtensionConfigJson(adBlockEnabled = true)
        assertEquals("config", enabledCfg.getString("type"))
        assertTrue(enabledCfg.getBoolean("adBlockEnabled"))

        val domains = enabledCfg.getJSONArray("adDomains")
        val tokens = enabledCfg.getJSONArray("bettingTokens")
        val pathHints = enabledCfg.getJSONArray("adPathHints")
        assertTrue("adDomains must not be empty", domains.length() > 30)
        assertTrue("bettingTokens must not be empty", tokens.length() > 15)
        assertTrue("adPathHints must not be empty", pathHints.length() > 5)

        val domainSet = (0 until domains.length()).map { domains.getString(it) }.toSet()
        assertTrue(domainSet.contains("doubleclick.net"))
        assertTrue(domainSet.contains("popads.net"))

        val disabledCfg = AdBlockEngine.exportExtensionConfigJson(adBlockEnabled = false)
        assertFalse(disabledCfg.getBoolean("adBlockEnabled"))
    }
}
