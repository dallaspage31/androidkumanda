package com.kumandan.tv.browser

import java.util.Locale

/**
 * Pure (Android-free) browser identity, WebView version inspection, and
 * verification/challenge page detection helpers.
 *
 * Keeps User-Agent consistent with the real Chromium WebView TLS, Sec-CH-UA,
 * navigator.platform, and WebGL fingerprint to avoid spurious bot blocks.
 */
object BrowserIdentity {

    private val CHROME_VERSION_REGEX = Regex("""Chrome/(\d+(?:\.\d+)*)""")

    private val VERIFICATION_INFRA_SUFFIXES = listOf(
        "challenges.cloudflare.com",
        "static.cloudflareinsights.com",
        "hcaptcha.com",
        "recaptcha.net"
    )

    private val CHALLENGE_TITLE_HINTS = listOf(
        "just a moment",
        "bir dakika",
        "attention required",
        "checking your browser",
        "checking if the site connection is secure",
        "verify you are human",
        "insan olduğunuzu doğrulayın",
        "güvenlik doğrulaması",
        "ddos protection by cloudflare"
    )

    fun extractChromiumVersion(systemDefaultUa: String?): String? {
        if (systemDefaultUa.isNullOrBlank()) return null
        return CHROME_VERSION_REGEX.find(systemDefaultUa)?.groupValues?.getOrNull(1)
    }

    fun extractChromiumMajorVersion(systemDefaultUa: String?): Int? {
        val full = extractChromiumVersion(systemDefaultUa) ?: return null
        return full.substringBefore('.').toIntOrNull()
    }

    /**
     * Derives a desktop UA using the *actual* installed Chromium version instead of a
     * stale hardcoded version string. Falls back to the system default UA if unreadable.
     */
    fun deriveDesktopUserAgent(systemDefaultUa: String?): String {
        val clean = systemDefaultUa?.trim().orEmpty()
        val version = extractChromiumVersion(clean) ?: return clean
        val major = version.substringBefore('.')
        val reducedVersion = "$major.0.0.0"
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$reducedVersion Safari/537.36"
    }

    /**
     * By default returns the unmodified Android System WebView UA so TLS, HTTP/2,
     * Client Hints, navigator.platform, and JS engine characteristics stay consistent.
     */
    fun resolveUserAgent(systemDefaultUa: String, desktopMode: Boolean): String {
        val clean = systemDefaultUa.trim()
        if (!desktopMode) return clean
        return deriveDesktopUserAgent(clean).ifBlank { clean }
    }

    fun isVerificationInfraHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val h = host.lowercase(Locale.US).trimEnd('.')
        return VERIFICATION_INFRA_SUFFIXES.any { h == it || h.endsWith(".$it") }
    }

    fun isVerificationInfraUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.trim().lowercase(Locale.US)
        if (lower == "about:blank" || lower == "about:srcdoc") return true
        val host = AdBlockEngine.extractHost(lower)
        if (isVerificationInfraHost(host)) return true
        if (lower.contains("/cdn-cgi/")) return true
        if (host != null && (host == "www.gstatic.com" || host == "gstatic.com") && lower.contains("/recaptcha/")) {
            return true
        }
        return false
    }

    fun isChallengePageUrlOrTitle(url: String?, title: String?): Boolean {
        val u = url.orEmpty().trim().lowercase(Locale.US)
        if (u.contains("/cdn-cgi/challenge") ||
            u.contains("__cf_chl_") ||
            u.contains("challenges.cloudflare.com")
        ) {
            return true
        }
        val t = title.orEmpty().trim().lowercase(Locale.US)
        if (t.isNotEmpty() && CHALLENGE_TITLE_HINTS.any { t.contains(it) }) {
            return true
        }
        return false
    }

    fun isWebViewOutdated(majorVersion: Int?): Boolean {
        return majorVersion != null && majorVersion < 115
    }
}
