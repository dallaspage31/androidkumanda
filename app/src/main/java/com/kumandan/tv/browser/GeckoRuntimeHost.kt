package com.kumandan.tv.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.kumandan.tv.service.ServiceBridge
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension

/**
 * Lazy process-wide host for the embedded Mozilla GeckoView (Firefox 153 ESR) runtime.
 *
 * Never initialized at Launcher / AccessibilityService / Keyboard startup so zero Gecko RAM
 * is used until the user actually opens the browser in Gecko mode.
 * Tuned specifically for constrained 2 GB RAM Android TV devices (Sony KD-55XF9005 / MT5891).
 */
object GeckoRuntimeHost {

    const val EXTENSION_ID = "kumandan-bridge@kumandan.tv"
    const val EXTENSION_LOCATION = "resource://android/assets/kumandan_ext/"
    const val NATIVE_BG_APP = "kumandanBg"
    const val NATIVE_PAGE_APP = "kumandanPage"

    interface BackgroundEventListener {
        fun onAdRequestBlocked()
        fun onNetworkStreamRequest(url: String, documentUrl: String?, headers: Map<String, String>)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    @Volatile
    private var runtime: GeckoRuntime? = null

    @Volatile
    private var builtInExtension: WebExtension? = null

    @Volatile
    private var bgPort: WebExtension.Port? = null

    @Volatile
    private var activeBgListener: BackgroundEventListener? = null

    @Volatile
    private var desiredAdBlockEnabled: Boolean = true

    private val extensionReadyListeners = mutableListOf<(WebExtension) -> Unit>()

    fun geckoVersionString(): String {
        return try {
            org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION.ifBlank { "153" }
        } catch (_: Throwable) {
            "153"
        }
    }

    fun geckoMajorLabel(): String {
        val ver = geckoVersionString()
        val major = ver.substringBefore('.')
        return "Firefox $major ESR ($ver)"
    }

    fun isInitialized(): Boolean = runtime != null

    fun setBackgroundEventListener(listener: BackgroundEventListener?) {
        activeBgListener = listener
    }

    fun getOrCreate(context: Context, initialZoomPercent: Int, adBlockEnabled: Boolean): GeckoRuntime {
        desiredAdBlockEnabled = adBlockEnabled
        runtime?.let { existing ->
            updateFontZoom(initialZoomPercent)
            pushAdBlockConfig(adBlockEnabled)
            return existing
        }

        synchronized(lock) {
            runtime?.let { existing ->
                updateFontZoom(initialZoomPercent)
                pushAdBlockConfig(adBlockEnabled)
                return existing
            }

            val cbSettings = ContentBlocking.Settings.Builder()
                .antiTracking(
                    ContentBlocking.AntiTracking.CRYPTOMINING or
                        ContentBlocking.AntiTracking.FINGERPRINTING
                )
                .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_ALL)
                .build()

            val settings = GeckoRuntimeSettings.Builder()
                .javaScriptEnabled(true)
                .fissionEnabled(false)
                .isolatedProcessEnabled(false)
                .appZygoteProcessEnabled(false)
                .lowMemoryDetection(true)
                .glMsaaLevel(0)
                .automaticFontSizeAdjustment(false)
                .fontSizeFactor((initialZoomPercent.coerceIn(80, 180) / 100f))
                .locales(arrayOf("tr-TR", "tr", "en-US"))
                .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
                .allowInsecureConnections(GeckoRuntimeSettings.ALLOW_ALL)
                .consoleOutput(false)
                .debugLogging(false)
                .contentBlocking(cbSettings)
                .build()

            val created = GeckoRuntime.create(context.applicationContext, settings)
            runtime = created
            ServiceBridge.logger.log("WEB", "Gömülü GeckoView başlatıldı: ${geckoMajorLabel()}")
            ensureBuiltInExtensionLocked(created)
            return created
        }
    }

