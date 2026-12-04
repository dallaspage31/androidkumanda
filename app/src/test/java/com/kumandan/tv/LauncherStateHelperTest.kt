package com.kumandan.tv

import com.kumandan.tv.core.AppEntry
import com.kumandan.tv.core.LauncherStateHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherStateHelperTest {

    private val sampleApps = listOf(
        AppEntry("com.google.android.youtube.tv", "YouTube"),
        AppEntry("com.netflix.ninja", "Netflix"),
        AppEntry("com.example.calc", "Calculator"),
        AppEntry("com.sony.dtv.bloat", "Sony Bloat")
    )

    @Test
    fun gridKeyChangesOnlyWhenLauncherLayoutInputsChange() {
        val pkgs = sampleApps.map { it.packageName }
        val keyBefore = LauncherStateHelper.computeGridKey(
            appPackages = pkgs,
            pinnedPackages = listOf("com.netflix.ninja"),
            hiddenPackages = listOf("com.sony.dtv.bloat"),
            showHidden = false
        )
        val keySame = LauncherStateHelper.computeGridKey(
            appPackages = pkgs,
            pinnedPackages = listOf("com.netflix.ninja"),
            hiddenPackages = listOf("com.sony.dtv.bloat"),
            showHidden = false
        )
        assertEquals(keyBefore, keySame)

        val keyAfterPinChange = LauncherStateHelper.computeGridKey(
            appPackages = pkgs,
            pinnedPackages = listOf("com.netflix.ninja", "com.example.calc"),
            hiddenPackages = listOf("com.sony.dtv.bloat"),
            showHidden = false
        )
        assertNotEquals(keyBefore, keyAfterPinChange)
    }

    @Test
    fun computesAutoMediaAndExplicitPinsAndHiddenFiltering() {
        val autoRes = LauncherStateHelper.computeSections(
            apps = sampleApps,
            pinnedPackages = emptyList(),
            hiddenPackages = listOf("com.sony.dtv.bloat"),
            showHidden = false
        )
        assertEquals(2, autoRes.favorites.size)
        assertTrue(autoRes.favorites.any { it.packageName == "com.google.android.youtube.tv" })
        assertTrue(autoRes.favorites.any { it.packageName == "com.netflix.ninja" })
        assertEquals(3, autoRes.visibleAll.size)
        assertEquals(1, autoRes.hiddenCount)

        val pinnedRes = LauncherStateHelper.computeSections(
            apps = sampleApps,
            pinnedPackages = listOf("com.example.calc"),
            hiddenPackages = listOf("com.sony.dtv.bloat"),
            showHidden = true
        )
        assertEquals(1, pinnedRes.favorites.size)
        assertEquals("com.example.calc", pinnedRes.favorites[0].packageName)
        assertTrue(pinnedRes.favorites[0].isPinned)
        assertEquals(4, pinnedRes.visibleAll.size)
        assertTrue(pinnedRes.visibleAll.first { it.packageName == "com.sony.dtv.bloat" }.isHidden)
    }

    @Test
    fun preservesExplicitPinnedPackagesOrder() {
        val orderedPins = listOf(
            "com.example.calc",
            "com.netflix.ninja",
            "com.google.android.youtube.tv"
        )
        val res = LauncherStateHelper.computeSections(
            apps = sampleApps,
            pinnedPackages = orderedPins,
            hiddenPackages = emptyList(),
            showHidden = false
        )
        assertEquals(orderedPins, res.favorites.map { it.packageName })
    }
}
