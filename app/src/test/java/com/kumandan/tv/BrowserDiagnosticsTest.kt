package com.kumandan.tv

import com.kumandan.tv.browser.BrowserDiagnostics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserDiagnosticsTest {

    @Test
    fun parsesRfc1123HttpDateAndComputesClockDriftSeconds() {
        val serverMs = BrowserDiagnostics.parseHttpDateMillis("Tue, 29 Dec 2026 22:00:00 GMT")
        assertNotNull(serverMs)
        assertNull(BrowserDiagnostics.parseHttpDateMillis(null))
        assertNull(BrowserDiagnostics.parseHttpDateMillis(""))
        assertNull(BrowserDiagnostics.parseHttpDateMillis("not-a-date"))

        val driftAhead = BrowserDiagnostics.computeClockDriftSeconds(
            serverEpochMs = serverMs!!,
            deviceEpochMs = serverMs + 185_000L
        )
        assertEquals(185L, driftAhead)

        val driftBehind = BrowserDiagnostics.computeClockDriftSeconds(
            serverEpochMs = serverMs,
            deviceEpochMs = serverMs - 12_000L
        )
        assertEquals(-12L, driftBehind)
    }

    @Test
    fun flagsDisabledCompatPackagesAnimatorZeroClockDriftAndDesktopUa() {
        val report = BrowserDiagnostics.buildReport(
            BrowserDiagnostics.Snapshot(
                webViewLabel = "Chrome/138 (com.android.chrome 138.0.7204.180)",
                chromiumMajor = 138,
                androidApi = 28,
                desktopUaEnabled = true,
                adBlockEnabled = true,
                animatorDurationScale = 0.0f,
                clockDriftSeconds = 240L,
                disabledCompatPackages = listOf(
                    "com.vewd.core.integration.dia",
                    "com.google.android.feedback"
                ),
                assistantDisabled = false
            )
        )
        assertTrue(report.hasActionableFixes)
        assertTrue(report.needsCompatRepair)
        assertTrue(report.summaryText.contains("Android 9 WebView limiti (Chrome/138)"))
        assertTrue(report.summaryText.contains("TV SAATİ KAYMIŞ"))
        assertTrue(report.summaryText.contains("2 adet Google/Web uyumluluk paketi uyutulmuş"))
        assertTrue(report.summaryText.contains("Animatör süresi 0.0x"))
        assertTrue(report.summaryText.contains("Masaüstü UA açık"))
        assertTrue(report.summaryText.contains("CGNAT"))
    }

    @Test
    fun reportsCleanStateWhenCompatAndClockAreHealthyOnAndroid9Chrome138() {
        val report = BrowserDiagnostics.buildReport(
            BrowserDiagnostics.Snapshot(
                webViewLabel = "Chrome/138 (com.android.chrome 138.0.7204.180)",
                chromiumMajor = 138,
                androidApi = 28,
                desktopUaEnabled = false,
                adBlockEnabled = true,
                animatorDurationScale = 0.5f,
                clockDriftSeconds = 3L,
                disabledCompatPackages = emptyList(),
                assistantDisabled = false
            )
        )
        assertFalse(report.hasActionableFixes)
        assertFalse(report.needsCompatRepair)
        assertTrue(report.summaryText.contains("TV saati doğru"))
        assertTrue(report.summaryText.contains("Google/Web uyumluluk paketlerinin tamamı aktif"))
        assertTrue(report.summaryText.contains("Animatör süresi: 0.5x"))
        assertTrue(report.summaryText.contains("Orijinal WebView"))
    }

    @Test
    fun flagsOutdatedWebViewBelow138OnAndroid9() {
        val report = BrowserDiagnostics.buildReport(
            BrowserDiagnostics.Snapshot(
                webViewLabel = "Chrome/91 (com.android.chrome 91.0.4472.120)",
                chromiumMajor = 91,
                androidApi = 28,
                desktopUaEnabled = false,
                adBlockEnabled = true,
                animatorDurationScale = 0.5f,
                clockDriftSeconds = 1L,
                disabledCompatPackages = emptyList(),
                assistantDisabled = true
            )
        )
        assertTrue(report.hasActionableFixes)
        assertFalse(report.needsCompatRepair)
        assertTrue(report.summaryText.contains("WebView eski (Chrome/91)"))
        assertTrue(report.summaryText.contains("katniss"))
    }

    @Test
    fun reportsEmbeddedGeckoViewCleanlyEvenWhenSystemWebViewIsOld() {
        val report = BrowserDiagnostics.buildReport(
            BrowserDiagnostics.Snapshot(
                webViewLabel = "Chrome/91 (com.android.chrome 91.0.4472.120)",
                chromiumMajor = 91,
                androidApi = 28,
                desktopUaEnabled = false,
                adBlockEnabled = true,
                animatorDurationScale = 0.5f,
                clockDriftSeconds = 2L,
                disabledCompatPackages = emptyList(),
                assistantDisabled = false,
                usingGeckoEngine = true,
                geckoVersion = "153.0"
            )
        )
        assertFalse(report.hasActionableFixes)
        assertFalse(report.needsCompatRepair)
        assertTrue(report.summaryText.contains("Firefox 153.0 (GeckoView ESR)"))
        assertTrue(report.summaryText.contains("Orijinal Firefox"))
        assertFalse(report.summaryText.contains("WebView eski"))
    }
}
