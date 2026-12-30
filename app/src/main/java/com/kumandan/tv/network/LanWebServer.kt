package com.kumandan.tv.network

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.kumandan.tv.BuildConfig
import com.kumandan.tv.core.AppConfig
import com.kumandan.tv.core.ButtonActionType
import com.kumandan.tv.core.ButtonRule
import com.kumandan.tv.core.ConfigRepository
import com.kumandan.tv.core.EventLogger
import com.kumandan.tv.core.KeyLearner
import com.kumandan.tv.core.WebBookmark
import com.kumandan.tv.service.ServiceBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.UUID

interface WebBackend {
    fun isPinValid(pinHeader: String?): Boolean
    fun statusJson(): JSONObject
    fun appsJson(): JSONObject
    fun logsJson(): JSONObject
    fun clearLogs()
    fun resetAll(): JSONObject
    fun updateConfig(body: JSONObject): JSONObject
    fun upsertRule(body: JSONObject): JSONObject
    fun deleteRule(ruleId: String): Boolean
    fun bookmarksJson(): JSONObject
    fun upsertBookmark(body: JSONObject): JSONObject
    fun deleteBookmark(id: String): Boolean
    fun openBrowserOnTv(url: String?): JSONObject
    fun sendBrowserInput(text: String, submit: Boolean): JSONObject
    fun exportBackupJson(): JSONObject
    fun importBackupJson(body: JSONObject): JSONObject
    fun installUploadedApk(file: File): Pair<Boolean, String>
    suspend fun triggerOta(url: String, forceInstall: Boolean = false): Pair<Boolean, String>
}

