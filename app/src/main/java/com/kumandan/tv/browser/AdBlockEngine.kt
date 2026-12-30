package com.kumandan.tv.browser

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

object AdBlockEngine {

    fun exportExtensionConfigJson(adBlockEnabled: Boolean): JSONObject {
        return JSONObject().apply {
            put("type", "config")
            put("adBlockEnabled", adBlockEnabled)
            put("adDomains", JSONArray(AD_DOMAINS.toList()))
            put("bettingTokens", JSONArray(BETTING_OR_AD_HOST_TOKENS))
            put("adPathHints", JSONArray(AD_PATH_HINTS))
        }
    }

    private val AD_DOMAINS: Set<String> = hashSetOf(
        // Google / DoubleClick / YouTube ads & trackers
        "doubleclick.net",
        "pubads.g.doubleclick.net",
        "securepubads.g.doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "adservice.google.com.tr",
        "pagead2.googlesyndication.com",
        "tpc.googlesyndication.com",
        "imasdk.googleapis.com",
        "s0.2mdn.net",
        "2mdn.net",
        "googletagmanager.com",
        "googletagservices.com",
        "google-analytics.com",
        "ssl.google-analytics.com",
        "analytics.google.com",
        "fundingchoicesmessages.google.com",
        "moatads.com",
        "adsafeprotected.com",
        "serving-sys.com",
        "admob.com",
        "app-measurement.com",
        // Popunder / Redirect / Aggressive ad networks
        "popads.net",
        "popcash.net",
        "popunder.net",
        "popunderjs.com",
        "propellerads.com",
        "propellerclick.com",
        "onclickalgo.com",
        "onclkds.com",
        "onclickmax.com",
        "onclickperformance.com",
        "exoclick.com",
        "exosrv.com",
        "realsrv.com",
        "syndication.exoclick.com",
        "juicyads.com",
        "trafficjunky.net",
        "trafficfactory.biz",
        "adsterra.com",
        "adsterratools.com",
        "highperformanceformat.com",
        "profitabledisplaynetwork.com",
        "effectivegatecpm.com",
        "monetag.com",
        "alwingulla.com",
        "glizauke.net",
        "thaudray.com",
        "clickadu.com",
        "clickadu.net",
        "clickaine.com",
        "hilltopads.net",
        "admaven.com",
        "adsco.re",
        "acscdn.com",
        "tsyndicate.com",
        "tsyndicate.net",
        "a-ads.com",
        "adspyglass.com",
        "adskeeper.com",
        "adskeeper.co.uk",
        "bidvertiser.com",
        "infolinks.com",
        "revrtb.com",
        "zedo.com",
        "adroll.com",
        "pushwoosh.com",
        "onesignal.com",
        "histats.com",
        "whos.amung.us",
        "amung.us",
        "counter.yadro.ru",
        "statcounter.com",
        // Native / Programmatic / Video VAST
        "taboola.com",
        "outbrain.com",
        "mgid.com",
        "revcontent.com",
        "criteo.com",
        "criteo.net",
        "adnxs.com",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "casalemedia.com",
        "indexww.com",
        "lijit.com",
        "sharethrough.com",
        "smartadserver.com",
        "33across.com",
        "triplelift.com",
        "bidswitch.net",
        "contextweb.com",
        "turn.com",
        "teads.tv",
        "advertising.com",
        "adform.net",
        "adtech.de",
        "quantserve.com",
        "scorecardresearch.com",
        "comscore.com",
        "chartbeat.com",
        "newrelic.com",
        "hotjar.com",
        "clarity.ms",
        "spotxchange.com",
        "spotx.tv",
        "springserve.com",
        "connatix.com",
        "aniview.com",
        "brid.tv",
        "lkqd.net",
        "vdo.ai",
        "primis.tech",
        "smartclip.net",
        "innovid.com",
        "extreme-dm.com",
        "admixer.net",
        "adkernel.com",
        "trafficshop.com",
        "ero-advertising.com",
        "trafficstars.com",
        "plugrush.com",
        "adxpansion.com",
        "adcash.com",
        "adcash.net",
        "adtng.com",
        "outoctillery.com",
        "pushance.com",
        "pushengage.com",
        "gravitec.net",
        "betterbanners.org",
        "cdn-adn.com",
        "adserver.org",
        "adsymptotic.com",
        "demdex.net",
        "krxd.net",
        "bluekai.com",
        "exelator.com",
        "eyeota.net",
        "rlcdn.com",
        "mathtag.com",
        "tapad.com",
        "doubleverify.com",
        "omtrdc.net",
        "2o7.net",
        "branch.io",
        "adjust.com",
        "appsflyer.com",
        "kochava.com",
        "mixpanel.com",
        "segment.io",
        "segment.com",
        "amplitude.com",
        // Regional / TR / Betting / Illegal Casino Popups
        "mc.yandex.ru",
        "an.yandex.ru",
        "yandexadexchange.net",
        "adfox.ru",
        "reklamstore.com",
        "admatic.com.tr",
        "virgul.com",
        "adplus.com.tr",
        "reklamz.com",
        "gemius.pl",
        "hit.gemius.pl",
        "adjug.com",
        "admost.com",
        "bet365.com",
        "1xbet.com",
        "betwinner.com",
        "1win.com",
        "mostbet.com",
        "melbet.com",
        "bets10.com",
        "mobilbahis.com",
        "tipobet365.com",
        "meritking.com",
        "casibom.com",
        "marsbahis.com",
        "holiganbet.com",
        "grandpashabet.com",
        "jojobet.com",
        "sahabet.com",
        "dinamobet.com",
        "onwin.com",
        "rexbet.com",
        "superbetin.com",
        "betboo.com",
        "tempobet.com",
        "vaycasino.com",
        "matadorbet.com"
    )

