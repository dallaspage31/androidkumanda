package com.kumandan.tv.core

/**
 * One-time bookmark migrations. Pure logic so it can be unit tested.
 *
 * Rules:
 *  - Bookmarks the user added or edited are NEVER removed.
 *  - Old factory defaults that the user did not touch (same id AND same url) are replaced
 *    by the new streaming defaults.
 *  - New defaults are only added if a bookmark for the same site (brand label) is not
 *    already present, so user-updated mirror domains are respected.
 */
object BookmarkMigration {

    /** Factory defaults shipped up to v3.1.0, keyed by id -> original url. */
    val LEGACY_DEFAULTS: Map<String, String> = mapOf(
        "bm_yt" to "https://www.youtube.com/tv",
        "bm_tabii" to "https://www.tabii.com",
        "bm_puhu" to "https://puhutv.com",
        "bm_trt_canli" to "https://www.tabii.com/tr/watch/live/trt1",
        "bm_kick" to "https://kick.com",
        "bm_twitch" to "https://www.twitch.tv",
        "bm_plex" to "https://watch.plex.tv",
        "bm_google" to "https://www.google.com",
        "bm_wiki" to "https://www.wikipedia.org"
    )

    private fun normUrl(url: String): String =
        url.trim().trimEnd('/').lowercase().removePrefix("http://").removePrefix("https://").removePrefix("www.")

    /**
     * Brand label of a host: "www.hdfilmcehennemi.nl" -> "hdfilmcehennemi",
     * "dizipal2165.com" -> "dizipal" (trailing mirror digits stripped).
     */
    fun brandLabel(url: String): String {
        val host = url.trim().lowercase()
            .substringAfter("://")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore(':')
            .removePrefix("www.")
        val parts = host.split('.').filter { it.isNotEmpty() }
        val label = when {
            parts.size >= 3 && parts.last().length == 2 &&
                parts[parts.size - 2] in setOf("com", "co", "net", "org", "gen", "web", "tv") -> parts[parts.size - 3]
            parts.size >= 2 -> parts[parts.size - 2]
            parts.size == 1 -> parts[0]
            else -> ""
        }
        return label.replace(Regex("\\d+$"), "")
    }

    fun isUntouchedLegacyDefault(bm: WebBookmark): Boolean {
        val legacyUrl = LEGACY_DEFAULTS[bm.id] ?: return false
        return normUrl(legacyUrl) == normUrl(bm.url)
    }

    /**
     * v4 migration: drop untouched legacy defaults, put new streaming defaults first,
     * then keep every user bookmark in its original order.
     */
    fun migrateToV4(current: List<WebBookmark>, newDefaults: List<WebBookmark>): List<WebBookmark> {
        val userKept = current.filterNot { isUntouchedLegacyDefault(it) }
        val existingIds = userKept.map { it.id }.toSet()
        val existingBrands = userKept.map { brandLabel(it.url) }.filter { it.isNotEmpty() }.toSet()

        val toAdd = newDefaults.filter { def ->
            def.id !in existingIds && brandLabel(def.url) !in existingBrands
        }
        return toAdd + userKept
    }
}