class AndroidWebBackend(
    private val context: Context,
    private val configRepository: ConfigRepository,
    private val logger: EventLogger
) : WebBackend {

    @Volatile
    private var cachedAppsArr: JSONArray? = null

    override fun isPinValid(pinHeader: String?): Boolean {
        val cfg = configRepository.currentConfig()
        if (!cfg.webPinEnabled || cfg.webPinCode.isBlank()) return true
        return pinHeader?.trim() == cfg.webPinCode
    }

    override fun statusJson(): JSONObject {
        val cfg = configRepository.currentConfig()
        val cfgJson = JSONObject().apply {
            put("watchdogEnabled", cfg.watchdogEnabled)
            put("alwaysBlockLiveTv", cfg.alwaysBlockLiveTv)
            put("launcherTakeoverEnabled", cfg.launcherTakeoverEnabled)
            put("adBlockEnabled", cfg.adBlockEnabled)
            put("strictRedirectGuard", cfg.strictRedirectGuard)
            put("desktopUserAgent", cfg.desktopUserAgent)
            put("browserZoomPercent", cfg.browserZoomPercent)
            put("cursorSpeedMode", cfg.cursorSpeedMode)
            put("browserNavMode", cfg.browserNavMode)
            put("webPinEnabled", cfg.webPinEnabled)
            put("otaUrl", cfg.otaUrl)
        }

        val recentArr = JSONArray()
        for (k in ServiceBridge.recentDetectedKeys.value) {
            recentArr.put(
                JSONObject().apply {
                    put("keyCode", k.keyCode)
                    put("scanCode", k.scanCode)
                    put("keyName", k.keyName)
                    put("friendlyLabel", k.friendlyLabel)
                    put("timestamp", k.timestamp)
                }
            )
        }

        val presetsArr = JSONArray()
        for (p in AppConfig.SONY_RMF_TX310E_PRESETS) {
            presetsArr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("label", p.label)
                    put("keyCode", p.keyCode)
                    put("scanCode", p.scanCode)
                    put("description", p.description)
                }
            )
        }

        val actionsArr = JSONArray()
        for (a in ButtonActionType.entries) {
            actionsArr.put(
                JSONObject().apply {
                    put("name", a.name)
                    put("titleTr", a.titleTr)
                }
            )
        }

        return JSONObject().apply {
            put("appVersion", BuildConfig.VERSION_NAME)
            put("versionCode", BuildConfig.VERSION_CODE)
            put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("androidVersion", Build.VERSION.RELEASE)
            put("apiLevel", Build.VERSION.SDK_INT)
            put("serviceConnected", ServiceBridge.serviceConnected.value)
            put("pinRequired", cfg.webPinEnabled && cfg.webPinCode.isNotBlank())
            put("config", cfgJson)
            put("rules", configRepository.rulesToJsonArray())
            put("bookmarks", configRepository.bookmarksToJsonArray())
            put("recentKeys", recentArr)
            put("presets", presetsArr)
            put("actions", actionsArr)
        }
    }

    override fun appsJson(): JSONObject {
        val cached = cachedAppsArr
        if (cached != null) {
            return JSONObject().put("apps", cached)
        }
        val arr = JSONArray()
        try {
            val pm = context.packageManager
            val map = linkedMapOf<String, String>()
            val leanback = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            val normal = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(leanback, PackageManager.MATCH_ALL) +
                pm.queryIntentActivities(normal, PackageManager.MATCH_ALL)
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == context.packageName) continue
                if (!map.containsKey(pkg)) {
                    val label = ri.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrBlank() } ?: pkg
                    map[pkg] = label
                }
            }
            map.entries.sortedBy { it.value.lowercase(Locale.US) }.forEach { (pkg, label) ->
                arr.put(JSONObject().put("packageName", pkg).put("label", label))
            }
            cachedAppsArr = arr
        } catch (_: Throwable) {
        }
        return JSONObject().put("apps", arr)
    }

    override fun logsJson(): JSONObject {
        val list = logger.entries.value
        val arr = JSONArray()
        for (entry in list) {
            arr.put(entry.formatLine())
        }
        return JSONObject().apply {
            put("count", list.size)
            put("lines", arr)
            put("text", logger.dumpPlainText())
        }
    }

    override fun clearLogs() {
        logger.clear()
    }

    override fun resetAll(): JSONObject {
        ServiceBridge.performFullReset("Web Konsolu")
        return JSONObject().put("ok", true)
    }

    override fun updateConfig(body: JSONObject): JSONObject {
        val updated = configRepository.updateConfig { cur ->
            var next = cur
            if (body.has("watchdogEnabled")) {
                next = next.copy(watchdogEnabled = body.optBoolean("watchdogEnabled", cur.watchdogEnabled))
            }
            if (body.has("launcherTakeoverEnabled")) {
                next = next.copy(launcherTakeoverEnabled = body.optBoolean("launcherTakeoverEnabled", cur.launcherTakeoverEnabled))
            }
            if (body.has("alwaysBlockLiveTv")) {
                next = next.copy(alwaysBlockLiveTv = body.optBoolean("alwaysBlockLiveTv", cur.alwaysBlockLiveTv))
            }
            if (body.has("adBlockEnabled")) {
                next = next.copy(adBlockEnabled = body.optBoolean("adBlockEnabled", cur.adBlockEnabled))
            }
            if (body.has("strictRedirectGuard")) {
                next = next.copy(strictRedirectGuard = body.optBoolean("strictRedirectGuard", cur.strictRedirectGuard))
            }
            if (body.has("desktopUserAgent")) {
                next = next.copy(desktopUserAgent = body.optBoolean("desktopUserAgent", cur.desktopUserAgent))
            }
            if (body.has("browserZoomPercent")) {
                next = next.copy(browserZoomPercent = body.optInt("browserZoomPercent", cur.browserZoomPercent).coerceIn(80, 180))
            }
            if (body.has("cursorSpeedMode")) {
                next = next.copy(cursorSpeedMode = body.optInt("cursorSpeedMode", cur.cursorSpeedMode).coerceIn(0, 2))
            }
            if (body.has("browserNavMode")) {
                next = next.copy(
                    browserNavMode = body.optInt("browserNavMode", cur.browserNavMode)
                        .coerceIn(AppConfig.NAV_MODE_SMART_FOCUS, AppConfig.NAV_MODE_CURSOR)
                )
            }
            if (body.has("webPinEnabled")) {
                next = next.copy(webPinEnabled = body.optBoolean("webPinEnabled", cur.webPinEnabled))
            }
            if (body.has("webPinCode")) {
                next = next.copy(webPinCode = body.optString("webPinCode", cur.webPinCode).trim())
            }
            if (body.has("otaUrl")) {
                val url = body.optString("otaUrl", cur.otaUrl).trim()
                next = next.copy(otaUrl = url.ifBlank { AppConfig.DEFAULT_OTA_URL })
            }
            next
        }
        logger.log("WEB", "Web panelinden ayar güncellendi (AdBlock=${updated.adBlockEnabled}).")
        return JSONObject().put("ok", true)
    }

    override fun upsertRule(body: JSONObject): JSONObject {
        val keyCode = body.optInt("keyCode", -1)
        val scanCode = body.optInt("scanCode", 0)
        if (keyCode < 0 || (keyCode == 0 && scanCode <= 0)) {
            return JSONObject().put("ok", false).put("message", "Geçersiz keyCode/scanCode.")
        }
        if (KeyLearner.isProtectedNavigationKey(keyCode)) {
            return JSONObject().put("ok", false).put("message", "Yön/OK/Home/Güç/Ses tuşları değiştirilemez.")
        }

        val actionType = ButtonActionType.fromNameOrDefault(body.optString("actionType", ""))
        val longRaw = body.optString("longPressActionType", "").trim()
        val longAction = if (longRaw.isNotEmpty()) ButtonActionType.fromNameOrDefault(longRaw) else null
        val label = body.optString("label", "").trim().ifBlank {
            KeyLearner.friendlyKeyLabel(keyCode, scanCode, "KEYCODE_$keyCode")
        }

        val rule = ButtonRule(
            id = body.optString("id", "").ifBlank { UUID.randomUUID().toString() },
            label = label,
            keyCode = keyCode,
            scanCode = scanCode,
            matchKeyCodeOnly = body.optBoolean("matchKeyCodeOnly", keyCode > 0),
            actionType = actionType,
            targetPackage = body.optString("targetPackage", "").ifBlank { null },
            targetAppLabel = body.optString("targetAppLabel", "").ifBlank { null },
            targetUrl = body.optString("targetUrl", "").ifBlank { null },
            longPressActionType = longAction,
            longPressTargetPackage = body.optString("longPressTargetPackage", "").ifBlank { null },
            longPressTargetAppLabel = body.optString("longPressTargetAppLabel", "").ifBlank { null },
            longPressTargetUrl = body.optString("longPressTargetUrl", "").ifBlank { null },
            enabled = body.optBoolean("enabled", true)
        )
        configRepository.upsertRule(rule)
        logger.log("WEB", "Kural kaydedildi: ${rule.label} -> ${rule.actionType.titleTr}")
        return JSONObject().put("ok", true)
    }

    override fun deleteRule(ruleId: String): Boolean {
        val removed = configRepository.deleteRule(ruleId)
        if (removed) logger.log("WEB", "Kural web panelinden silindi: $ruleId")
        return removed
    }

    override fun bookmarksJson(): JSONObject {
        return JSONObject().put("bookmarks", configRepository.bookmarksToJsonArray())
    }

    override fun upsertBookmark(body: JSONObject): JSONObject {
        if (body.optBoolean("restoreDefaults", false)) {
            val added = configRepository.restoreDefaultBookmarks()
            return JSONObject().put("ok", true).put("added", added)
        }
        val rawUrl = body.optString("url", "").trim()
        if (rawUrl.isEmpty()) {
            return JSONObject().put("ok", false).put("message", "URL boş olamaz.")
        }
        val title = body.optString("title", "").trim().ifBlank { rawUrl }
        val bm = WebBookmark(
            id = body.optString("id", "").ifBlank { UUID.randomUUID().toString() },
            title = title,
            url = ConfigRepository.normalizeUrl(rawUrl),
            colorHex = body.optString("colorHex", "#38BDF8")
        )
        configRepository.upsertBookmark(bm)
        logger.log("WEB", "Hızlı giriş eklendi/güncellendi: ${bm.title} -> ${bm.url}")
        return JSONObject().put("ok", true)
    }

    override fun deleteBookmark(id: String): Boolean {
        val removed = configRepository.deleteBookmark(id)
        if (removed) logger.log("WEB", "Hızlı giriş silindi: $id")
        return removed
    }

    override fun openBrowserOnTv(url: String?): JSONObject {
        val ok = ServiceBridge.openBrowser(url)
        if (ok) logger.log("WEB", "TV'de Tarayıcı açıldı: ${url ?: "Ana Ekran"}")
        return JSONObject().put("ok", ok)
    }

    override fun sendBrowserInput(text: String, submit: Boolean): JSONObject {
        val sent = ServiceBridge.sendTextToBrowser(text, submit)
        return if (sent) {
            logger.log("WEB", "Tarayıcıya metin gönderildi (${text.length} karakter).")
            JSONObject().put("ok", true).put("message", "Metin TV tarayıcısına gönderildi.")
        } else {
            JSONObject()
                .put("ok", false)
                .put("message", "TV'de Kumandan Tarayıcı şu anda açık değil.")
        }
    }

    override fun exportBackupJson(): JSONObject = configRepository.exportBackupJson()

    override fun importBackupJson(body: JSONObject): JSONObject {
        val ok = configRepository.importBackupJson(body)
        if (ok) logger.log("WEB", "Web panelinden yedek içe aktarıldı.")
        return JSONObject().put("ok", ok)
    }

    override fun installUploadedApk(file: File): Pair<Boolean, String> {
        logger.log("WEB", "Web panelinden APK alındı (${file.length()} bayt). Kurulum açılıyor...")
        val res = OtaUpdater.triggerInstall(context, file, logger)
        return res.success to res.message
    }

    override suspend fun triggerOta(url: String, forceInstall: Boolean): Pair<Boolean, String> {
        val res = OtaUpdater.checkAndDownload(context, url, logger, forceInstall)
        return res.success to res.message
    }
}