    private val BETTING_OR_AD_HOST_TOKENS = listOf(
        "1xbet", "mostbet", "melbet", "betwinner", "bets10", "mobilbahis",
        "grandpasha", "holiganbet", "casibom", "vaycasino", "meritking",
        "marsbahis", "matadorbet", "sweetbonanza", "tempobet", "betboo",
        "superbetin", "rexbet", "sahabet", "dinamobet", "tipobet",
        "jojobet", "onwin", "bahsegel", "tumbet", "betist", "pinupbet",
        "popunder", "clickadu", "adsterra", "propellerads", "exoclick",
        "juicyads", "trafficjunky", "hilltopads", "popcash", "popads",
        "denemebonus", "freespin", "betconstruct", "monetag", "alwingulla",
        "effectivegatecpm", "highperformanceformat", "profitabledisplay",
        "bahis", "casino", "rulet", "bonanza"
    )

    private val SAFE_CROSS_DOMAIN_SUFFIXES: Set<String> = hashSetOf(
        "google.com",
        "google.com.tr",
        "youtube.com",
        "youtu.be",
        "googlevideo.com",
        "ytimg.com",
        "wikipedia.org",
        "wikimedia.org",
        "vimeo.com",
        "dailymotion.com",
        "cloudflare.com",
        "hcaptcha.com",
        "recaptcha.net",
        "github.com",
        "tabii.com",
        "puhutv.com",
        "trtizle.com",
        "kick.com",
        "twitch.tv",
        "ttvnw.net",
        "plex.tv",
        "jwpcdn.com",
        "akamaized.net",
        "cloudfront.net",
        "fastplay.mom",
        "molystream.org",
        "vidmoly.to",
        "vidmoly.me",
        "ok.ru",
        "japierdolevid.com",
        "epikplayer.xyz"
    )

    private val SEARCH_ENGINE_ROOTS: Set<String> = hashSetOf(
        "google.com",
        "google.com.tr",
        "bing.com",
        "duckduckgo.com",
        "yandex.com",
        "yandex.com.tr",
        "yandex.ru",
        "yahoo.com",
        "ecosia.org"
    )

    private val MEDIA_EXTENSIONS = listOf(
        ".m3u8", ".mpd", ".ts", ".m4s", ".mp4", ".webm", ".mkv", ".vtt", ".srt", ".aac", ".mp3"
    )