    private fun ensureBuiltInExtensionLocked(rt: GeckoRuntime) {
        rt.webExtensionController
            .ensureBuiltIn(EXTENSION_LOCATION, EXTENSION_ID)
            .accept(
                { ext ->
                    if (ext != null) {
                        val pending: List<(WebExtension) -> Unit>
                        synchronized(lock) {
                            builtInExtension = ext
                            pending = extensionReadyListeners.toList()
                            extensionReadyListeners.clear()
                        }
                        attachBackgroundDelegate(ext)
                        mainHandler.post {
                            for (cb in pending) {
                                try {
                                    cb(ext)
                                } catch (_: Throwable) {
                                }
                            }
                        }
                    }
                },
                { err ->
                    ServiceBridge.logger.log("WEB", "GeckoView uzantı kurulumu hatası: ${err?.message}")
                }
            )
    }

    fun whenExtensionReady(onReady: (WebExtension) -> Unit) {
        val current = builtInExtension
        if (current != null) {
            onReady(current)
            return
        }
        synchronized(lock) {
            val again = builtInExtension
            if (again != null) {
                mainHandler.post { onReady(again) }
            } else {
                extensionReadyListeners.add(onReady)
            }
        }
    }

    private fun attachBackgroundDelegate(ext: WebExtension) {
        ext.setMessageDelegate(
            object : WebExtension.MessageDelegate {
                override fun onConnect(port: WebExtension.Port) {
                    bgPort = port
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, p: WebExtension.Port) {
                            val obj = message as? JSONObject ?: return
                            when (obj.optString("type")) {
                                "bg_ready" -> pushAdBlockConfig(desiredAdBlockEnabled)
                                "blocked" -> activeBgListener?.onAdRequestBlocked()
                                "stream_req" -> {
                                    val url = obj.optString("url", "").trim()
                                    if (url.isNotEmpty()) {
                                        val docUrl = obj.optString("documentUrl", "").ifBlank { null }
                                        val hdrObj = obj.optJSONObject("headers")
                                        val hdrMap = LinkedHashMap<String, String>()
                                        if (hdrObj != null) {
                                            val keys = hdrObj.keys()
                                            while (keys.hasNext()) {
                                                val k = keys.next()
                                                val v = hdrObj.optString(k, "")
                                                if (v.isNotEmpty()) hdrMap[k] = v
                                            }
                                        }
                                        activeBgListener?.onNetworkStreamRequest(url, docUrl, hdrMap)
                                    }
                                }
                            }
                        }

                        override fun onDisconnect(p: WebExtension.Port) {
                            if (bgPort === p) {
                                bgPort = null
                            }
                        }
                    })
                    pushAdBlockConfig(desiredAdBlockEnabled)
                }
            },
            NATIVE_BG_APP
        )
    }

    fun pushAdBlockConfig(adBlockEnabled: Boolean) {
        desiredAdBlockEnabled = adBlockEnabled
        val port = bgPort ?: return
        try {
            port.postMessage(AdBlockEngine.exportExtensionConfigJson(adBlockEnabled))
        } catch (_: Throwable) {
        }
    }

    fun updateFontZoom(zoomPercent: Int) {
        val rt = runtime ?: return
        try {
            rt.settings.fontSizeFactor = zoomPercent.coerceIn(80, 180) / 100f
        } catch (_: Throwable) {
        }
    }

    fun clearStorageIfInitialized(onDone: (() -> Unit)? = null) {
        val rt = runtime
        if (rt == null) {
            onDone?.invoke()
            return
        }
        try {
            val flags = StorageController.ClearFlags.COOKIES or
                StorageController.ClearFlags.ALL_CACHES or
                StorageController.ClearFlags.DOM_STORAGES
            rt.storageController.clearData(flags).accept(
                { onDone?.invoke() },
                { onDone?.invoke() }
            )
        } catch (_: Throwable) {
            onDone?.invoke()
        }
    }

    fun trimCachesIfInitialized() {
        val rt = runtime ?: return
        try {
            rt.storageController.clearData(
                StorageController.ClearFlags.IMAGE_CACHE or StorageController.ClearFlags.NETWORK_CACHE
            )
        } catch (_: Throwable) {
        }
    }
}
