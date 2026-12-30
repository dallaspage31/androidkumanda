package com.kumandan.tv.network

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.kumandan.tv.BuildConfig
import com.kumandan.tv.core.EventLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object OtaUpdater {
    data class OtaResult(
        val success: Boolean,
        val message: String,
        val apkFile: File? = null
    )

    fun updatesDir(context: Context): File {
        return File(context.cacheDir, "updates").apply { mkdirs() }
    }

    fun targetApkFile(context: Context): File {
        return File(updatesDir(context), "kumandan-update.apk")
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun parseVersionParts(version: String?): List<Int> {
        if (version.isNullOrBlank()) return emptyList()
        val cleaned = version.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        return cleaned.split('.').mapNotNull { part ->
            part.trim().toIntOrNull()
        }
    }

    fun compareVersions(v1: String?, v2: String?): Int {
        val p1 = parseVersionParts(v1)
        val p2 = parseVersionParts(v2)
        if (p1.isEmpty() && p2.isEmpty()) return 0
        val maxLen = maxOf(p1.size, p2.size)
        for (i in 0 until maxLen) {
            val a = p1.getOrElse(i) { 0 }
            val b = p2.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    fun isRemoteNewer(remoteVersion: String?, currentVersion: String = BuildConfig.VERSION_NAME): Boolean {
        val parts = parseVersionParts(remoteVersion)
        if (parts.isEmpty()) return true
        return compareVersions(remoteVersion, currentVersion) > 0
    }

    fun triggerInstall(context: Context, apkFile: File, logger: EventLogger): OtaResult {
        if (!apkFile.exists() || apkFile.length() < 4) {
            return OtaResult(false, "APK dosyası bulunamadı veya bozuk.")
        }
        if (!hasZipHeader(apkFile)) {
            return OtaResult(false, "Dosya geçerli bir APK (ZIP) değil.")
        }
        if (!canInstallPackages(context)) {
            logger.log("OTA", "Bilinmeyen kaynaklardan kurulum izni eksik.")
            return OtaResult(
                false,
                "Kurulum izni yok! 'Durum & Kurulum -> 2. Uygulama Yükleme İzni Aç' butonundan izin verin."
            )
        }
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            logger.log("OTA", "Sistem paket yükleyicisi açıldı (${apkFile.length()} bayt).")
            OtaResult(true, "TV ekranında kurulum onayı açıldı.", apkFile)
        } catch (t: Throwable) {
            logger.log("OTA", "Kurulum başlatılamadı: ${t.message}")
            OtaResult(false, "Kurulum başlatılamadı: ${t.message}")
        }
    }

    suspend fun checkAndDownload(
        context: Context,
        rawUrl: String,
        logger: EventLogger,
        forceInstall: Boolean = false
    ): OtaResult = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return@withContext OtaResult(false, "Lütfen geçerli bir APK veya GitHub Releases URL'si girin.")
        }
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return@withContext OtaResult(false, "URL http:// veya https:// ile başlamalıdır.")
        }

        try {
            var downloadUrl = trimmed
            var remoteTag: String? = null

            if (trimmed.contains("api.github.com/") || trimmed.endsWith(".json")) {
                logger.log("OTA", "Sürüm bilgisi kontrol ediliyor: $trimmed")
                val jsonStr = fetchText(trimmed)
                val obj = JSONObject(jsonStr)
                remoteTag = obj.optString("tag_name", obj.optString("version", "")).ifBlank { null }

                if (!forceInstall && remoteTag != null && !isRemoteNewer(remoteTag, BuildConfig.VERSION_NAME)) {
                    logger.log("OTA", "Zaten güncel: mevcut v${BuildConfig.VERSION_NAME}, uzak $remoteTag")
                    return@withContext OtaResult(
                        true,
                        "✅ Zaten en güncel sürümdesiniz (Mevcut: v${BuildConfig.VERSION_NAME}, Sunucu: $remoteTag)."
                    )
                }

                if (obj.has("apk_url")) {
                    downloadUrl = obj.getString("apk_url")
                } else if (obj.has("assets")) {
                    val assets = obj.getJSONArray("assets")
                    var foundUrl: String? = null
                    var fallbackUrl: String? = null
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            val dl = asset.optString("browser_download_url", "").ifBlank { null }
                            if (dl != null) {
                                if (name.startsWith("Kumandan-", ignoreCase = true)) {
                                    foundUrl = dl
                                    break
                                } else if (fallbackUrl == null) {
                                    fallbackUrl = dl
                                }
                            }
                        }
                    }
                    foundUrl = foundUrl ?: fallbackUrl
                    if (foundUrl == null) {
                        return@withContext OtaResult(
                            false,
                            "Sürüm (${remoteTag ?: "?"}) içinde .apk dosyası bulunamadı."
                        )
                    }
                    downloadUrl = foundUrl
                }
            }

            val dest = targetApkFile(context)
            logger.log("OTA", "APK indiriliyor: $downloadUrl")
            downloadFile(downloadUrl, dest)

            if (!hasZipHeader(dest)) {
                dest.delete()
                return@withContext OtaResult(false, "İndirilen dosya geçerli bir APK değil.")
            }

            val installRes = triggerInstall(context, dest, logger)
            if (installRes.success) {
                val tagInfo = if (remoteTag != null) " ($remoteTag, mevcut v${BuildConfig.VERSION_NAME})" else ""
                OtaResult(true, "APK indirildi$tagInfo ve kurulum başlatıldı.", dest)
            } else {
                installRes
            }
        } catch (t: Throwable) {
            logger.log("OTA", "OTA hatası: ${t.message}")
            OtaResult(false, "Güncelleme hatası: ${t.message}")
        }
    }

    private fun fetchText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json, application/json")
            setRequestProperty("User-Agent", "Kumandan-TV/${BuildConfig.VERSION_NAME}")
        }
        try {
            val code = conn.responseCode
            if (code == 404) {
                throw IllegalStateException("GitHub Release bulunamadı (HTTP 404). Depoda henüz yayınlanmış bir Release yok.")
            }
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFile(urlStr: String, dest: File) {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 120_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Kumandan-TV/${BuildConfig.VERSION_NAME}")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("İndirme hatası HTTP $code")
            }
            dest.parentFile?.mkdirs()
            conn.inputStream.use { input ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    fun hasZipHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 4) return false
        return try {
            file.inputStream().use { ins ->
                val header = ByteArray(4)
                val read = ins.read(header)
                read == 4 &&
                    header[0] == 0x50.toByte() &&
                    header[1] == 0x4B.toByte() &&
                    header[2] == 0x03.toByte() &&
                    header[3] == 0x04.toByte()
            }
        } catch (_: Throwable) {
            false
        }
    }
}
