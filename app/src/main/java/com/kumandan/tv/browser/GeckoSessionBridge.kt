package com.kumandan.tv.browser

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import com.kumandan.tv.service.ServiceBridge
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequestError
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Encapsulates a GeckoView + GeckoSession + isolated WebExtension RPC port so BrowserActivity
 * can drive Firefox 153 ESR with the exact same D-Pad SmartNav, cursor, ad shield, popup guard,
 * stream sniffer, and NativePlayer handoff experience as System WebView.
 */
class GeckoSessionBridge(
    private val context: Context,
    private val callbacks: Callbacks
) : GeckoRuntimeHost.BackgroundEventListener {

    interface Callbacks {
        fun isAdBlockEnabled(): Boolean
        fun isStrictRedirectGuardEnabled(): Boolean
        fun isChallengeContext(): Boolean
        fun consumeAllowedOnceUrl(targetUrl: String): Boolean
        fun onPageStarted(url: String?)
        fun onPageFinished(url: String?, title: String?, success: Boolean)
        fun onProgressChanged(progress: Int)
        fun onTitleChanged(title: String?)
        fun onLocationChanged(url: String?)
        fun onNavigationBlocked(targetUrl: String, currentUrl: String?)
        fun onPopupRequested(targetUrl: String, currentUrl: String?)
        fun onFullscreenChanged(fullscreen: Boolean)
        fun onLoadError(failedUrl: String, reason: String)
        fun onEditableTapped(value: String, hint: String, inputType: String)
        fun onAdBlocked()
        fun onStreamRequestDetected(url: String, documentUrl: String?, headers: Map<String, String>)
        fun onSessionRecovered()
    }

    val geckoView: GeckoView = GeckoView(context).apply {
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        isFocusable = true
        isFocusableInTouchMode = true
        coverUntilFirstPaint(Color.parseColor("#0B0F17"))
    }

    private val uiHandler = Handler(Looper.getMainLooper())
    private val rpcSeq = AtomicInteger(1)
    private val pendingRpc = ConcurrentHashMap<Int, (String?) -> Unit>()

    private var runtime: GeckoRuntime? = null
    private var session: GeckoSession? = null
    @Volatile
    private var pagePort: WebExtension.Port? = null

    @Volatile
    var currentUrl: String? = null
        private set

    @Volatile
    var currentTitle: String? = null
        private set

    @Volatile
    var canGoBack: Boolean = false
        private set

    @Volatile
    var canGoForward: Boolean = false
        private set

    @Volatile
    var currentScrollY: Int = 0
        private set

    @Volatile
    var isFullscreen: Boolean = false
        private set

    @Volatile
    var cachedUserAgent: String = ""
        private set

    private var desktopMode: Boolean = false
    private var destroyed: Boolean = false

    fun initialize(desktopUa: Boolean, zoomPercent: Int, adBlockEnabled: Boolean) {
        desktopMode = desktopUa
        val rt = GeckoRuntimeHost.getOrCreate(context, zoomPercent, adBlockEnabled)
        runtime = rt
        GeckoRuntimeHost.setBackgroundEventListener(this)
        openFreshSession(rt, desktopUa)
    }

    private fun openFreshSession(rt: GeckoRuntime, desktopUa: Boolean) {
        detachCurrentSession()
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(false)
            .useTrackingProtection(true)
            .userAgentMode(
                if (desktopUa) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            )
            .viewportMode(
                if (desktopUa) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            )
            .suspendMediaWhenInactive(true)
            .allowJavascript(true)
            .fullAccessibilityTree(false)
            .build()

        val s = GeckoSession(settings)
        attachDelegates(s)
        s.open(rt)
        s.setActive(true)
        session = s
        geckoView.setSession(s)

        s.userAgent.accept { ua ->
            if (!ua.isNullOrBlank()) {
                cachedUserAgent = ua
            }
        }

        GeckoRuntimeHost.whenExtensionReady { ext ->
            if (!destroyed && session === s) {
                attachPageExtensionDelegate(s, ext)
            }
        }
    }

    private fun attachPageExtensionDelegate(s: GeckoSession, ext: WebExtension) {
        s.webExtensionController.setMessageDelegate(
            ext,
            object : WebExtension.MessageDelegate {
                override fun onConnect(port: WebExtension.Port) {
                    pagePort = port
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, p: WebExtension.Port) {
                            val obj = message as? JSONObject ?: return
                            if (obj.has("id")) {
                                val id = obj.optInt("id", -1)
                                val res = if (obj.isNull("result")) null else obj.optString("result")
                                val cb = pendingRpc.remove(id)
                                if (cb != null) {
                                    uiHandler.post { cb(res) }
                                }
                                return
                            }
                            if (obj.optString("event") == "editable_tapped") {
                                val value = obj.optString("value", "")
                                val hint = obj.optString("hint", "")
                                val inputType = obj.optString("inputType", "text")
                                uiHandler.post {
                                    callbacks.onEditableTapped(value, hint, inputType)
                                }
                            }
                        }

                        override fun onDisconnect(p: WebExtension.Port) {
                            if (pagePort === p) {
                                pagePort = null
                            }
                        }
                    })
                }
            },
            GeckoRuntimeHost.NATIVE_PAGE_APP
        )
    }

    private fun attachDelegates(s: GeckoSession) {
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: List<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (!url.isNullOrBlank() && url != "about:blank" && url != "about:srcdoc") {
                    currentUrl = url
                }
                callbacks.onLocationChanged(url)
            }

            override fun onCanGoBack(session: GeckoSession, canGoBackFlag: Boolean) {
                canGoBack = canGoBackFlag
            }

            override fun onCanGoForward(session: GeckoSession, canGoForwardFlag: Boolean) {
                canGoForward = canGoForwardFlag
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                val targetUrl = request.uri
                if (callbacks.consumeAllowedOnceUrl(targetUrl)) {
                    return GeckoResult.allow()
                }
                val isPopup = request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW
                val cur = currentUrl ?: request.triggerUri
                if (isPopup) {
                    uiHandler.post { callbacks.onPopupRequested(targetUrl, cur) }
                    return GeckoResult.deny()
                }
                if (AdBlockEngine.shouldBlockNavigation(
                        targetUrl = targetUrl,
                        currentPageUrl = cur,
                        adBlockEnabled = callbacks.isAdBlockEnabled(),
                        strictRedirectGuard = callbacks.isStrictRedirectGuardEnabled(),
                        isUserGesture = request.hasUserGesture,
                        isRedirect = request.isRedirect,
                        isPopup = false
                    )
                ) {
                    uiHandler.post { callbacks.onNavigationBlocked(targetUrl, cur) }
                    return GeckoResult.deny()
                }
                return GeckoResult.allow()
            }

            override fun onSubframeLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                val targetUrl = request.uri
                if (AdBlockEngine.shouldBlockSubframeNavigation(targetUrl, callbacks.isAdBlockEnabled())) {
                    uiHandler.post { callbacks.onAdBlocked() }
                    ServiceBridge.logger.log(
                        "WEB",
                        "Gecko alt çerçeve reklam/şüpheli adres engellendi: ${StreamSniffer.extractSafeUrlForLog(targetUrl)}"
                    )
                    return GeckoResult.deny()
                }
                return GeckoResult.allow()
            }

            override fun onNewSession(
                session: GeckoSession,
                uri: String
            ): GeckoResult<GeckoSession>? {
                val cur = currentUrl
                uiHandler.post { callbacks.onPopupRequested(uri, cur) }
                return GeckoResult.fromValue(null)
            }

            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: WebRequestError
            ): GeckoResult<String>? {
                val failedUrl = uri ?: currentUrl ?: return null
                val reason = describeGeckoError(error)
                uiHandler.post { callbacks.onLoadError(failedUrl, reason) }
                return null
            }
        }

        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                currentScrollY = 0
                currentTitle = null
                failPendingRpcs()
                if (url.isNotBlank() && url != "about:blank" && url != "about:srcdoc") {
                    currentUrl = url
                }
                callbacks.onPageStarted(url)
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                callbacks.onProgressChanged(progress)
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                callbacks.onPageFinished(currentUrl, currentTitle, success)
            }
        }

        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                currentTitle = title
                callbacks.onTitleChanged(title)
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                isFullscreen = fullScreen
                callbacks.onFullscreenChanged(fullScreen)
            }

            override fun onCrash(session: GeckoSession) {
                ServiceBridge.logger.log("WEB", "GeckoView içerik süreci çöktü; oturum kurtarılıyor.")
                recoverSession()
            }

            override fun onKill(session: GeckoSession) {
                ServiceBridge.logger.log("WEB", "GeckoView içerik süreci bellek nedeniyle kapandı; oturum kurtarılıyor.")
                recoverSession()
            }
        }

        s.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                currentScrollY = scrollY.coerceAtLeast(0)
            }
        }

        s.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission
            ): GeckoResult<Int> {
                val decision = when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                    GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS,
                    GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS,
                    GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE ->
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                    else ->
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                }
                return GeckoResult.fromValue(decision)
            }
        }
    }

    private fun recoverSession() {
        if (destroyed) return
        val rt = runtime ?: return
        val restoreUrl = currentUrl
        uiHandler.post {
            if (destroyed) return@post
            openFreshSession(rt, desktopMode)
            callbacks.onSessionRecovered()
            if (!restoreUrl.isNullOrBlank() && restoreUrl != "about:blank") {
                loadUrl(restoreUrl, null)
            }
        }
    }

    private fun describeGeckoError(error: WebRequestError): String {
        return when (error.code) {
            WebRequestError.ERROR_UNKNOWN_HOST -> "Alan adı çözümlenemedi (DNS / taşınmış adres)"
            WebRequestError.ERROR_NET_TIMEOUT -> "Bağlantı zaman aşımına uğradı"
            WebRequestError.ERROR_CONNECTION_REFUSED -> "Sunucu bağlantıyı reddetti"
            WebRequestError.ERROR_NET_RESET, WebRequestError.ERROR_NET_INTERRUPT -> "Bağlantı kesildi"
            WebRequestError.ERROR_OFFLINE -> "İnternet bağlantısı yok"
            WebRequestError.ERROR_SECURITY_SSL, WebRequestError.ERROR_SECURITY_BAD_CERT -> "SSL / Sertifika hatası"
            WebRequestError.ERROR_REDIRECT_LOOP -> "Yönlendirme döngüsü"
            else -> "Ağ hatası (kod ${error.code})"
        }
    }

    // ---- BackgroundEventListener ----

    override fun onAdRequestBlocked() {
        callbacks.onAdBlocked()
    }

    override fun onNetworkStreamRequest(
        url: String,
        documentUrl: String?,
        headers: Map<String, String>
    ) {
        if (callbacks.isChallengeContext()) return
        callbacks.onStreamRequestDetected(url, documentUrl, headers)
    }

    // ---- Public Engine Operations ----

    fun loadUrl(url: String, referer: String?) {
        val s = session ?: return
        if (!referer.isNullOrBlank()) {
            s.load(GeckoSession.Loader().uri(url).referrer(referer))
        } else {
            s.loadUri(url)
        }
    }

    fun reload() {
        session?.reload()
    }

    fun goBack() {
        session?.goBack()
    }

    fun goForward() {
        session?.goForward()
    }

    fun exitFullScreen() {
        session?.exitFullScreen()
    }

    fun setActive(active: Boolean) {
        try {
            session?.setActive(active)
        } catch (_: Throwable) {
        }
    }

    fun applyUserAgentMode(desktop: Boolean) {
        desktopMode = desktop
        val s = session ?: return
        s.settings.userAgentMode = if (desktop) {
            GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
        } else {
            GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        }
        s.settings.viewportMode = if (desktop) {
            GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
        } else {
            GeckoSessionSettings.VIEWPORT_MODE_MOBILE
        }
        s.userAgent.accept { ua ->
            if (!ua.isNullOrBlank()) cachedUserAgent = ua
        }
    }

    fun applyZoom(zoomPercent: Int) {
        GeckoRuntimeHost.updateFontZoom(zoomPercent)
    }

    fun applyAdBlockConfig(enabled: Boolean) {
        GeckoRuntimeHost.pushAdBlockConfig(enabled)
    }

    fun clearData(onDone: (() -> Unit)? = null) {
        session?.purgeHistory()
        GeckoRuntimeHost.clearStorageIfInitialized(onDone)
    }

    fun callPageRpc(
        cmd: String,
        extra: Map<String, Any?> = emptyMap(),
        callback: ((String?) -> Unit)? = null
    ) {
        val port = pagePort
        if (port == null) {
            callback?.invoke(null)
            return
        }
        val msg = JSONObject().apply {
            put("cmd", cmd)
            for ((k, v) in extra) {
                if (v != null) put(k, v)
            }
        }
        if (callback != null) {
            val id = rpcSeq.getAndIncrement()
            msg.put("id", id)
            pendingRpc[id] = callback
            uiHandler.postDelayed({
                pendingRpc.remove(id)?.invoke(null)
            }, RPC_TIMEOUT_MS)
        }
        try {
            port.postMessage(msg)
        } catch (_: Throwable) {
            if (callback != null) {
                val id = msg.optInt("id", -1)
                pendingRpc.remove(id)?.invoke(null)
            }
        }
    }

    private fun failPendingRpcs() {
        val entries = pendingRpc.keys.toList()
        for (id in entries) {
            pendingRpc.remove(id)?.let { cb ->
                uiHandler.post { cb(null) }
            }
        }
    }

    private fun detachCurrentSession() {
        failPendingRpcs()
        pagePort = null
        val prev = session
        session = null
        try {
            geckoView.releaseSession()
        } catch (_: Throwable) {
        }
        try {
            prev?.setActive(false)
            prev?.close()
        } catch (_: Throwable) {
        }
    }

    fun destroy() {
        destroyed = true
        GeckoRuntimeHost.setBackgroundEventListener(null)
        uiHandler.removeCallbacksAndMessages(null)
        detachCurrentSession()
    }

    companion object {
        private const val RPC_TIMEOUT_MS = 2200L
    }
}
