package com.kumandan.tv.browser

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.webkit.WebSettings
import android.webkit.WebView
import com.kumandan.tv.adb.SonyDebloatCatalog
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * Diagnoses why a TV browser (Kumandan or any other WebView browser on the same TV)
 * triggers frequent Cloudflare/Google robot verification challenges.
 *
 * Pure formatting/parsing helpers are Android-free for JVM unit testing.
 */
object BrowserDiagnostics {

    data class Snapshot(
        val webViewLabel: String,
        val chromiumMajor: Int?,
        val androidApi: Int,
        val desktopUaEnabled: Boolean,
        val adBlockEnabled: Boolean,
        val animatorDurationScale: Float?,
        val clockDriftSeconds: Long?,
        val disabledCompatPackages: List<String>,
        val assistantDisabled: Boolean,
        val usingGeckoEngine: Boolean = false,
        val geckoVersion: String? = null
    )

    data class Report(
        val hasActionableFixes: Boolean,
        val needsCompatRepair: Boolean,
        val summaryText: String
    )

    private val HTTP_DATE_PATTERNS = listOf(
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEEE, dd-MMM-yy HH:mm:ss zzz",
        "EEE MMM d HH:mm:ss yyyy"
    )

    fun parseHttpDateMillis(dateHeader: String?): Long? {
        if (dateHeader.isNullOrBlank()) return null
        val trimmed = dateHeader.trim()
        for (pattern in HTTP_DATE_PATTERNS) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                    isLenient = true
                }
                val parsed = fmt.parse(trimmed)
                if (parsed != null) return parsed.time
            } catch (_: Throwable) {
            }
        }
        return null
    }

    fun computeClockDriftSeconds(serverEpochMs: Long, deviceEpochMs: Long): Long {
        return (deviceEpochMs - serverEpochMs) / 1000L
    }

    fun buildReport(snapshot: Snapshot): Report {
        val findings = mutableListOf<String>()
        var needsCompatRepair = false
        var hasActionableFixes = false

        // 1. Browser Engine (Embedded GeckoView vs Android System WebView)
        if (snapshot.usingGeckoEngine) {
            val gVer = snapshot.geckoVersion?.takeIf { it.isNotBlank() } ?: "153"
            findings.add(
                "✅ Gömülü Tarayıcı Motoru: Firefox $gVer (GeckoView ESR). " +
                    "Android 9'un donmuş Chrome 138 sistem WebView'i yerine güncel Firefox motoru kullanılıyor."
            )
        } else {
            val major = snapshot.chromiumMajor
            when {
                major == null -> {
                    findings.add("⚠️ WebView sürümü okunamadı (${snapshot.webViewLabel}).")
                }
                snapshot.androidApi <= 28 && major < 138 -> {
                    hasActionableFixes = true
                    findings.add(
                        "⚠️ WebView eski (Chrome/$major): Android 9'da son desteklenen sürüm Chrome 138'dir. " +
                            "Gömülü Firefox (GeckoView) motoruna geçmeniz önerilir."
                    )
                }
                snapshot.androidApi <= 28 && major == 138 -> {
                    findings.add(
                        "ℹ️ Android 9 WebView limiti (Chrome/138): Google, Ağustos 2025'te Android 9 için Chrome/WebView güncellemelerini 138'de durdurdu. " +
                            "Daha güncel motor için 'Tarayıcı Motoru → Firefox (GeckoView)' seçebilirsiniz."
                    )
                }
                major < 120 -> {
                    hasActionableFixes = true
                    findings.add("⚠️ WebView sürümü eski (Chrome/$major). Play Store'dan güncelleyin veya GeckoView'e geçin.")
                }
                else -> {
                    findings.add("✅ WebView motoru: ${snapshot.webViewLabel}")
                }
            }
        }

        // 2. Clock drift check
        val drift = snapshot.clockDriftSeconds
        if (drift != null) {
            if (abs(drift) > 90L) {
                hasActionableFixes = true
                findings.add(
                    "⚠️ TV SAATİ KAYMIŞ (${drift} sn fark)! Saat kayması TLS ve Cloudflare doğrulamalarını tüm tarayıcılarda sürekli tetikler. " +
                        "TV Ayarlar → Tarih ve Saat → Otomatik tarih ve saat = AÇIK yapın."
                )
            } else {
                findings.add("✅ TV saati doğru (fark: ${drift} sn).")
            }
        } else {
            findings.add("ℹ️ Ağ saati karşılaştırılamadı (çevrimdışı veya zaman aşımı).")
        }

        // 3. Disabled web/Google compat packages
        if (snapshot.disabledCompatPackages.isNotEmpty()) {
            hasActionableFixes = true
            needsCompatRepair = true
            val preview = snapshot.disabledCompatPackages.take(4).joinToString(", ") {
                it.substringAfterLast('.')
            }
            val extra = if (snapshot.disabledCompatPackages.size > 4) " +${snapshot.disabledCompatPackages.size - 4}" else ""
            findings.add(
                "⚠️ ${snapshot.disabledCompatPackages.size} adet Google/Web uyumluluk paketi uyutulmuş ($preview$extra). " +
                    "Sony çöplerini bozmadan sadece bunları 'Tarayıcı & Google Uyumunu Onar' ile geri açabilirsiniz."
            )
        } else {
            findings.add("✅ Google/Web uyumluluk paketlerinin tamamı aktif.")
        }

        // 4. animator_duration_scale == 0.0
        val animScale = snapshot.animatorDurationScale
        if (animScale != null && animScale == 0f) {
            hasActionableFixes = true
            needsCompatRepair = true
            findings.add(
                "⚠️ Animatör süresi 0.0x: Tarayıcılar sitelere 'prefers-reduced-motion' sinyali gönderir ve bazı doğrulama çarkları takılabilir. " +
                    "'Tarayıcı & Google Uyumunu Onar' bunu otomatik 0.5x yapar."
            )
        } else if (animScale != null) {
            findings.add("✅ Animatör süresi: ${animScale}x (web uyumlu).")
        }

        // 5. Desktop UA check
        if (snapshot.usingGeckoEngine) {
            if (snapshot.desktopUaEnabled) {
                findings.add("ℹ️ Tarayıcı kimliği: Masaüstü Firefox (yerel GeckoView masaüstü modu).")
            } else {
                findings.add("✅ Tarayıcı kimliği: Orijinal Firefox (Önerilen).")
            }
        } else if (snapshot.desktopUaEnabled) {
            hasActionableFixes = true
            findings.add("⚠️ Masaüstü UA açık: Cloudflare doğrulama döngüsüne yol açabilir; 'Orijinal WebView' önerilir.")
        } else {
            findings.add("✅ Tarayıcı kimliği: Orijinal WebView (Önerilen).")
        }

        if (snapshot.assistantDisabled) {
            findings.add("ℹ️ Google Asistan (katniss) uyutulmuş — sesli arama/mikrofon gerekmiyorsa sorun değil.")
        }

        // 6. ISP / CGNAT practical check
        findings.add(
            "\n💡 Aynı anda başka tarayıcıda da robot çıkıyorsa:\n" +
                "1) Yukarıdaki ⚠️ maddelerini düzeltin.\n" +
                "2) Ev internetiniz (CGNAT ortak IP) Cloudflare/Google tarafından işaretlenmiş olabilir: " +
                "Telefonunuzda aynı siteyi Wi-Fi ile açıp sonra mobil veriyle karşılaştırın. " +
                "Wi-Fi'de çıkıp mobil veride çıkmıyorsa modemi 15 sn kapatıp açarak yeni IP almak sorunu anında çözer."
        )

        return Report(
            hasActionableFixes = hasActionableFixes,
            needsCompatRepair = needsCompatRepair,
            summaryText = findings.joinToString("\n\n")
        )
    }

    /**
     * Collects live device diagnostics on a background thread (makes 1 lightweight HEAD call for clock check).
     */
    fun collectLive(
        context: Context,
        desktopUaEnabled: Boolean,
        adBlockEnabled: Boolean,
        usingGeckoEngine: Boolean = false,
        geckoVersion: String? = null
    ): Report {
        val defaultUa = try {
            WebSettings.getDefaultUserAgent(context).orEmpty()
        } catch (_: Throwable) {
            ""
        }
        val wvPkg = try {
            WebView.getCurrentWebViewPackage()
        } catch (_: Throwable) {
            null
        }
        val major = BrowserIdentity.extractChromiumMajorVersion(defaultUa)
            ?: wvPkg?.versionName?.substringBefore('.')?.toIntOrNull()
        val label = if (wvPkg != null) {
            "Chrome/${major ?: "?"} (${wvPkg.packageName} ${wvPkg.versionName ?: "?"})"
        } else {
            "Chrome/${major ?: "?"}"
        }

        val animScale = try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f)
        } catch (_: Throwable) {
            null
        }

        val pm = context.packageManager
        val compatCheckList = (SonyDebloatCatalog.WEB_AND_GOOGLE_COMPAT_ENTRIES.map { it.packageName } + listOf(
            "com.android.chrome",
            "com.google.android.webview",
            "com.android.webview",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.google.android.ext.services",
            "com.android.certinstaller",
            "com.android.keychain",
            "com.android.captiveportallogin"
        )).distinct()
        val disabledCompat = compatCheckList.filter { isPackageDisabledOnDevice(pm, it) }

        val assistantDisabled = isPackageDisabledOnDevice(pm, "com.google.android.katniss")
        val driftSec = probeNetworkClockDriftSeconds()

        return buildReport(
            Snapshot(
                webViewLabel = label,
                chromiumMajor = major,
                androidApi = android.os.Build.VERSION.SDK_INT,
                desktopUaEnabled = desktopUaEnabled,
                adBlockEnabled = adBlockEnabled,
                animatorDurationScale = animScale,
                clockDriftSeconds = driftSec,
                disabledCompatPackages = disabledCompat,
                assistantDisabled = assistantDisabled,
                usingGeckoEngine = usingGeckoEngine,
                geckoVersion = geckoVersion
            )
        )
    }

    private fun isPackageDisabledOnDevice(pm: PackageManager, pkg: String): Boolean {
        return try {
            val state = pm.getApplicationEnabledSetting(pkg)
            state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER ||
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED
        } catch (_: Throwable) {
            false
        }
    }

    private fun probeNetworkClockDriftSeconds(): Long? {
        val urls = listOf("https://www.google.com/generate_204", "https://1.1.1.1")
        for (u in urls) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(u).openConnection() as HttpURLConnection).apply {
                    requestMethod = "HEAD"
                    connectTimeout = 3500
                    readTimeout = 3500
                    instanceFollowRedirects = false
                }
                conn.connect()
                val dateHdr = conn.getHeaderField("Date")
                val serverMs = parseHttpDateMillis(dateHdr)
                if (serverMs != null) {
                    return computeClockDriftSeconds(serverMs, System.currentTimeMillis())
                }
            } catch (_: Throwable) {
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Throwable) {
                }
            }
        }
        return null
    }
}
