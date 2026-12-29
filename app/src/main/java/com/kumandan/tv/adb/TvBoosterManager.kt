package com.kumandan.tv.adb

import android.app.ActivityManager
import android.content.Context
import com.kumandan.tv.core.AppConfig
import com.kumandan.tv.core.ConfigRepository
import com.kumandan.tv.core.EventLogger
import com.kumandan.tv.network.LanWebServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class TvBoosterManager(
    private val context: Context,
    private val configRepository: ConfigRepository,
    private val logger: EventLogger
) {
    data class DebloatSummary(
        val disabledNowCount: Int,
        val alreadyDisabledCount: Int,
        val failedCount: Int,
        val beforeFreeMb: Int,
        val afterFreeMb: Int,
        val totalRamMb: Int,
        val reportText: String
    )

    private val cryptoDir: File = File(context.filesDir, "adb_keys")

    fun hasKeyPair(): Boolean = File(cryptoDir, "adb_key.pk8").exists()

    fun readRamMb(): Pair<Int, Int> {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return 0 to 0
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val freeMb = (mi.availMem / (1024L * 1024L)).toInt()
            val totalMb = (mi.totalMem / (1024L * 1024L)).toInt()
            freeMb to totalMb
        } catch (_: Throwable) {
            0 to 0
        }
    }

    private fun candidateHosts(): List<String> {
        return listOfNotNull("127.0.0.1", LanWebServer.getLocalIpAddress()).distinct()
    }

    suspend fun testAndPairLocalAdb(
        onWaitingForAuth: () -> Unit,
        onProgress: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        onProgress("127.0.0.1:5555 yerel ADB bağlantısı kuruluyor...")
        val crypto = AdbCrypto.loadOrCreate(cryptoDir)
        LocalAdbClient.runSession(
            hosts = candidateHosts(),
            port = 5555,
            crypto = crypto,
            onWaitingForTvAuthPrompt = onWaitingForAuth
        ) { session ->
            val model = session.exec("getprop ro.product.model").trim()
            val ver = session.exec("getprop ro.build.version.release").trim()
            val buildId = session.exec("getprop ro.build.display.id").trim()

            onProgress("Erişilebilirlik ve sesli klavye yetkileri veriliyor...")
            session.exec("pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS")
            session.exec("pm grant ${context.packageName} android.permission.READ_EXTERNAL_STORAGE")
            session.exec("pm grant ${context.packageName} android.permission.RECORD_AUDIO")
            session.exec("ime enable ${context.packageName}/.keyboard.KumandanKeyboardService")
            val healed = AccessibilitySelfHealer.ensureEnabledIfPermitted(context)

            val disabledOut = session.exec("pm list packages -d")
            val disabledCount = parsePackageList(disabledOut).size

            logger.log("SYS", "Yerel ADB eşleşti ($model / Android $ver). Otomatik Erişilebilirlik=${if (healed) "Açık" else "Bekleniyor"}")
            buildString {
                append("✅ TV Yerel ADB Bağlandı!\n")
                append("Model: $model (Android $ver · $buildId)\n")
                append("Oto-Erişilebilirlik Yetkisi: ${if (healed) "✅ Aktif" else "⚠️ Verilemedi"}\n")
                append("Kumandan Sesli Klavye: ✅ Aktifleştirildi\n")
                append("Şu an dondurulmuş paket sayısı: $disabledCount")
            }
        }
    }

    suspend fun runSafeSonyDebloat(
        onWaitingForAuth: () -> Unit,
        onProgress: (String) -> Unit
    ): Result<DebloatSummary> = withContext(Dispatchers.IO) {
        val (beforeFree, totalRam) = readRamMb()
        onProgress("TV'ye bağlanılıyor (Boş RAM: $beforeFree / $totalRam MB)...")
        val crypto = AdbCrypto.loadOrCreate(cryptoDir)

        LocalAdbClient.runSession(
            hosts = candidateHosts(),
            port = 5555,
            crypto = crypto,
            onWaitingForTvAuthPrompt = onWaitingForAuth
        ) { session ->
            onProgress("Kurulu paket listesi taranıyor...")
            val installedAll = parsePackageList(session.exec("pm list packages"))
            val alreadyDisabled = parsePackageList(session.exec("pm list packages -d"))

            var disabledNow = 0
            var skippedAlready = 0
            var failed = 0
            val logLines = mutableListOf<String>()

            val targets = SonyDebloatCatalog.SAFE_DEBLOAT_ENTRIES.filter {
                it.packageName in installedAll && SonyDebloatCatalog.isSafeToDisable(it.packageName)
            }

            for (entry in targets) {
                if (entry.packageName in alreadyDisabled) {
                    skippedAlready++
                    continue
                }
                onProgress("Uyutuluyor: ${entry.label}...")
                var out = session.exec("pm disable-user --user 0 ${entry.packageName}").trim()
                if (!out.contains("disabled", ignoreCase = true) && !out.contains("new state", ignoreCase = true)) {
                    out = session.exec("pm uninstall -k --user 0 ${entry.packageName}").trim()
                }
                if (out.contains("disabled", ignoreCase = true) ||
                    out.contains("Success", ignoreCase = true) ||
                    out.contains("new state", ignoreCase = true)
                ) {
                    disabledNow++
                    logLines.add("✓ ${entry.label} (${entry.packageName})")
                } else {
                    failed++
                    logLines.add("✗ ${entry.packageName}: ${out.ifBlank { "reddedildi" }}")
                }
            }

            onProgress("Animasyonlar hızlandırılıyor ve önbellekler sıkıştırılıyor...")
            session.exec(
                "settings put global window_animation_scale 0.0; " +
                    "settings put global transition_animation_scale 0.0; " +
                    "settings put global animator_duration_scale 0.5"
            )
            session.exec("pm trim-caches 4G")
            session.exec("pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS")
            AccessibilitySelfHealer.ensureEnabledIfPermitted(context)

            val (afterFree, _) = readRamMb()
            logger.log(
                "SYS",
                "Sony Safe Debloat tamamlandı: $disabledNow uyutuldu, $skippedAlready zaten kapalı, boş RAM $beforeFree->$afterFree MB"
            )

            val report = buildString {
                append("🚀 Hızlandırma Tamamlandı!\n")
                append("Yeni uyutulan çöp paket: $disabledNow · Önceden kapalı: $skippedAlready · Atlanan: $failed\n")
                append("Boş RAM: $beforeFree MB → $afterFree MB (Toplam $totalRam MB)\n")
                append("HDMI / Tuner / Ayarlar / WebView korundu.\n")
                if (logLines.isNotEmpty()) {
                    append("\nİşlenen paketler:\n")
                    append(logLines.take(16).joinToString("\n"))
                    if (logLines.size > 16) append("\n... +${logLines.size - 16} paket daha")
                }
            }
            DebloatSummary(
                disabledNowCount = disabledNow,
                alreadyDisabledCount = skippedAlready,
                failedCount = failed,
                beforeFreeMb = beforeFree,
                afterFreeMb = afterFree,
                totalRamMb = totalRam,
                reportText = report
            )
        }
    }

    suspend fun restoreAllDebloatedPackages(
        onWaitingForAuth: () -> Unit,
        onProgress: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        onProgress("Uyutulan tüm sistem/uygulama paketleri geri açılıyor...")
        val crypto = AdbCrypto.loadOrCreate(cryptoDir)
        LocalAdbClient.runSession(
            hosts = candidateHosts(),
            port = 5555,
            crypto = crypto,
            onWaitingForTvAuthPrompt = onWaitingForAuth
        ) { session ->
            val targets = SonyDebloatCatalog.allKnownRestorablePackages(AppConfig.STOCK_LAUNCHER_PACKAGES)
            var restored = 0
            for (pkg in targets) {
                val out = session.exec("cmd package install-existing $pkg 2>/dev/null; pm enable $pkg").trim()
                if (out.contains("enabled", ignoreCase = true) || out.contains("installed", ignoreCase = true)) {
                    restored++
                }
            }
            session.exec(
                "settings put global window_animation_scale 1.0; " +
                    "settings put global transition_animation_scale 1.0; " +
                    "settings put global animator_duration_scale 1.0"
            )
            logger.log("SYS", "Geri yükleme tamamlandı: $restored paket aktifleştirildi.")
            "♻️ Tüm uyutulan paketler geri açıldı ($restored paket yanıt verdi) ve animasyonlar normale döndü."
        }
    }

    suspend fun setStockLauncherFrozen(
        freeze: Boolean,
        onWaitingForAuth: () -> Unit,
        onProgress: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        if (freeze) {
            configRepository.updateConfig { it.copy(launcherTakeoverEnabled = true) }
        }
        onProgress(if (freeze) "Stok Google TV Launcher donduruluyor..." else "Stok Google TV Launcher geri açılıyor...")
        val crypto = AdbCrypto.loadOrCreate(cryptoDir)
        LocalAdbClient.runSession(
            hosts = candidateHosts(),
            port = 5555,
            crypto = crypto,
            onWaitingForTvAuthPrompt = onWaitingForAuth
        ) { session ->
            val installed = parsePackageList(session.exec("pm list packages"))
            var count = 0
            for (pkg in AppConfig.STOCK_LAUNCHER_PACKAGES) {
                if (!SonyDebloatCatalog.isSafeToDisable(pkg)) continue
                if (freeze && pkg !in installed) continue
                val cmd = if (freeze) {
                    "pm disable-user --user 0 $pkg"
                } else {
                    "cmd package install-existing $pkg 2>/dev/null; pm enable $pkg"
                }
                val out = session.exec(cmd).trim()
                if (out.isNotEmpty()) count++
            }
            logger.log("SYS", "Stok launcher dondurma=$freeze ($count paket)")
            if (freeze) {
                "🏠 Stok Google Launcher donduruldu! Artık Home tuşu sıfır gecikmeyle Kumandan'ı açacak."
            } else {
                "🏠 Stok Google Launcher geri açıldı."
            }
        }
    }

    suspend fun setPackagesFrozen(
        packages: List<String>,
        freeze: Boolean,
        onWaitingForAuth: () -> Unit,
        onProgress: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val safeList = packages.filter { SonyDebloatCatalog.isSafeToDisable(it) }
        if (safeList.isEmpty()) {
            return@withContext Result.success("İşlenecek güvenli paket seçilmedi.")
        }
        onProgress("Seçili ${safeList.size} paket işleniyor...")
        val crypto = AdbCrypto.loadOrCreate(cryptoDir)
        LocalAdbClient.runSession(
            hosts = candidateHosts(),
            port = 5555,
            crypto = crypto,
            onWaitingForTvAuthPrompt = onWaitingForAuth
        ) { session ->
            val results = mutableListOf<String>()
            for (pkg in safeList) {
                val out = if (freeze) {
                    session.exec("pm disable-user --user 0 $pkg").trim()
                } else {
                    session.exec("cmd package install-existing $pkg 2>/dev/null; pm enable $pkg").trim()
                }
                results.add("$pkg -> ${out.ifBlank { "ok" }}")
            }
            logger.log("SYS", "Özel paket dondurma=$freeze: ${safeList.joinToString()}")
            (if (freeze) "✅ Seçilen paketler uyutuldu:\n" else "♻️ Seçilen paketler geri açıldı:\n") +
                results.joinToString("\n")
        }
    }

    suspend fun repairWebAndGoogleCompat(
        onWaitingForAuth: () -> Unit,
        onProgress: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        onProgress("Tarayıcı, WebView ve Google uyumluluk paketleri kontrol ediliyor...")
        val crypto = AdbCrypto.loadOrCreate(cryptoDir)
        LocalAdbClient.runSession(
            hosts = candidateHosts(),
            port = 5555,
            crypto = crypto,
            onWaitingForTvAuthPrompt = onWaitingForAuth
        ) { session ->
            val disabledBefore = parsePackageList(session.exec("pm list packages -d"))
            val compatPackages = SonyDebloatCatalog.WEB_AND_GOOGLE_COMPAT_ENTRIES.map { it.packageName }
            val coreWebGooglePackages = listOf(
                "com.android.chrome",
                "com.google.android.webview",
                "com.android.webview",
                "com.google.android.gms",
                "com.google.android.gsf",
                "com.google.android.ext.services",
                "com.android.certinstaller",
                "com.android.keychain",
                "com.android.captiveportallogin"
            )
            val targets = (compatPackages + coreWebGooglePackages).distinct()
            val restoredList = mutableListOf<String>()
            var alreadyActive = 0

            for (pkg in targets) {
                val wasDisabled = pkg in disabledBefore
                // Also run install-existing on compatPackages in case an older run used pm uninstall -k --user 0
                if (!wasDisabled && pkg !in compatPackages) {
                    alreadyActive++
                    continue
                }
                onProgress("Kontrol ediliyor: ${SonyDebloatCatalog.friendlyLabelFor(pkg)}...")
                val out = session.exec("cmd package install-existing $pkg 2>/dev/null; pm enable $pkg").trim()
                if (wasDisabled &&
                    (out.contains("enabled", ignoreCase = true) || out.contains("installed", ignoreCase = true))
                ) {
                    restoredList.add("✓ ${SonyDebloatCatalog.friendlyLabelFor(pkg)}")
                } else if (out.contains("installed for user", ignoreCase = true)) {
                    restoredList.add("✓ ${SonyDebloatCatalog.friendlyLabelFor(pkg)}")
                } else {
                    alreadyActive++
                }
            }

            onProgress("Animatör ölçeği web uyumlu (0.5x) olarak ayarlanıyor...")
            session.exec("settings put global animator_duration_scale 0.5")

            logger.log(
                "SYS",
                "Tarayıcı & Google uyumu onarıldı: ${restoredList.size} paket geri açıldı, animator_duration_scale=0.5"
            )

            buildString {
                append("🔧 Tarayıcı & Google Uyumu Onarıldı!\n")
                append("Geri açılan paket sayısı: ${restoredList.size} · Zaten aktif/sistemde yok: $alreadyActive\n")
                append("Animatör süresi: 0.5x (Cloudflare/web çarkları için uyumlu)\n")
                append("Uyutulan Sony çöpleri (Samba, Demo, Promosyonlar vb.) kapalı kalmaya devam ediyor.\n")
                if (restoredList.isNotEmpty()) {
                    append("\nGeri açılan paketler:\n")
                    append(restoredList.joinToString("\n"))
                    append("\n")
                }
                append("\n💡 Öneri: TV Ayarlar → Tarih ve Saat → 'Otomatik tarih ve saat' AÇIK olsun; ")
                append("Play Store'da 'Google Chrome' güncellemesi varsa yükleyin.")
            }
        }
    }

    suspend fun reEnableRawPackages(
        packages: List<String>,
        onWaitingForAuth: () -> Unit,
        onProgress: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val validList = packages
            .map { it.trim() }
            .filter { SAFE_PKG_REGEX.matches(it) }
            .distinct()
        if (validList.isEmpty()) {
            return@withContext Result.success("Geri açılacak paket seçilmedi.")
        }
        onProgress("Seçili ${validList.size} paket geri açılıyor...")
        val crypto = AdbCrypto.loadOrCreate(cryptoDir)
        LocalAdbClient.runSession(
            hosts = candidateHosts(),
            port = 5555,
            crypto = crypto,
            onWaitingForTvAuthPrompt = onWaitingForAuth
        ) { session ->
            val results = mutableListOf<String>()
            for (pkg in validList) {
                onProgress("Açılıyor: $pkg...")
                val out = session.exec("cmd package install-existing $pkg 2>/dev/null; pm enable $pkg").trim()
                results.add("✓ $pkg -> ${out.lineSequence().lastOrNull()?.ifBlank { "ok" } ?: "ok"}")
            }
            logger.log("SYS", "Manuel paket geri açma: ${validList.joinToString()}")
            "♻️ Seçilen paketler geri açıldı (${validList.size}):\n" + results.joinToString("\n")
        }
    }

    suspend fun getDisabledPackagesSet(
        onWaitingForAuth: () -> Unit
    ): Result<Set<String>> = withContext(Dispatchers.IO) {
        val crypto = AdbCrypto.loadOrCreate(cryptoDir)
        LocalAdbClient.runSession(
            hosts = candidateHosts(),
            port = 5555,
            crypto = crypto,
            onWaitingForTvAuthPrompt = onWaitingForAuth
        ) { session ->
            parsePackageList(session.exec("pm list packages -d"))
        }
    }

    companion object {
        private val SAFE_PKG_REGEX = Regex("^[a-zA-Z0-9._-]+$")

        fun parsePackageList(rawOutput: String): Set<String> {
            return rawOutput.lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("package:") }
                .map { it.removePrefix("package:").trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        }
    }
}
