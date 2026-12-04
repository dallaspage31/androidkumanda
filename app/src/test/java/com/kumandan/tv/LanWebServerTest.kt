package com.kumandan.tv

import com.kumandan.tv.core.EventLogger
import com.kumandan.tv.network.LanWebServer
import com.kumandan.tv.network.WebBackend
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class LanWebServerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeBackend : WebBackend {
        var requiredPin: String? = null
        var uploadedFileSize: Long = -1L
        var resetCalled: Boolean = false
        var lastOpenedUrl: String? = null
        var lastConfigBody: JSONObject? = null
        var lastBrowserInput: Pair<String, Boolean>? = null
        var lastImportedBackup: JSONObject? = null
        val rules = mutableListOf<JSONObject>()
        val bookmarks = mutableListOf(
            JSONObject().put("id", "b1").put("title", "Google").put("url", "https://www.google.com")
        )

        override fun isPinValid(pinHeader: String?): Boolean {
            val expected = requiredPin ?: return true
            return pinHeader?.trim() == expected
        }

        override fun statusJson(): JSONObject = JSONObject()
            .put("appVersion", "3.0.0")
            .put("device", "Sony Bravia Test")
            .put("androidVersion", "9")
            .put("apiLevel", 28)
            .put("serviceConnected", true)
            .put("config", JSONObject())
            .put("rules", JSONArray(rules))
            .put("bookmarks", JSONArray(bookmarks))

        override fun appsJson(): JSONObject = JSONObject()
            .put("apps", JSONArray().put(JSONObject().put("packageName", "com.example.app").put("label", "Example")))

        override fun logsJson(): JSONObject = JSONObject()
            .put("count", 1)
            .put("lines", JSONArray().put("[00:00:00.000] [SYS] Test"))
            .put("text", "[00:00:00.000] [SYS] Test")

        override fun clearLogs() {}

        override fun resetAll(): JSONObject {
            resetCalled = true
            return JSONObject().put("ok", true)
        }

        override fun updateConfig(body: JSONObject): JSONObject {
            lastConfigBody = body
            return JSONObject().put("ok", true)
        }

        override fun upsertRule(body: JSONObject): JSONObject {
            val id = body.optString("id").ifBlank { "r1" }
            rules.removeAll { it.optString("id") == id }
            rules.add(JSONObject(body.toString()).put("id", id))
            return JSONObject().put("ok", true)
        }

        override fun deleteRule(ruleId: String): Boolean = rules.removeAll { it.optString("id") == ruleId }

        override fun bookmarksJson(): JSONObject = JSONObject().put("bookmarks", JSONArray(bookmarks))

        override fun upsertBookmark(body: JSONObject): JSONObject {
            bookmarks.add(
                JSONObject()
                    .put("id", "b2")
                    .put("title", body.optString("title"))
                    .put("url", body.optString("url"))
            )
            return JSONObject().put("ok", true)
        }

        override fun deleteBookmark(id: String): Boolean = bookmarks.removeAll { it.optString("id") == id }

        override fun openBrowserOnTv(url: String?): JSONObject {
            lastOpenedUrl = url
            return JSONObject().put("ok", true)
        }

        override fun sendBrowserInput(text: String, submit: Boolean): JSONObject {
            lastBrowserInput = text to submit
            return JSONObject().put("ok", true)
        }

        override fun exportBackupJson(): JSONObject = JSONObject()
            .put("version", 3)
            .put("rules", JSONArray(rules))
            .put("bookmarks", JSONArray(bookmarks))

        override fun importBackupJson(body: JSONObject): JSONObject {
            lastImportedBackup = body
            return JSONObject().put("ok", body.has("version"))
        }

        override fun installUploadedApk(file: File): Pair<Boolean, String> {
            uploadedFileSize = file.length()
            return true to "OK"
        }

        override suspend fun triggerOta(url: String, forceInstall: Boolean): Pair<Boolean, String> = true to "OK"
    }

    @Test
    fun servesConsoleEndpointsRulesBackupAndPinProtection() {
        val logger = EventLogger()
        val backend = FakeBackend()
        val uploadDir = tempFolder.newFolder("updates")
        val server = LanWebServer(
            port = 0,
            uploadDir = uploadDir,
            backend = backend,
            logger = logger
        )
        assertTrue(server.start())
        val port = server.actualPort()
        try {
            // 1. GET /
            val homeConn = URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
            assertEquals(200, homeConn.responseCode)
            val html = homeConn.inputStream.bufferedReader().readText()
            assertTrue(html.contains("Kumandan Web Konsolu"))
            assertTrue(html.contains("copyTextSafe"))
            assertTrue(html.contains("XMLHttpRequest"))
            homeConn.disconnect()

            // 2. GET /api/logs
            val logConn = URL("http://127.0.0.1:$port/api/logs").openConnection() as HttpURLConnection
            assertEquals(200, logConn.responseCode)
            val logBody = logConn.inputStream.bufferedReader().readText()
            assertTrue(logBody.contains("Test"))
            logConn.disconnect()

            // 3. POST /api/config
            val cfgBody = """{"alwaysBlockLiveTv":true,"adBlockEnabled":false}""".toByteArray()
            val cfgConn = (URL("http://127.0.0.1:$port/api/config").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(cfgBody.size)
            }
            cfgConn.outputStream.use { it.write(cfgBody) }
            assertEquals(200, cfgConn.responseCode)
            assertEquals(true, backend.lastConfigBody?.optBoolean("alwaysBlockLiveTv"))
            assertEquals(false, backend.lastConfigBody?.optBoolean("adBlockEnabled"))
            cfgConn.disconnect()

            // 4. POST /api/rules & DELETE /api/rules/r1
            val ruleBody = """{"id":"r1","keyCode":170,"scanCode":377,"actionType":"BLOCK_NONE"}""".toByteArray()
            val ruleConn = (URL("http://127.0.0.1:$port/api/rules").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(ruleBody.size)
            }
            ruleConn.outputStream.use { it.write(ruleBody) }
            assertEquals(200, ruleConn.responseCode)
            assertEquals(1, backend.rules.size)
            ruleConn.disconnect()

            val ruleDelConn = (URL("http://127.0.0.1:$port/api/rules/r1").openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
            }
            assertEquals(200, ruleDelConn.responseCode)
            assertEquals(0, backend.rules.size)
            ruleDelConn.disconnect()

            // 5. POST /api/bookmarks & GET /api/bookmarks & DELETE /api/bookmarks/b2
            val bmAddBody = """{"title":"Test Site","url":"https://example.com"}""".toByteArray()
            val bmAddConn = (URL("http://127.0.0.1:$port/api/bookmarks").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(bmAddBody.size)
            }
            bmAddConn.outputStream.use { it.write(bmAddBody) }
            assertEquals(200, bmAddConn.responseCode)
            bmAddConn.disconnect()

            val bmGetConn = URL("http://127.0.0.1:$port/api/bookmarks").openConnection() as HttpURLConnection
            assertEquals(200, bmGetConn.responseCode)
            assertTrue(bmGetConn.inputStream.bufferedReader().readText().contains("Test Site"))
            bmGetConn.disconnect()

            val bmDelConn = (URL("http://127.0.0.1:$port/api/bookmarks/b2").openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
            }
            assertEquals(200, bmDelConn.responseCode)
            bmDelConn.disconnect()

            // 6. POST /api/browser/open & POST /api/browser/input
            val openBody = """{"url":"https://www.google.com"}""".toByteArray()
            val openConn = (URL("http://127.0.0.1:$port/api/browser/open").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(openBody.size)
            }
            openConn.outputStream.use { it.write(openBody) }
            assertEquals(200, openConn.responseCode)
            assertEquals("https://www.google.com", backend.lastOpenedUrl)
            openConn.disconnect()

            val inputBody = """{"text":"kurtlar vadisi","submit":true}""".toByteArray()
            val inputConn = (URL("http://127.0.0.1:$port/api/browser/input").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(inputBody.size)
            }
            inputConn.outputStream.use { it.write(inputBody) }
            assertEquals(200, inputConn.responseCode)
            assertEquals("kurtlar vadisi" to true, backend.lastBrowserInput)
            inputConn.disconnect()

            // 7. GET /api/backup/export & POST /api/backup/import
            val exportConn = URL("http://127.0.0.1:$port/api/backup/export").openConnection() as HttpURLConnection
            assertEquals(200, exportConn.responseCode)
            val exportedJson = exportConn.inputStream.bufferedReader().readText()
            assertTrue(exportedJson.contains("\"version\":3"))
            exportConn.disconnect()

            val importBytes = exportedJson.toByteArray()
            val importConn = (URL("http://127.0.0.1:$port/api/backup/import").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(importBytes.size)
            }
            importConn.outputStream.use { it.write(importBytes) }
            assertEquals(200, importConn.responseCode)
            assertEquals(3, backend.lastImportedBackup?.optInt("version"))
            importConn.disconnect()

            // 8. POST /api/reset
            val resetConn = (URL("http://127.0.0.1:$port/api/reset").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(0)
            }
            assertEquals(200, resetConn.responseCode)
            assertTrue(backend.resetCalled)
            resetConn.disconnect()

            // 9. POST /api/upload-apk with valid PK header & invalid header
            val fakeApkBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00, 0x7F)
            val uploadConn = (URL("http://127.0.0.1:$port/api/upload-apk").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(fakeApkBytes.size)
            }
            uploadConn.outputStream.use { it.write(fakeApkBytes) }
            assertEquals(200, uploadConn.responseCode)
            assertEquals(fakeApkBytes.size.toLong(), backend.uploadedFileSize)
            uploadConn.disconnect()

            val badBytes = "NOT_AN_APK_FILE".toByteArray()
            val badConn = (URL("http://127.0.0.1:$port/api/upload-apk").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(badBytes.size)
            }
            badConn.outputStream.use { it.write(badBytes) }
            assertEquals(400, badConn.responseCode)
            badConn.disconnect()

            // 10. PIN protection: 401 when PIN missing/wrong, 200 when valid
            backend.requiredPin = "4242"

            val exportUnauth = URL("http://127.0.0.1:$port/api/backup/export").openConnection() as HttpURLConnection
            assertEquals(401, exportUnauth.responseCode)
            exportUnauth.disconnect()

            val cfgUnauthBody = """{"watchdogEnabled":false}""".toByteArray()
            val cfgUnauth = (URL("http://127.0.0.1:$port/api/config").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("X-Kumandan-Pin", "9999")
                doOutput = true
                setFixedLengthStreamingMode(cfgUnauthBody.size)
            }
            cfgUnauth.outputStream.use { it.write(cfgUnauthBody) }
            assertEquals(401, cfgUnauth.responseCode)
            cfgUnauth.disconnect()

            val cfgAuth = (URL("http://127.0.0.1:$port/api/config").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("X-Kumandan-Pin", "4242")
                doOutput = true
                setFixedLengthStreamingMode(cfgUnauthBody.size)
            }
            cfgAuth.outputStream.use { it.write(cfgUnauthBody) }
            assertEquals(200, cfgAuth.responseCode)
            cfgAuth.disconnect()
        } finally {
            server.stop()
        }
    }
}