class LanWebServer(
    private val port: Int,
    private val uploadDir: File,
    private val backend: WebBackend,
    private val logger: EventLogger
) {
    constructor(
        context: Context,
        port: Int,
        configRepository: ConfigRepository,
        logger: EventLogger
    ) : this(
        port = port,
        uploadDir = OtaUpdater.updatesDir(context),
        backend = AndroidWebBackend(context, configRepository, logger),
        logger = logger
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionSemaphore = Semaphore(MAX_CONCURRENT_CLIENTS)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    fun actualPort(): Int = serverSocket?.localPort ?: port

    @Synchronized
    fun start(): Boolean {
        if (serverSocket != null) return true
        return try {
            val ss = ServerSocket(port)
            serverSocket = ss
            acceptJob = scope.launch {
                while (isActive && !ss.isClosed) {
                    try {
                        val client = ss.accept()
                        launch {
                            connectionSemaphore.withPermit {
                                handleClient(client)
                            }
                        }
                    } catch (_: Throwable) {
                        if (ss.isClosed) break
                    }
                }
            }
            true
        } catch (t: Throwable) {
            logger.log("WEB", "Sunucu başlatma hatası: ${t.message}")
            false
        }
    }

    @Synchronized
    fun stop() {
        try {
            serverSocket?.close()
        } catch (_: Throwable) {
        }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        scope.cancel()
    }

    private suspend fun handleClient(socket: Socket) {
        socket.soTimeout = 30_000
        try {
            val input = socket.getInputStream()
            val output = socket.getOutputStream()

            val headerBytes = readHeadersRaw(input) ?: run {
                socket.close()
                return
            }
            val headerStr = String(headerBytes, Charsets.ISO_8859_1)
            val lines = headerStr.split("\r\n")
            if (lines.isEmpty()) {
                writeResponse(output, 400, "text/plain; charset=utf-8", "Bad Request".toByteArray())
                return
            }
            val requestLineParts = lines[0].split(" ")
            if (requestLineParts.size < 2) {
                writeResponse(output, 400, "text/plain; charset=utf-8", "Bad Request".toByteArray())
                return
            }
            val method = requestLineParts[0].uppercase(Locale.US)
            val rawPath = requestLineParts[1].substringBefore("?")

            val headers = mutableMapOf<String, String>()
            for (i in 1 until lines.size) {
                val idx = lines[i].indexOf(':')
                if (idx > 0) {
                    val k = lines[i].substring(0, idx).trim().lowercase(Locale.US)
                    val v = lines[i].substring(idx + 1).trim()
                    headers[k] = v
                }
            }
            val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
            val pinHeader = headers["x-kumandan-pin"]

            // Allow read-only status/logs/UI without locking out PIN entry; protect mutating & backup endpoints
            val requiresPin = method != "GET" || rawPath == "/api/backup/export"
            if (requiresPin && !backend.isPinValid(pinHeader)) {
                drainBody(input, contentLength.coerceAtMost(256 * 1024))
                writeJson(
                    output,
                    401,
                    JSONObject().put("ok", false).put("pinRequired", true).put("message", "Geçersiz veya eksik PIN kodu.")
                )
                return
            }

            when {
                method == "GET" && rawPath == "/" -> {
                    writeResponse(output, 200, "text/html; charset=utf-8", WebConsoleHtml.HTML.toByteArray(Charsets.UTF_8))
                }

                method == "GET" && rawPath == "/api/status" -> {
                    writeJson(output, 200, backend.statusJson())
                }

                method == "GET" && rawPath == "/api/apps" -> {
                    writeJson(output, 200, backend.appsJson())
                }

                method == "GET" && rawPath == "/api/logs" -> {
                    writeJson(output, 200, backend.logsJson())
                }

                method == "POST" && rawPath == "/api/logs/clear" -> {
                    drainBody(input, contentLength)
                    backend.clearLogs()
                    writeJson(output, 200, JSONObject().put("ok", true))
                }

                method == "POST" && rawPath == "/api/reset" -> {
                    drainBody(input, contentLength)
                    writeJson(output, 200, backend.resetAll())
                }

                method == "POST" && rawPath == "/api/config" -> {
                    val json = readJsonBody(input, contentLength)
                    writeJson(output, 200, backend.updateConfig(json))
                }

                method == "POST" && rawPath == "/api/rules" -> {
                    val json = readJsonBody(input, contentLength)
                    val res = backend.upsertRule(json)
                    writeJson(output, if (res.optBoolean("ok", false)) 200 else 400, res)
                }

                method == "DELETE" && rawPath.startsWith("/api/rules/") -> {
                    val id = rawPath.removePrefix("/api/rules/")
                    val ok = backend.deleteRule(id)
                    writeJson(output, if (ok) 200 else 404, JSONObject().put("ok", ok))
                }

                method == "GET" && rawPath == "/api/bookmarks" -> {
                    writeJson(output, 200, backend.bookmarksJson())
                }

                method == "POST" && rawPath == "/api/bookmarks" -> {
                    val json = readJsonBody(input, contentLength)
                    val res = backend.upsertBookmark(json)
                    writeJson(output, if (res.optBoolean("ok", false)) 200 else 400, res)
                }

                method == "DELETE" && rawPath.startsWith("/api/bookmarks/") -> {
                    val id = rawPath.removePrefix("/api/bookmarks/")
                    val ok = backend.deleteBookmark(id)
                    writeJson(output, if (ok) 200 else 404, JSONObject().put("ok", ok))
                }

                method == "POST" && rawPath == "/api/browser/open" -> {
                    val json = readJsonBody(input, contentLength)
                    val url = json.optString("url", "").ifBlank { null }
                    writeJson(output, 200, backend.openBrowserOnTv(url))
                }

                method == "POST" && rawPath == "/api/browser/input" -> {
                    val json = readJsonBody(input, contentLength)
                    val text = json.optString("text", "")
                    val submit = json.optBoolean("submit", true)
                    val res = backend.sendBrowserInput(text, submit)
                    writeJson(output, if (res.optBoolean("ok", false)) 200 else 409, res)
                }

                method == "GET" && rawPath == "/api/backup/export" -> {
                    writeJson(output, 200, backend.exportBackupJson())
                }

                method == "POST" && rawPath == "/api/backup/import" -> {
                    val json = readJsonBody(input, contentLength)
                    val res = backend.importBackupJson(json)
                    writeJson(output, if (res.optBoolean("ok", false)) 200 else 400, res)
                }

                method == "POST" && rawPath == "/api/upload-apk" -> {
                    handleApkUpload(input, output, contentLength)
                }

                method == "POST" && rawPath == "/api/ota-check" -> {
                    val json = readJsonBody(input, contentLength)
                    val url = json.optString("otaUrl", "")
                    val force = json.optBoolean("forceInstall", false)
                    val (ok, msg) = backend.triggerOta(url, force)
                    writeJson(output, if (ok) 200 else 400, JSONObject().put("ok", ok).put("message", msg))
                }

                else -> {
                    writeJson(output, 404, JSONObject().put("error", "Not found"))
                }
            }
        } catch (t: Throwable) {
            try {
                writeJson(socket.getOutputStream(), 500, JSONObject().put("error", t.message ?: "Error"))
            } catch (_: Throwable) {
            }
        } finally {
            try {
                socket.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun handleApkUpload(input: InputStream, output: OutputStream, contentLength: Long) {
        if (contentLength <= 4 || contentLength > MAX_APK_BYTES) {
            drainBody(input, contentLength.coerceAtMost(1024 * 1024))
            writeJson(
                output,
                400,
                JSONObject().put("ok", false).put("message", "Geçersiz dosya boyutu (Content-Length=$contentLength).")
            )
            return
        }

        uploadDir.mkdirs()
        val destFile = File(uploadDir, "kumandan-update.apk")
        var totalWritten = 0L
        val buf = ByteArray(16 * 1024)

        FileOutputStream(destFile).use { out ->
            while (totalWritten < contentLength) {
                val remaining = (contentLength - totalWritten).toInt().coerceAtMost(buf.size)
                val read = input.read(buf, 0, remaining)
                if (read <= 0) break
                out.write(buf, 0, read)
                totalWritten += read
            }
        }

        if (totalWritten != contentLength || !OtaUpdater.hasZipHeader(destFile)) {
            destFile.delete()
            writeJson(
                output,
                400,
                JSONObject().put("ok", false).put("message", "Geçersiz APK başlığı veya eksik aktarım.")
            )
            return
        }

        val (ok, msg) = backend.installUploadedApk(destFile)
        writeJson(output, if (ok) 200 else 400, JSONObject().put("ok", ok).put("message", msg))
    }

    private fun readHeadersRaw(input: InputStream): ByteArray? {
        val baos = ByteArrayOutputStream(512)
        var state = 0
        while (baos.size() < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> 4
                b == '\r'.code -> 1
                else -> 0
            }
            if (state == 4) {
                return baos.toByteArray()
            }
        }
        return null
    }

    private fun readJsonBody(input: InputStream, contentLength: Long): JSONObject {
        if (contentLength <= 0 || contentLength > 512 * 1024) return JSONObject()
        val data = ByteArray(contentLength.toInt())
        var offset = 0
        while (offset < data.size) {
            val n = input.read(data, offset, data.size - offset)
            if (n <= 0) break
            offset += n
        }
        val str = String(data, 0, offset, Charsets.UTF_8).trim()
        return if (str.startsWith("{")) JSONObject(str) else JSONObject()
    }

    private fun drainBody(input: InputStream, contentLength: Long) {
        if (contentLength <= 0) return
        val buf = ByteArray(4096)
        var rem = contentLength
        while (rem > 0) {
            val n = input.read(buf, 0, rem.toInt().coerceAtMost(buf.size))
            if (n <= 0) break
            rem -= n
        }
    }

    private fun writeJson(output: OutputStream, status: Int, obj: JSONObject) {
        writeResponse(output, status, "application/json; charset=utf-8", obj.toString().toByteArray(Charsets.UTF_8))
    }

    private fun writeResponse(output: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            409 -> "Conflict"
            else -> "Internal Server Error"
        }
        val header = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Connection: close\r\n")
            append("Cache-Control: no-store\r\n")
            append("\r\n")
        }
        output.write(header.toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    companion object {
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val MAX_APK_BYTES = 200L * 1024L * 1024L
        private const val MAX_CONCURRENT_CLIENTS = 12

        private const val IP_CACHE_TTL_MS = 10_000L

        @Volatile
        private var cachedIp: String? = null

        @Volatile
        private var cachedIpAtMs: Long = 0L

        fun getLocalIpAddress(forceRefresh: Boolean = false): String? {
            val now = System.currentTimeMillis()
            val prev = cachedIp
            if (!forceRefresh && prev != null && (now - cachedIpAtMs) in 0L..IP_CACHE_TTL_MS) {
                return prev
            }
            val resolved = try {
                val ifaces = NetworkInterface.getNetworkInterfaces()
                if (ifaces == null) {
                    null
                } else {
                    var preferred: String? = null
                    var fallback: String? = null
                    for (iface in ifaces) {
                        if (!iface.isUp || iface.isLoopback) continue
                        val addrs = iface.inetAddresses
                        while (addrs.hasMoreElements()) {
                            val addr = addrs.nextElement()
                            if (addr is Inet4Address && !addr.isLoopbackAddress) {
                                val host = addr.hostAddress ?: continue
                                if (iface.name.startsWith("eth") || iface.name.startsWith("wlan")) {
                                    preferred = host
                                    break
                                }
                                if (fallback == null) fallback = host
                            }
                        }
                        if (preferred != null) break
                    }
                    preferred ?: fallback
                }
            } catch (_: Throwable) {
                null
            }
            cachedIp = resolved
            cachedIpAtMs = now
            return resolved
        }
    }
}
