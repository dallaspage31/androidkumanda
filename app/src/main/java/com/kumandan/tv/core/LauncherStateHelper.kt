package com.kumandan.tv.core

data class AppEntry(
    val packageName: String,
    val label: String,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false
)

data class AppSectionResult(
    val favorites: List<AppEntry>,
    val visibleAll: List<AppEntry>,
    val hiddenCount: Int
)

data class LauncherGridKey(
    val appPackagesHash: Int,
    val pinned: List<String>,
    val hidden: List<String>,
    val showHidden: Boolean
)

object LauncherStateHelper {
    val AUTO_MEDIA_HINTS = listOf(
        "youtube", "netflix", "amazon", "disney", "spotify",
        "stremio", "kodi", "vlc", "plex", "twitch", "iptv", "mubi", "tabii", "tod", "gain", "blutv", "exxen"
    )

    fun computeGridKey(
        appPackages: List<String>,
        pinnedPackages: List<String>,
        hiddenPackages: List<String>,
        showHidden: Boolean
    ): LauncherGridKey {
        return LauncherGridKey(
            appPackagesHash = appPackages.hashCode(),
            pinned = pinnedPackages.toList(),
            hidden = hiddenPackages.toList(),
            showHidden = showHidden
        )
    }

    fun computeSections(
        apps: List<AppEntry>,
        pinnedPackages: List<String>,
        hiddenPackages: List<String>,
        showHidden: Boolean
    ): AppSectionResult {
        val pinnedSet = pinnedPackages.toSet()
        val hiddenSet = hiddenPackages.toSet()

        val updatedAll = apps.map {
            it.copy(
                isPinned = it.packageName in pinnedSet,
                isHidden = it.packageName in hiddenSet
            )
        }
        val byPkg = updatedAll.associateBy { it.packageName }

        val favorites = if (pinnedSet.isNotEmpty()) {
            pinnedPackages.mapNotNull { pkg ->
                byPkg[pkg]?.takeIf { !it.isHidden }
            }
        } else {
            updatedAll.filter { app ->
                !app.isHidden && AUTO_MEDIA_HINTS.any { hint ->
                    app.packageName.contains(hint, ignoreCase = true)
                }
            }.take(8)
        }

        val visibleAll = if (showHidden) {
            updatedAll
        } else {
            updatedAll.filter { !it.isHidden }
        }

        val actualHiddenCount = updatedAll.count { it.isHidden }

        return AppSectionResult(
            favorites = favorites,
            visibleAll = visibleAll,
            hiddenCount = actualHiddenCount
        )
    }
}