    private val AD_PATH_HINTS = listOf(
        "/pagead/",
        "/adserver/",
        "/popunder",
        "/vast.xml",
        "/vast?",
        "vpaid",
        "prebid",
        "/ads.js",
        "/advert",
        "/analytics.js",
        "/doubleclick/",
        "/preroll",
        "/adtag"
    )

    fun extractHost(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val trimmed = url.trim()
        return try {
            val uri = URI(trimmed)
            val host = uri.host ?: return fallbackHostExtract(trimmed)
            host.lowercase(Locale.US).trimEnd('.')
        } catch (_: Throwable) {
            fallbackHostExtract(trimmed)
        }
    }

    private fun fallbackHostExtract(url: String): String? {
        val afterScheme = url.substringAfter("://", url)
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPort = authority.substringAfterLast('@')
        val host = hostPort.substringBefore(':')
        return host.lowercase(Locale.US).trimEnd('.').ifBlank { null }
    }

    fun isAdDomain(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        var current: String = host.lowercase(Locale.US)
        while (current.isNotEmpty()) {
            if (current in AD_DOMAINS) return true
            val dotIdx = current.indexOf('.')
            if (dotIdx < 0) break
            current = current.substring(dotIdx + 1)
        }
        return false
    }

    fun isSuspiciousAdOrBettingHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val root = registrableRoot(host)
        val mainLabel = root.substringBefore('.')
        if (BETTING_OR_AD_HOST_TOKENS.any { token ->
                mainLabel == token || ((token.length >= 6 || token == "bahis" || token == "rulet") && mainLabel.contains(token))
            }
        ) {
            return true
        }
        if (host.startsWith("ad.") || host.startsWith("ads.") || host.startsWith("adserver.") || host.startsWith("pop.") || host.startsWith("trk.")) {
            return true
        }
        return false
    }

    fun isAdOrBettingDomain(host: String?): Boolean {
        return isAdDomain(host) || isSuspiciousAdOrBettingHost(host)
    }

    fun isMediaStreamUrl(url: String): Boolean {
        val clean = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        return MEDIA_EXTENSIONS.any { clean.endsWith(it) }
    }

    fun shouldBlockRequest(url: String, adBlockEnabled: Boolean): Boolean {
        if (!adBlockEnabled) return false
        val lower = url.trim().lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false
        }
        // Never block Cloudflare Turnstile, reCAPTCHA, hCaptcha, or /cdn-cgi/ challenge resources
        if (BrowserIdentity.isVerificationInfraUrl(lower)) {
            return false
        }
        val host = extractHost(lower)

        // Never delay or break actual video/subtitle/demuxed audio segments
        if (isMediaStreamUrl(lower) ||
            lower.contains("/hls/") ||
            lower.contains(".m4s?") ||
            lower.contains(".ts?") ||
            lower.contains("/embed/sheila/")
        ) {
            return isAdDomain(host)
        }

        if (isAdOrBettingDomain(host)) return true
        return AD_PATH_HINTS.any { lower.contains(it) }
    }

    fun registrableRoot(host: String): String {
        val parts = host.lowercase(Locale.US).split('.').filter { it.isNotEmpty() }
        if (parts.size <= 2) return parts.joinToString(".")
        val last = parts.last()
        val secondLast = parts[parts.size - 2]
        // Handle common 2-level ccTLDs like com.tr, co.uk, org.uk
        if (last.length == 2 && secondLast in setOf("com", "co", "net", "org", "gen", "web", "tv") && parts.size >= 3) {
            return "${parts[parts.size - 3]}.$secondLast.$last"
        }
        return "$secondLast.$last"
    }

    /**
     * Detects mirror domain rotations such as:
     *  - numbered rotations: dizipal2165.com -> dizipal2166.com, dizisite.org -> dizisite2.org
     *  - TLD rotations: hdfilmcehennemi.nl -> hdfilmcehennemi.land, dizibox.live -> dizibox.tv
     */
    fun isLikelyMirrorDomainSwitch(oldHost: String?, newHost: String?): Boolean {
        if (oldHost.isNullOrBlank() || newHost.isNullOrBlank()) return false
        if (isAdOrBettingDomain(newHost)) return false

        val rootOld = registrableRoot(oldHost)
        val rootNew = registrableRoot(newHost)
        if (rootOld == rootNew) return false

        val labelOld = rootOld.substringBefore('.')
        val labelNew = rootNew.substringBefore('.')

        // Case 1: Same brand name switching TLD (e.g. hdfilmcehennemi.nl -> hdfilmcehennemi.land)
        if (labelOld == labelNew && labelOld.length >= 5) {
            return true
        }

        // Case 2: Numbered domain rotation (e.g. dizipal2165.com -> dizipal2166.com)
        val suffixDigits = Regex("[-_]?\\d+$")
        val baseOld = labelOld.replace(suffixDigits, "")
        val baseNew = labelNew.replace(suffixDigits, "")
        val hasDigits = labelOld != baseOld || labelNew != baseNew

        return hasDigits && baseOld.length >= 4 && baseOld == baseNew
    }

    /**
     * Subframe/iframe navigation guard: blocks bad schemes and known ad/betting domains
     * without breaking legitimate video embed CDNs or Cloudflare Turnstile iframes.
     */
    fun shouldBlockSubframeNavigation(targetUrl: String, adBlockEnabled: Boolean): Boolean {
        val lower = targetUrl.trim().lowercase(Locale.US)
        if (lower == "about:blank" || lower == "about:srcdoc") return false
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return true
        }
        if (BrowserIdentity.isVerificationInfraUrl(lower)) return false
        val targetHost = extractHost(lower) ?: return true
        return adBlockEnabled && isAdOrBettingDomain(targetHost)
    }

    private val CLOAKED_AD_PATH_PREFIXES = listOf(
        "/go/",
        "/git/",
        "/out/",
        "/reklam/",
        "/reklam-",
        "/sponsor/",
        "/aff/",
        "/affiliate/",
        "/click/",
        "/clk/",
        "/trk/",
        "/track/",
        "/redirect/",
        "/redir/",
        "/visit/",
        "/promo/"
    )

    private val CLOAKED_AD_EXACT_PATHS = setOf(
        "/go",
        "/git",
        "/out",
        "/reklam",
        "/sponsor",
        "/redirect.php",
        "/out.php",
        "/git.php",
        "/go.php",
        "/click.php",
        "/reklam.php"
    )

    /**
     * Detects same-domain cloaked affiliate/betting redirect endpoints common on streaming sites
     * (e.g. /git/123, /go/bonus, /out.php?id=5, /reklam/banner) without matching movie/series slugs
     * such as /film/goodfellas or /dizi/outlander.
     */
    fun isCloakedAdRedirectPath(url: String): Boolean {
        val lower = url.trim().lowercase(Locale.US)
        val afterScheme = lower.substringAfter("://", "")
        if (afterScheme.isEmpty()) return false
        val slashIdx = afterScheme.indexOf('/')
        if (slashIdx < 0) return false
        val path = afterScheme.substring(slashIdx)
            .substringBefore('?')
            .substringBefore('#')
        if (path.isEmpty() || path == "/") return false
        if (path in CLOAKED_AD_EXACT_PATHS) return true
        if (CLOAKED_AD_PATH_PREFIXES.any { path.startsWith(it) }) return true
        val lastSeg = path.substringAfterLast('/')
        return lastSeg in setOf("redirect.php", "out.php", "git.php", "go.php", "click.php", "reklam.php")
    }

    fun shouldBlockNavigation(
        targetUrl: String,
        currentPageUrl: String?,
        adBlockEnabled: Boolean,
        strictRedirectGuard: Boolean,
        isUserGesture: Boolean = true,
        isRedirect: Boolean = false,
        isPopup: Boolean = false
    ): Boolean {
        val lower = targetUrl.trim().lowercase(Locale.US)
        if (lower == "about:blank" || lower == "about:srcdoc") return false
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            // Block intent://, market://, javascript: popup hijacks
            return true
        }
        if (BrowserIdentity.isVerificationInfraUrl(lower)) {
            return false
        }

        val targetHost = extractHost(lower) ?: return true
        if (adBlockEnabled && isAdOrBettingDomain(targetHost)) {
            return true
        }
        if (adBlockEnabled && (isPopup || isRedirect || !isUserGesture) && isCloakedAdRedirectPath(lower)) {
            return true
        }

        if (!strictRedirectGuard || currentPageUrl.isNullOrBlank()) {
            return false
        }

        val currentLower = currentPageUrl.trim().lowercase(Locale.US)
        if (currentLower == "about:blank" || currentLower == "about:srcdoc") return false
        val currentHost = extractHost(currentLower) ?: return false

        // Allow same host or same registrable root domain (e.g. m.site.com -> www.site.com)
        if (registrableRoot(targetHost) == registrableRoot(currentHost)) {
            return false
        }

        // Allow legitimate mirror domain switch (e.g. hdfilmcehennemi.nl -> hdfilmcehennemi.land)
        if (isLikelyMirrorDomainSwitch(currentHost, targetHost)) {
            return false
        }

        // Allow known safe platforms
        if (SAFE_CROSS_DOMAIN_SUFFIXES.any { targetHost == it || targetHost.endsWith(".$it") }) {
            return false
        }

        // Allow user-clicked search results originating from search engines (non-redirect)
        if (registrableRoot(currentHost) in SEARCH_ENGINE_ROOTS && isUserGesture && !isRedirect) {
            return false
        }

        // Block unexpected off-domain top-level redirect (typical popunder/betting hijack)
        return true
    }

    /**
     * Kept intentionally empty: popups are blocked natively by Chromium via
     * setSupportMultipleWindows(true) + WebChromeClient.onCreateWindow() rather than
     * mutating window.open, which triggers anti-tamper bot checks.
     */
    const val PRE_INJECT_GUARD_JS: String = ""

    /**
     * Android 9 (API 28) WebView compatible cosmetic ad blocker & bounded overlay sweeper.
     * Pure CSS3 selectors (no :has/:is/:where), zero continuous background timers,
     * no core JS API tampering (no window.open override), and skips verification challenges.
     */
    const val COSMETIC_HIDE_JS: String = """
        (function() {
            try {
                var hrefLower = (window.location && window.location.href ? window.location.href : '').toLowerCase();
                if (hrefLower.indexOf('/cdn-cgi/challenge') >= 0 ||
                    hrefLower.indexOf('__cf_chl_') >= 0 ||
                    hrefLower.indexOf('challenges.cloudflare.com') >= 0 ||
                    document.getElementById('challenge-running') ||
                    document.getElementById('cf-challenge-running')) {
                    return;
                }
                if (!window.__kumandanAdStyle) {
                    window.__kumandanAdStyle = true;
                    var style = document.createElement('style');
                    style.textContent =
                        '.adsbygoogle, ins.adsbygoogle, [id^="google_ads"], [id^="div-gpt-ad"], ' +
                        '[class*="popunder"], [id*="popunder"], [class*="ad-banner"], [id*="ad-banner"], ' +
                        '[class*="preroll"], [id*="preroll"], [class*="vast-"], ' +
                        'iframe[src*="doubleclick"], iframe[src*="googlesyndication"], iframe[src*="popads"], iframe[src*="adsterra"] ' +
                        '{ display: none !important; visibility: hidden !important; pointer-events: none !important; }';
                    (document.head || document.documentElement).appendChild(style);
                }

                function hideEl(el) {
                    el.style.setProperty('display', 'none', 'important');
                    el.style.setProperty('visibility', 'hidden', 'important');
                    el.style.setProperty('pointer-events', 'none', 'important');
                }

                function sweepOverlays() {
                    try {
                        if (document.fullscreenElement || document.webkitFullscreenElement) return;
                        var candidates = document.querySelectorAll('[class*="ad-overlay"], [class*="reklam"], [id*="reklam"], [class*="popup-ad"]');
                        for (var i = 0; i < candidates.length; i++) {
                            var c = candidates[i];
                            if (!c.shadowRoot && !c.querySelector('video, iframe, input, textarea')) {
                                hideEl(c);
                            }
                        }

                        var vw = window.innerWidth || document.documentElement.clientWidth || 1280;
                        var vh = window.innerHeight || document.documentElement.clientHeight || 720;
                        var all = document.body ? document.body.querySelectorAll('div, a, section, aside') : [];
                        var limit = Math.min(all.length, 320);
                        for (var j = 0; j < limit; j++) {
                            var el = all[j];
                            if (el.shadowRoot) continue;
                            var cls = (el.className && typeof el.className === 'string') ? el.className.toLowerCase() : '';
                            if (cls.indexOf('turnstile') >= 0 || cls.indexOf('captcha') >= 0 || cls.indexOf('challenge') >= 0) continue;
                            if (el.querySelector('video, iframe, input, textarea, button')) continue;
                            var st = window.getComputedStyle(el);
                            if (st.position !== 'fixed' && st.position !== 'absolute') continue;
                            var zi = parseInt(st.zIndex, 10);
                            if (isNaN(zi) || zi < 900) continue;
                            var rect = el.getBoundingClientRect();
                            if (rect.width >= vw * 0.45 && rect.height >= vh * 0.45) {
                                var bg = st.backgroundColor || '';
                                if (st.opacity === '0' || bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)' || el.tagName === 'A') {
                                    hideEl(el);
                                }
                            }
                        }
                    } catch (e) {}
                }

                sweepOverlays();
                if (!window.__kumandanSweeperStarted) {
                    window.__kumandanSweeperStarted = true;
                    setTimeout(sweepOverlays, 1400);
                    setTimeout(sweepOverlays, 3200);
                }
            } catch (e) {}
        })();
    """

    /**
     * Bridges webpage text/search inputs back to Android TV native dialog and lets phone console inject text.
     */
    const val WEB_INPUT_BRIDGE_JS: String = """
        (function() {
            try {
                function isEditableTextEl(el) {
                    if (!el) return false;
                    var tag = (el.tagName || '').toUpperCase();
                    if (tag === 'TEXTAREA') return !el.readOnly && !el.disabled;
                    if (tag === 'INPUT') {
                        var t = (el.type || 'text').toLowerCase();
                        var ignored = {hidden:1, checkbox:1, radio:1, submit:1, button:1, reset:1, range:1, file:1, image:1, color:1};
                        return !ignored[t] && !el.readOnly && !el.disabled;
                    }
                    return el.isContentEditable === true;
                }

                function setNativeValue(el, val) {
                    if (el.isContentEditable) {
                        el.textContent = val;
                    } else {
                        var proto = el.tagName === 'TEXTAREA'
                            ? window.HTMLTextAreaElement && window.HTMLTextAreaElement.prototype
                            : window.HTMLInputElement && window.HTMLInputElement.prototype;
                        var desc = proto ? Object.getOwnPropertyDescriptor(proto, 'value') : null;
                        if (desc && desc.set) {
                            desc.set.call(el, val);
                        } else {
                            el.value = val;
                        }
                    }
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                }

                if (!window.__kumandanInputHooked) {
                    window.__kumandanInputHooked = true;
                    document.addEventListener('click', function(ev) {
                        var el = ev.target;
                        if (!isEditableTextEl(el) && el && el.closest) {
                            el = el.closest('input, textarea, [contenteditable="true"]');
                        }
                        if (isEditableTextEl(el) && window.KumandanBridge && KumandanBridge.onEditableTapped) {
                            window.__kumandanLastInput = el;
                            var val = el.isContentEditable ? (el.textContent || '') : (el.value || '');
                            var hint = el.getAttribute('placeholder') || el.getAttribute('aria-label') || el.name || '';
                            var type = el.type || el.tagName || 'text';
                            KumandanBridge.onEditableTapped(val, hint, type);
                        }
                    }, true);
                }

                window.__kumandanFillInput = function(text, submit) {
                    var el = window.__kumandanLastInput;
                    if (!el || !document.contains(el)) {
                        var ae = document.activeElement;
                        if (isEditableTextEl(ae)) {
                            el = ae;
                        } else {
                            el = document.querySelector('input[type="search"], input[name*="q"], input[name*="ara"], input[name*="search"], input[type="text"], input:not([type]), textarea');
                        }
                    }
                    if (!el) return false;
                    window.__kumandanLastInput = el;
                    try { el.focus(); } catch (e) {}
                    setNativeValue(el, text);
                    if (submit) {
                        try {
                            var kd = new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true });
                            var kp = new KeyboardEvent('keypress', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true });
                            var ku = new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true });
                            el.dispatchEvent(kd);
                            el.dispatchEvent(kp);
                            el.dispatchEvent(ku);
                        } catch (e) {}
                        if (el.form && typeof el.form.submit === 'function') {
                            try {
                                var btn = el.form.querySelector('button[type="submit"], input[type="submit"]');
                                if (btn) btn.click(); else el.form.submit();
                            } catch (e) {}
                        }
                    }
                    return true;
                };
            } catch (e) {}
        })();
    """

    const val MAXIMIZE_VIDEO_JS: String = """
        (function() {
            try {
                if (window.__kumandanMaxEl) {
                    var prev = window.__kumandanMaxEl;
                    prev.style.cssText = window.__kumandanMaxPrevCss || '';
                    window.__kumandanMaxEl = null;
                    return 'restored';
                }
                var videos = document.querySelectorAll('video');
                var target = null;
                for (var i = 0; i < videos.length; i++) {
                    if (!videos[i].paused) { target = videos[i]; break; }
                }
                if (!target && videos.length > 0) target = videos[0];
                if (target) {
                    if (target.requestFullscreen) { target.requestFullscreen(); return 'fs'; }
                    if (target.webkitRequestFullscreen) { target.webkitRequestFullscreen(); return 'fs'; }
                    if (target.webkitEnterFullscreen) { target.webkitEnterFullscreen(); return 'fs'; }
                }
                if (!target) {
                    var frames = document.querySelectorAll('iframe');
                    var bestArea = 0;
                    for (var j = 0; j < frames.length; j++) {
                        var r = frames[j].getBoundingClientRect();
                        var area = r.width * r.height;
                        if (r.width >= 200 && r.height >= 120 && area > bestArea) {
                            bestArea = area;
                            target = frames[j];
                        }
                    }
                    if (target && target.requestFullscreen) { target.requestFullscreen(); return 'fs'; }
                }
                if (target) {
                    window.__kumandanMaxEl = target;
                    window.__kumandanMaxPrevCss = target.style.cssText || '';
                    target.style.setProperty('position', 'fixed', 'important');
                    target.style.setProperty('top', '0', 'important');
                    target.style.setProperty('left', '0', 'important');
                    target.style.setProperty('width', '100vw', 'important');
                    target.style.setProperty('height', '100vh', 'important');
                    target.style.setProperty('z-index', '2147483647', 'important');
                    target.style.setProperty('background', '#000', 'important');
                    return 'css';
                }
                return 'none';
            } catch (e) {
                return 'err';
            }
        })();
    """

    const val EXIT_MAXIMIZE_VIDEO_JS: String = """
        (function() {
            try {
                if (window.__kumandanMaxEl) {
                    var prev = window.__kumandanMaxEl;
                    prev.style.cssText = window.__kumandanMaxPrevCss || '';
                    window.__kumandanMaxEl = null;
                    return 'restored';
                }
                if (document.fullscreenElement || document.webkitFullscreenElement) {
                    if (document.exitFullscreen) { document.exitFullscreen(); return 'restored'; }
                    if (document.webkitExitFullscreen) { document.webkitExitFullscreen(); return 'restored'; }
                }
                return 'none';
            } catch (e) {
                return 'none';
            }
        })();
    """
}
