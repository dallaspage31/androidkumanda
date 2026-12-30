package com.kumandan.tv.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kumandan.tv.R
import com.kumandan.tv.core.AppConfig
import com.kumandan.tv.core.ConfigJsonCodec
import com.kumandan.tv.core.ConfigRepository
import com.kumandan.tv.core.WatchHistoryItem
import com.kumandan.tv.core.WebBookmark
import com.kumandan.tv.keyboard.KeyboardSetupHelper
import com.kumandan.tv.keyboard.VoiceCaptureActivity
import com.kumandan.tv.service.ServiceBridge
import com.kumandan.tv.ui.BookmarkAdapter
import com.kumandan.tv.ui.MainActivity
import com.kumandan.tv.ui.WatchHistoryAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.lang.ref.WeakReference
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class BrowserActivity : AppCompatActivity() {

    private enum class BannerMode {
        NONE,
        REDIRECT_BLOCKED,
        MIRROR_UPDATE
    }

    private inner class JsInputBridge {
        @JavascriptInterface
        fun onEditableTapped(currentValue: String?, hint: String?, inputType: String?) {
            val now = SystemClock.uptimeMillis()
            if (now - lastInputPromptMs < 650L) return
            lastInputPromptMs = now
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    showWebInputDialog(
                        initialText = currentValue.orEmpty(),
                        hintText = hint.orEmpty(),
                        inputType = inputType.orEmpty()
                    )
                }
            }
        }
    }

    private val remoteBridge = object : ServiceBridge.BrowserRemoteBridge {
        override fun injectText(text: String, submit: Boolean): Boolean {
            uiHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (browserSpeedDialPanel.visibility == View.VISIBLE && submit) {
                    loadInput(text)
                } else {
                    injectTextIntoWebView(text, submit)
                }
            }
            return true
        }
    }

    private lateinit var browserMainContainer: LinearLayout
    private lateinit var browserToolbar: LinearLayout
    private lateinit var fullscreenCursorLayout: TvCursorLayout
    private lateinit var fullscreenVideoContainer: FrameLayout
    private lateinit var fullscreenHintText: TextView
    private lateinit var cursorLayout: TvCursorLayout
    private lateinit var browserEngineContainer: FrameLayout
    private var webView: WebView? = null
    private var geckoBridge: GeckoSessionBridge? = null
    private var activeEngine: Int = AppConfig.ENGINE_GECKO
    private var isGeckoFullscreen: Boolean = false
    private lateinit var browserUrlEdit: EditText
    private lateinit var browserProgressBar: ProgressBar
    private lateinit var browserSpeedDialPanel: LinearLayout
    private lateinit var browserWebHintText: TextView
    private lateinit var browserModeHudBadge: TextView

    private lateinit var blockedRedirectBar: LinearLayout
    private lateinit var blockedRedirectText: TextView
    private lateinit var btnAllowRedirect: Button
    private lateinit var btnDismissRedirect: Button

    private lateinit var btnVoiceSearch: Button
    private lateinit var btnToggleNavMode: Button
    private lateinit var btnToggleAdBlock: Button
    private lateinit var btnToggleRedirectGuard: Button
    private lateinit var btnToggleUa: Button
    private lateinit var btnMaximizeVideo: Button
    private lateinit var btnPlayNative: Button
    private lateinit var btnBrowserMenu: Button
    private lateinit var btnUrlGo: Button
    private lateinit var streamDetectedBar: LinearLayout
    private lateinit var streamDetectedText: TextView
    private lateinit var btnStreamOpenNow: Button
    private lateinit var btnStreamDismiss: Button
    private lateinit var speedDialHistoryContainer: LinearLayout
    private lateinit var speedDialHistoryRv: RecyclerView

    private lateinit var speedDialAdapter: BookmarkAdapter
    private lateinit var speedDialHistoryAdapter: WatchHistoryAdapter

    private val uiHandler = Handler(Looper.getMainLooper())
    private val blockedCount = AtomicInteger(0)
    private var guardRefreshScheduled = false

    @Volatile
    private var cachedAdBlockEnabled: Boolean = true
    @Volatile
    private var cachedStrictRedirectGuard: Boolean = true
    @Volatile
    private var cachedAutoNativePlayer: Boolean = true
    @Volatile
    private var systemDefaultUserAgent: String = ""
    @Volatile
    private var cachedUserAgent: String = ""
    private var installedWebViewLabel: String = "Bilinmiyor"
    private var installedWebViewMajor: Int? = null
    private var isTempChallengeCursorActive: Boolean = false
    private var smartNavBootstrappedForCurrentPage: Boolean = false
    private var activePopupProbe: WebView? = null
    private var popupProbeCleanupRunnable: Runnable? = null

    private val capturedStreamsLock = Any()
    private val capturedStreams = LinkedHashMap<String, StreamSniffer.CapturedStream>()
    private val capturedSubtitles = LinkedHashMap<String, StreamSniffer.CapturedSubtitle>()
    private var latestStream: StreamSniffer.CapturedStream? = null
    private var autoOpenedForStreamUrl: String? = null
    private var streamDismissedForPageUrl: String? = null
    private var forceAutoOpenAfterRefresh: Boolean = false
    private var isNativePlayerLaunching: Boolean = false

    private var customVideoView: View? = null
    private var customVideoCallback: WebChromeClient.CustomViewCallback? = null
    private var isCssVideoMaximized: Boolean = false
    private var isInPageVideoControlActive: Boolean = false
    private var isCinemaModeActive: Boolean = false
    private var isDispatchingToWebViewPlayer: Boolean = false
    private var pageFinishWatchRecordToken: Int = 0
    private var lastToastMs: Long = 0L
    private var lastInputPromptMs: Long = 0L
    private var lastErrorDialogMs: Long = 0L
    private var activeInputDialog: AlertDialog? = null
    private var voiceTargetEditRef: WeakReference<EditText>? = null

    @Volatile
    private var allowedOnceUrl: String? = null
    private var bannerMode: BannerMode = BannerMode.NONE
    private var pendingBlockedUrl: String? = null
    private var pendingBlockedReferer: String? = null
    private var lastLaunchedBookmarkId: String? = null
    private var pendingMirrorBookmarkId: String? = null
    private var pendingMirrorNewUrl: String? = null
    @Volatile
    private var lastMainPageUrl: String? = null
    @Volatile
    private var lastMainPageTitle: String? = null

    private var currentNavMode: Int = AppConfig.NAV_MODE_SMART_FOCUS
    private var lastSmartFocusXRatio: Float = 0.5f
    private var lastSmartFocusYRatio: Float = 0.45f
    private var lastSmartMoveMs: Long = 0L
    private var smartCenterLongPressFired: Boolean = false
    private var playerCenterLongPressFired: Boolean = false

    private var lastHitTestMs: Long = 0L
    private var hitTestPending: Boolean = false
    private var pendingHitXRatio: Float = 0.5f
    private var pendingHitYRatio: Float = 0.45f

    private var swallowNextDpadDownUp = false
    private var swallowNextMenuUp = false
    private var swallowNextFsCenterUp = false

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val spoken = result.data?.getStringExtra(VoiceCaptureActivity.EXTRA_VOICE_TEXT)?.trim().orEmpty()
        if (spoken.isEmpty()) return@registerForActivityResult

        val targetEdit = voiceTargetEditRef?.get()
        voiceTargetEditRef = null
        if (targetEdit != null && activeInputDialog?.isShowing == true) {
            targetEdit.setText(spoken)
            targetEdit.setSelection(spoken.length)
        } else {
            loadInput(spoken)
        }
    }

    private val playerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isNativePlayerLaunching = false
        when (result.resultCode) {
            NativePlayerActivity.RESULT_REFRESH_STREAM -> {
                val targetPage = result.data?.getStringExtra(NativePlayerActivity.EXTRA_PAGE_URL)
                    ?.takeIf { it.isNotBlank() } ?: lastMainPageUrl
                if (!targetPage.isNullOrBlank()) {
                    clearCapturedStreamsForNewPage()
                    forceAutoOpenAfterRefresh = true
                    showModeHud("🔄 Yayın jetonu yenileniyor, kaldığın saniyeden açılacak...")
                    engineLoadUrl(targetPage)
                }
            }
            NativePlayerActivity.RESULT_OPEN_URL -> {
                val nextUrl = result.data?.getStringExtra(NativePlayerActivity.EXTRA_TARGET_URL)?.trim()
                if (!nextUrl.isNullOrEmpty()) {
                    forceAutoOpenAfterRefresh = cachedAutoNativePlayer
                    showModeHud("⏭ Sonraki bölüm açılıyor...")
                    loadInput(nextUrl)
                }
            }
        }
    }

    private val refreshGuardRunnable = Runnable {
        guardRefreshScheduled = false
        refreshGuardButtons()
    }
    private val hideRedirectBannerRunnable = Runnable {
        hideBanner()
    }
    private val hideFullscreenHintRunnable = Runnable {
        fullscreenHintText.visibility = View.GONE
    }
    private val hideModeHudRunnable = Runnable {
        browserModeHudBadge.visibility = View.GONE
    }
    private val autoOpenNativeRunnable = Runnable {
        val stream = latestStream ?: return@Runnable
        val curPage = lastMainPageUrl.orEmpty()
        val shouldAuto = (cachedAutoNativePlayer && StreamSniffer.shouldAutoOpenStream(stream)) || forceAutoOpenAfterRefresh
        if (!shouldAuto ||
            isFinishing ||
            isDestroyed ||
            browserSpeedDialPanel.visibility == View.VISIBLE ||
            (!forceAutoOpenAfterRefresh && streamDismissedForPageUrl == curPage) ||
            autoOpenedForStreamUrl == stream.url
        ) {
            return@Runnable
        }
        forceAutoOpenAfterRefresh = false
        launchNativePlayer(stream)
    }
    private val smartCenterLongPressRunnable = Runnable {
        if (browserSpeedDialPanel.visibility != View.VISIBLE && !isAnyFullscreen()) {
            smartCenterLongPressFired = true
            toggleNavMode(preservePosition = true)
        }
    }
    private val playerCenterLongPressRunnable = Runnable {
        if (isInPageVideoControlActive && !isAnyFullscreen() && browserSpeedDialPanel.visibility != View.VISIBLE) {
            playerCenterLongPressFired = true
            isInPageVideoControlActive = false
            if (currentNavMode != AppConfig.NAV_MODE_CURSOR) {
                ServiceBridge.configRepository.updateConfig {
                    it.copy(browserNavMode = AppConfig.NAV_MODE_CURSOR)
                }
            }
            cursorLayout.cursorEnabled = true
            cursorLayout.setCursorByRatio(lastSmartFocusXRatio, lastSmartFocusYRatio)
            cursorLayout.requestFocus()
            showModeHud("🎯 İmleç Video Üzerinde Açık (Basılı OK: Akıllı Odak)")
        }
    }
    private val hitTestRunnable = Runnable {
        hitTestPending = false
        if (browserSpeedDialPanel.visibility == View.VISIBLE ||
            isAnyFullscreen() ||
            currentNavMode != AppConfig.NAV_MODE_CURSOR
        ) {
            return@Runnable
        }
        val xr = pendingHitXRatio
        val yr = pendingHitYRatio
        runHitTest(xr, yr) { res ->
            val clean = BrowserSmartNav.unwrapJsString(res)
            cursorLayout.overClickableTarget = (clean == "clickable")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_browser)

        bindViews()
        setupBrowserEngine()
        setupCursorCallbacks()
        setupToolbarActions()
        setupStreamBanner()
        setupRedirectBanner()
        setupSpeedDial()
        setupBackNavigation()
        observeBrowserConfig()

        val initialUrl = intent?.getStringExtra(EXTRA_INITIAL_URL)?.trim()
        if (!initialUrl.isNullOrEmpty()) {
            loadInput(initialUrl)
        } else {
            showSpeedDial(true)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newUrl = intent.getStringExtra(EXTRA_INITIAL_URL)?.trim()
        if (!newUrl.isNullOrEmpty()) {
            loadInput(newUrl)
        }
    }

    override fun onResume() {
        super.onResume()
        isNativePlayerLaunching = false
        if (isUsingGecko()) {
            geckoBridge?.setActive(true)
        } else {
            webView?.onResume()
            webView?.resumeTimers()
        }
        ServiceBridge.registerBrowserBridge(remoteBridge)
        if (browserSpeedDialPanel.visibility != View.VISIBLE) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onPause() {
        ServiceBridge.unregisterBrowserBridge(remoteBridge)
        cursorLayout.stopTicker()
        fullscreenCursorLayout.stopTicker()
        uiHandler.removeCallbacks(autoOpenNativeRunnable)
        if (!isAnyFullscreen()) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        destroyPopupProbe()
        if (isUsingGecko()) {
            geckoBridge?.setActive(false)
        } else {
            try {
                CookieManager.getInstance().flush()
            } catch (_: Throwable) {
            }
            webView?.onPause()
        }
        super.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            try {
                if (isUsingGecko()) {
                    GeckoRuntimeHost.trimCachesIfInitialized()
                } else {
                    // Free decoded bitmap/resource memory cache without touching cookies, logins, or rules
                    webView?.clearCache(false)
                }
            } catch (_: Throwable) {
            }
        }
    }

    override fun onDestroy() {
        activeInputDialog?.dismiss()
        activeInputDialog = null
        voiceTargetEditRef = null
        destroyPopupProbe()
        uiHandler.removeCallbacksAndMessages(null)
        try {
            geckoBridge?.destroy()
            geckoBridge = null
        } catch (_: Throwable) {
        }
        try {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun isUsingGecko(): Boolean = activeEngine == AppConfig.ENGINE_GECKO && geckoBridge != null

    private fun activeEngineView(): View = geckoBridge?.geckoView ?: webView ?: browserEngineContainer

    private fun isAnyFullscreen(): Boolean = customVideoView != null || isGeckoFullscreen

    private fun engineCurrentUrl(): String? = if (isUsingGecko()) geckoBridge?.currentUrl else webView?.url

    private fun engineCurrentTitle(): String? = if (isUsingGecko()) geckoBridge?.currentTitle else webView?.title

    private fun engineCanGoBack(): Boolean = if (isUsingGecko()) geckoBridge?.canGoBack == true else webView?.canGoBack() == true

    private fun engineCanGoForward(): Boolean = if (isUsingGecko()) geckoBridge?.canGoForward == true else webView?.canGoForward() == true

    private fun engineGoBack() {
        if (isUsingGecko()) geckoBridge?.goBack() else webView?.goBack()
    }

    private fun engineGoForward() {
        if (isUsingGecko()) geckoBridge?.goForward() else webView?.goForward()
    }

    private fun engineReload() {
        if (isUsingGecko()) geckoBridge?.reload() else webView?.reload()
    }

    private fun engineLoadUrl(url: String, referer: String? = null) {
        if (isUsingGecko()) {
            geckoBridge?.loadUrl(url, referer)
        } else {
            if (!referer.isNullOrBlank()) {
                webView?.loadUrl(url, mapOf("Referer" to referer))
            } else {
                webView?.loadUrl(url)
            }
        }
    }

    private fun runSmartBootstrap() {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("smart_bootstrap")
        } else {
            webView?.evaluateJavascript(BrowserSmartNav.SMART_NAV_BOOTSTRAP_JS, null)
        }
    }

    private fun runCosmeticHide() {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("cosmetic_hide")
        } else {
            webView?.evaluateJavascript(AdBlockEngine.COSMETIC_HIDE_JS, null)
        }
    }

    private fun runSmartClear() {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("smart_clear")
        } else {
            webView?.evaluateJavascript("window.__kumandanSmartClear && window.__kumandanSmartClear();", null)
        }
    }

    private fun runSmartFocusNear(xr: Float, yr: Float) {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("smart_focus_near", mapOf("xRatio" to xr.toDouble(), "yRatio" to yr.toDouble()))
        } else {
            webView?.evaluateJavascript("window.__kumandanSmartFocusNear && window.__kumandanSmartFocusNear($xr, $yr);", null)
        }
    }

    private fun runSmartMove(dir: String, cb: (String?) -> Unit) {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("smart_move", mapOf("dir" to dir), cb)
        } else {
            val js = "(function(){ if (!window.__kumandanSmartMove) return JSON.stringify({status:'none'}); return window.__kumandanSmartMove('$dir'); })();"
            webView?.evaluateJavascript(js) { cb(it) } ?: cb(null)
        }
    }

    private fun runSmartActivate(cb: (String?) -> Unit) {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("smart_activate", callback = cb)
        } else {
            val js = "(function(){ if (!window.__kumandanSmartActivate) return JSON.stringify({action:'none'}); return window.__kumandanSmartActivate(); })();"
            webView?.evaluateJavascript(js) { cb(it) } ?: cb(null)
        }
    }

    private fun runHitTest(xr: Float, yr: Float, cb: (String?) -> Unit) {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("hit_test", mapOf("xRatio" to xr.toDouble(), "yRatio" to yr.toDouble()), cb)
        } else {
            webView?.evaluateJavascript("window.__kumandanHitTestAt && window.__kumandanHitTestAt($xr, $yr);") { cb(it) } ?: cb(null)
        }
    }

    private fun runScrollBy(dyPx: Int) {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("scroll_by", mapOf("dyPx" to dyPx))
        } else {
            webView?.evaluateJavascript("window.__kumandanScrollBy && window.__kumandanScrollBy($dyPx);", null)
        }
    }

    private fun runFillInput(text: String, submit: Boolean, cb: (String?) -> Unit) {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("fill_input", mapOf("text" to text, "submit" to submit), cb)
        } else {
            val quoted = JSONObject.quote(text)
            val js = "(function(){ if (window.__kumandanFillInput) { return window.__kumandanFillInput($quoted, $submit); } return false; })();"
            webView?.evaluateJavascript(js) { cb(it) } ?: cb("false")
        }
    }

    private fun runApplySelect(index: Int) {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("apply_select", mapOf("index" to index))
        } else {
            webView?.evaluateJavascript(BrowserSmartNav.buildApplySelectOptionJs(index), null)
        }
    }

    private fun runPauseAllMedia() {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("pause_media")
        } else {
            webView?.evaluateJavascript(BrowserSmartNav.buildPauseAllMediaJs(), null)
        }
    }

    private fun runFindEpisodes(cb: (String?) -> Unit) {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("find_episodes", callback = cb)
        } else {
            webView?.evaluateJavascript(BrowserSmartNav.buildFindEpisodeLinksJs()) { cb(it) } ?: cb(null)
        }
    }

    private fun runPlayerCmd(cmd: String, cb: (String?) -> Unit) {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("player_cmd", mapOf("playerCmd" to cmd), cb)
        } else {
            webView?.evaluateJavascript(BrowserSmartNav.buildHybridPlayerCommandJs(cmd)) { cb(it) } ?: cb("none")
        }
    }

    private fun runFocusPlayer(cb: (String?) -> Unit) {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("focus_player", callback = cb)
        } else {
            val js = "(function(){ return window.__kumandanFocusAndActivatePlayer ? window.__kumandanFocusAndActivatePlayer() : JSON.stringify({action:'none'}); })();"
            webView?.evaluateJavascript(js) { cb(it) } ?: cb(null)
        }
    }

    private fun runMaximizeVideo(cb: (String?) -> Unit) {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("maximize_video", callback = cb)
        } else {
            webView?.evaluateJavascript(AdBlockEngine.MAXIMIZE_VIDEO_JS) { cb(it) } ?: cb("none")
        }
    }

    private fun runExitMaximizeVideo() {
        if (isUsingGecko()) {
            geckoBridge?.callPageRpc("exit_maximize_video")
        } else {
            webView?.evaluateJavascript(AdBlockEngine.EXIT_MAXIMIZE_VIDEO_JS, null)
        }
    }

    private fun bindViews() {
        browserMainContainer = findViewById(R.id.browserMainContainer)
        browserToolbar = findViewById(R.id.browserToolbar)
        fullscreenCursorLayout = findViewById(R.id.fullscreenCursorLayout)
        fullscreenVideoContainer = findViewById(R.id.fullscreenVideoContainer)
        fullscreenHintText = findViewById(R.id.fullscreenHintText)
        cursorLayout = findViewById(R.id.cursorLayout)
        browserEngineContainer = findViewById(R.id.browserEngineContainer)
        browserUrlEdit = findViewById(R.id.browserUrlEdit)
        browserProgressBar = findViewById(R.id.browserProgressBar)
        browserSpeedDialPanel = findViewById(R.id.browserSpeedDialPanel)
        browserWebHintText = findViewById(R.id.browserWebHintText)
        browserModeHudBadge = findViewById(R.id.browserModeHudBadge)
        speedDialHistoryContainer = findViewById(R.id.speedDialHistoryContainer)
        speedDialHistoryRv = findViewById(R.id.speedDialHistoryRv)

        streamDetectedBar = findViewById(R.id.streamDetectedBar)
        streamDetectedText = findViewById(R.id.streamDetectedText)
        btnStreamOpenNow = findViewById(R.id.btnStreamOpenNow)
        btnStreamDismiss = findViewById(R.id.btnStreamDismiss)

        blockedRedirectBar = findViewById(R.id.blockedRedirectBar)
        blockedRedirectText = findViewById(R.id.blockedRedirectText)
        btnAllowRedirect = findViewById(R.id.btnAllowRedirect)
        btnDismissRedirect = findViewById(R.id.btnDismissRedirect)

        btnVoiceSearch = findViewById(R.id.btnVoiceSearch)
        btnToggleNavMode = findViewById(R.id.btnToggleNavMode)
        btnToggleAdBlock = findViewById(R.id.btnToggleAdBlock)
        btnToggleRedirectGuard = findViewById(R.id.btnToggleRedirectGuard)
        btnToggleUa = findViewById(R.id.btnToggleUa)
        btnMaximizeVideo = findViewById(R.id.btnMaximizeVideo)
        btnPlayNative = findViewById(R.id.btnPlayNative)
        btnBrowserMenu = findViewById(R.id.btnBrowserMenu)
        btnUrlGo = findViewById(R.id.btnUrlGo)
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackNavigation()
            }
        })
    }

    private fun handleBackNavigation() {
        if (isGeckoFullscreen) {
            geckoBridge?.exitFullScreen()
            return
        }
        if (hideFullscreenVideo()) return
        if (streamDetectedBar.visibility == View.VISIBLE) {
            uiHandler.removeCallbacks(autoOpenNativeRunnable)
            streamDismissedForPageUrl = lastMainPageUrl
            streamDetectedBar.visibility = View.GONE
            focusContentArea()
            return
        }
        if (isInPageVideoControlActive || isCinemaModeActive || isCssVideoMaximized) {
            val wasCinema = isCinemaModeActive || isCssVideoMaximized
            val wasVideoControl = isInPageVideoControlActive
            isInPageVideoControlActive = false
            if (wasCinema) {
                exitCinemaMode(showHud = true)
            } else if (wasVideoControl) {
                focusContentArea()
                showModeHud("🎮 Sayfa Gezinmesine Dönüldü")
            }
            return
        }
        if (browserToolbar.visibility != View.VISIBLE && browserSpeedDialPanel.visibility != View.VISIBLE) {
            browserToolbar.visibility = View.VISIBLE
            focusContentArea()
            return
        }
        if (blockedRedirectBar.visibility == View.VISIBLE) {
            hideBanner()
            return
        }
        if (browserUrlEdit.hasFocus() && browserSpeedDialPanel.visibility != View.VISIBLE) {
            hideKeyboard(browserUrlEdit)
            focusContentArea()
            return
        }
        if (browserSpeedDialPanel.visibility != View.VISIBLE) {
            if (engineCanGoBack()) {
                engineGoBack()
                return
            }
            showSpeedDial(true)
            return
        }
        finish()
    }

    private fun setupCursorCallbacks() {
        cursorLayout.externalJsScroll = { dyPx ->
            runScrollBy(dyPx)
        }
        cursorLayout.externalScrollYProvider = {
            if (isUsingGecko()) geckoBridge?.currentScrollY ?: 0 else webView?.scrollY ?: 0
        }
        cursorLayout.onCursorMoved = { xr, yr ->
            pendingHitXRatio = xr
            pendingHitYRatio = yr
            val now = SystemClock.uptimeMillis()
            if (now - lastHitTestMs >= 180L) {
                lastHitTestMs = now
                uiHandler.removeCallbacks(hitTestRunnable)
                hitTestRunnable.run()
            } else if (!hitTestPending) {
                hitTestPending = true
                uiHandler.postDelayed(hitTestRunnable, 180L)
            }
        }
        cursorLayout.onLongPressCenter = {
            if (browserSpeedDialPanel.visibility != View.VISIBLE && !isAnyFullscreen()) {
                toggleNavMode(preservePosition = true)
            }
        }
    }

    private fun setupBrowserEngine() {
        val cfg = ServiceBridge.configRepository.currentConfig()
        cachedAdBlockEnabled = cfg.adBlockEnabled
        cachedStrictRedirectGuard = cfg.strictRedirectGuard
        cachedAutoNativePlayer = cfg.autoNativePlayer
        currentNavMode = cfg.browserNavMode
        cursorLayout.speedMode = cfg.cursorSpeedMode
        fullscreenCursorLayout.speedMode = cfg.cursorSpeedMode

        activeEngine = cfg.browserEngine
        if (activeEngine == AppConfig.ENGINE_GECKO) {
            val ok = setupGeckoEngine(cfg)
            if (ok) return
            activeEngine = AppConfig.ENGINE_WEBVIEW
        }
        setupWebView()
    }

    private fun setupGeckoEngine(cfg: AppConfig): Boolean {
        return try {
            val bridge = GeckoSessionBridge(
                context = this,
                callbacks = object : GeckoSessionBridge.Callbacks {
                    override fun isAdBlockEnabled(): Boolean = cachedAdBlockEnabled
                    override fun isStrictRedirectGuardEnabled(): Boolean = cachedStrictRedirectGuard
                    override fun isChallengeContext(): Boolean =
                        BrowserIdentity.isChallengePageUrlOrTitle(lastMainPageUrl, lastMainPageTitle)

                    override fun consumeAllowedOnceUrl(targetUrl: String): Boolean {
                        val allowed = allowedOnceUrl
                        if (allowed != null && allowed == targetUrl) {
                            allowedOnceUrl = null
                            return true
                        }
                        return false
                    }

                    override fun onPageStarted(url: String?) {
                        isCssVideoMaximized = false
                        isInPageVideoControlActive = false
                        isCinemaModeActive = false
                        isTempChallengeCursorActive = false
                        smartNavBootstrappedForCurrentPage = false
                        lastMainPageTitle = null
                        if (!url.isNullOrBlank() && url != "about:blank" && url != "about:srcdoc") {
                            lastMainPageUrl = url
                            if (!browserUrlEdit.hasFocus()) {
                                browserUrlEdit.setText(url)
                            }
                        }
                        if (!isGeckoFullscreen) {
                            browserToolbar.visibility = View.VISIBLE
                        }
                        clearCapturedStreamsForNewPage()
                    }

                    override fun onPageFinished(url: String?, title: String?, success: Boolean) {
                        if (!url.isNullOrBlank() && url != "about:blank" && url != "about:srcdoc") {
                            lastMainPageUrl = url
                            lastMainPageTitle = title
                            if (!browserUrlEdit.hasFocus()) {
                                browserUrlEdit.setText(url)
                            }
                        }

                        val isChallenge = BrowserIdentity.isChallengePageUrlOrTitle(url, title)
                        if (isChallenge) {
                            enterChallengeCursorIfNeeded(url)
                            return
                        }
                        exitChallengeCursorIfNeeded()

                        if (!url.isNullOrBlank() && url != "about:blank" && url != "about:srcdoc") {
                            checkMirrorBookmarkSwitch(url)
                            val token = ++pageFinishWatchRecordToken
                            recordCurrentPageWatchHistory()
                            uiHandler.postDelayed({
                                if (!isFinishing && !isDestroyed && token == pageFinishWatchRecordToken) {
                                    recordCurrentPageWatchHistory()
                                }
                            }, 2500L)
                        }
                        if (cachedAdBlockEnabled) {
                            runCosmeticHide()
                        }
                        smartNavBootstrappedForCurrentPage = true
                        runSmartBootstrap()
                    }

                    override fun onProgressChanged(progress: Int) {
                        if (progress in 1..99) {
                            browserProgressBar.visibility = View.VISIBLE
                            browserProgressBar.progress = progress
                        } else {
                            browserProgressBar.visibility = View.GONE
                        }
                        if (progress >= 65 && !smartNavBootstrappedForCurrentPage) {
                            val curUrl = engineCurrentUrl() ?: lastMainPageUrl
                            val curTitle = engineCurrentTitle() ?: lastMainPageTitle
                            if (!curUrl.isNullOrBlank() &&
                                curUrl != "about:blank" &&
                                curUrl != "about:srcdoc" &&
                                !BrowserIdentity.isChallengePageUrlOrTitle(curUrl, curTitle)
                            ) {
                                smartNavBootstrappedForCurrentPage = true
                                runSmartBootstrap()
                            }
                        }
                    }

                    override fun onTitleChanged(title: String?) {
                        lastMainPageTitle = title
                        val curUrl = engineCurrentUrl() ?: lastMainPageUrl
                        if (BrowserIdentity.isChallengePageUrlOrTitle(curUrl, title)) {
                            if (!isTempChallengeCursorActive) {
                                enterChallengeCursorIfNeeded(curUrl)
                            }
                        } else if (isTempChallengeCursorActive &&
                            !title.isNullOrBlank() &&
                            !title.startsWith("http", ignoreCase = true)
                        ) {
                            exitChallengeCursorIfNeeded()
                        }
                    }

                    override fun onLocationChanged(url: String?) {
                        if (!url.isNullOrBlank() && url != "about:blank" && url != "about:srcdoc") {
                            lastMainPageUrl = url
                            if (!browserUrlEdit.hasFocus()) {
                                browserUrlEdit.setText(url)
                            }
                        }
                    }

                    override fun onNavigationBlocked(targetUrl: String, currentUrl: String?) {
                        recordBlockedAndScheduleUi()
                        ServiceBridge.logger.log(
                            "WEB",
                            "Gecko yönlendirme engellendi: ${StreamSniffer.extractSafeUrlForLog(targetUrl)}"
                        )
                        val lower = targetUrl.trim().lowercase(Locale.US)
                        val isHttp = lower.startsWith("http://") || lower.startsWith("https://")
                        val targetHost = AdBlockEngine.extractHost(targetUrl)
                        val isAdLike = AdBlockEngine.isAdOrBettingDomain(targetHost) ||
                            AdBlockEngine.isCloakedAdRedirectPath(targetUrl)
                        if (isHttp && !isAdLike) {
                            showRedirectBanner(targetUrl, targetHost ?: targetUrl, currentUrl)
                        } else {
                            showThrottledToast("🛡️ Reklam / Bahis yönlendirmesi engellendi")
                        }
                    }

                    override fun onPopupRequested(targetUrl: String, currentUrl: String?) {
                        handleProposedPopupUrl(targetUrl, currentUrl)
                    }

                    override fun onFullscreenChanged(fullscreen: Boolean) {
                        isGeckoFullscreen = fullscreen
                        if (fullscreen) {
                            isInPageVideoControlActive = false
                            cursorLayout.cursorEnabled = false
                            hideBanner()
                            streamDetectedBar.visibility = View.GONE
                            browserToolbar.visibility = View.GONE
                            recordCurrentPageWatchHistory()
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            @Suppress("DEPRECATION")
                            window.decorView.systemUiVisibility = (
                                View.SYSTEM_UI_FLAG_FULLSCREEN or
                                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                                )
                            showModeHud("Tam Ekran · OK: Oynat/Duraklat · Menü: İmleç · Geri: Çık", durationMs = 3500L)
                        } else {
                            @Suppress("DEPRECATION")
                            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
                            if (browserSpeedDialPanel.visibility != View.VISIBLE) {
                                browserToolbar.visibility = View.VISIBLE
                                applyNavModeUi(currentNavMode, resetSmartFocus = false)
                                focusContentArea()
                            } else {
                                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            }
                        }
                    }

                    override fun onLoadError(failedUrl: String, reason: String) {
                        showLoadErrorDialog(failedUrl, reason)
                    }

                    override fun onEditableTapped(value: String, hint: String, inputType: String) {
                        val now = SystemClock.uptimeMillis()
                        if (now - lastInputPromptMs < 650L) return
                        lastInputPromptMs = now
                        if (!isFinishing && !isDestroyed) {
                            showWebInputDialog(value, hint, inputType)
                        }
                    }

                    override fun onAdBlocked() {
                        recordBlockedAndScheduleUi()
                    }

                    override fun onStreamRequestDetected(
                        url: String,
                        documentUrl: String?,
                        headers: Map<String, String>
                    ) {
                        val sub = StreamSniffer.buildSubtitle(url)
                        if (sub != null) {
                            synchronized(capturedStreamsLock) {
                                if (capturedSubtitles.size < 12) {
                                    capturedSubtitles[sub.url] = sub
                                }
                            }
                            return
                        }
                        if (StreamSniffer.isPlayableStreamUrl(url) != null) {
                            val cookie = headers.entries.firstOrNull {
                                it.key.equals("Cookie", ignoreCase = true)
                            }?.value
                            val fallbackUa = geckoBridge?.cachedUserAgent?.ifBlank { null }
                                ?: "Mozilla/5.0 (Android 9; Mobile; rv:153.0) Gecko/153.0 Firefox/153.0"
                            val captured = StreamSniffer.evaluateRequest(
                                url = url,
                                requestHeaders = headers,
                                pageUrl = documentUrl ?: lastMainPageUrl,
                                fallbackUserAgent = fallbackUa,
                                cookieHeader = cookie
                            )
                            if (captured != null) {
                                onStreamCaptured(captured)
                            }
                        }
                    }

                    override fun onSessionRecovered() {
                        Toast.makeText(
                            this@BrowserActivity,
                            "Tarayıcı belleği yenilendi, sayfa kurtarılıyor...",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )
            browserEngineContainer.removeAllViews()
            browserEngineContainer.addView(bridge.geckoView)
            geckoBridge = bridge
            bridge.initialize(
                desktopUa = cfg.desktopUserAgent,
                zoomPercent = cfg.browserZoomPercent,
                adBlockEnabled = cfg.adBlockEnabled
            )
            installedWebViewLabel = GeckoRuntimeHost.geckoMajorLabel()
            true
        } catch (t: Throwable) {
            ServiceBridge.logger.log("WEB", "GeckoView başlatılamadı, Sistem WebView'e düşülüyor: ${t.message}")
            Toast.makeText(
                this,
                "Gömülü Firefox başlatılamadı, Sistem WebView kullanılıyor.",
                Toast.LENGTH_LONG
            ).show()
            geckoBridge = null
            browserEngineContainer.removeAllViews()
            false
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun setupWebView() {
        val wv = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        browserEngineContainer.removeAllViews()
        browserEngineContainer.addView(wv)
        webView = wv

        wv.setBackgroundColor(Color.parseColor("#0B0F17"))
        wv.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        wv.isFocusable = true
        wv.isFocusableInTouchMode = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        }

        val settings = wv.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        // Enable multi-window so target="_blank" and window.open() hit onCreateWindow() instead
        // of hijacking the main tab — without monkey-patching window.open in JS.
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.allowFileAccess = false
        settings.allowContentAccess = true

        systemDefaultUserAgent = try {
            WebSettings.getDefaultUserAgent(this).orEmpty()
        } catch (_: Throwable) {
            settings.userAgentString.orEmpty()
        }.ifBlank { DEFAULT_DESKTOP_UA }

        try {
            val wvPkg = WebView.getCurrentWebViewPackage()
            val pkgName = wvPkg?.packageName ?: "unknown"
            val verName = wvPkg?.versionName ?: "?"
            installedWebViewMajor = BrowserIdentity.extractChromiumMajorVersion(systemDefaultUserAgent)
                ?: verName.substringBefore('.').toIntOrNull()
            installedWebViewLabel = "Chrome/${installedWebViewMajor ?: "?"} ($pkgName $verName)"
            ServiceBridge.logger.log("WEB", "WebView motoru: $installedWebViewLabel")
        } catch (_: Throwable) {
            installedWebViewMajor = BrowserIdentity.extractChromiumMajorVersion(systemDefaultUserAgent)
            installedWebViewLabel = "Chrome/${installedWebViewMajor ?: "?"}"
        }

        val cfg = ServiceBridge.configRepository.currentConfig()
        cachedAdBlockEnabled = cfg.adBlockEnabled
        cachedStrictRedirectGuard = cfg.strictRedirectGuard
        cachedAutoNativePlayer = cfg.autoNativePlayer
        currentNavMode = cfg.browserNavMode
        applyUserAgent(cfg.desktopUserAgent)
        settings.textZoom = cfg.browserZoomPercent
        cursorLayout.speedMode = cfg.cursorSpeedMode
        fullscreenCursorLayout.speedMode = cfg.cursorSpeedMode

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }

        wv.addJavascriptInterface(JsInputBridge(), "KumandanBridge")
        wv.setDownloadListener { url, _, _, _, _ ->
            ServiceBridge.logger.log("WEB", "İndirme engellendi/desteklenmiyor: ${StreamSniffer.extractSafeUrlForLog(url)}")
            showThrottledToast("Dosya indirme devre dışı; medyayı doğrudan tarayıcıda oynatabilirsiniz.")
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                if (AdBlockEngine.shouldBlockRequest(url, cachedAdBlockEnabled)) {
                    recordBlockedAndScheduleUi()
                    return emptyBlockedResponse()
                }
                // Skip stream sniffing during Cloudflare/verification challenges
                if (BrowserIdentity.isChallengePageUrlOrTitle(lastMainPageUrl, lastMainPageTitle)) {
                    return super.shouldInterceptRequest(view, request)
                }
                // Fast-path before calling CookieManager.getCookie() IPC on every JS/CSS/image request
                val sub = StreamSniffer.buildSubtitle(url)
                if (sub != null) {
                    synchronized(capturedStreamsLock) {
                        if (capturedSubtitles.size < 12) {
                            capturedSubtitles[sub.url] = sub
                        }
                    }
                    return super.shouldInterceptRequest(view, request)
                }
                if (StreamSniffer.isPlayableStreamUrl(url) != null) {
                    val reqHeaders = request.requestHeaders
                    val cookie = try {
                        CookieManager.getInstance().getCookie(url)
                    } catch (_: Throwable) {
                        null
                    }
                    val captured = StreamSniffer.evaluateRequest(
                        url = url,
                        requestHeaders = reqHeaders,
                        pageUrl = lastMainPageUrl,
                        fallbackUserAgent = cachedUserAgent.ifBlank { systemDefaultUserAgent },
                        cookieHeader = cookie
                    )
                    if (captured != null) {
                        onStreamCaptured(captured)
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                val crashed = detail?.didCrash() == true
                ServiceBridge.logger.log("WEB", "WebView renderer kapandı (crashed=$crashed). Aktivite yenileniyor.")
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this@BrowserActivity,
                            "Tarayıcı belleği yenilendi, sayfa kurtarılıyor...",
                            Toast.LENGTH_SHORT
                        ).show()
                        val restoreUrl = lastMainPageUrl
                        if (!restoreUrl.isNullOrBlank()) {
                            intent.putExtra(EXTRA_INITIAL_URL, restoreUrl)
                        }
                        recreate()
                    }
                }
                return true
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val targetUrl = request?.url?.toString() ?: return false
                // Subframes (video embeds, Turnstile/captcha widgets, CDNs) must never trigger main-page
                // redirect banners or be blocked simply for being cross-origin.
                if (!request.isForMainFrame) {
                    if (AdBlockEngine.shouldBlockSubframeNavigation(targetUrl, cachedAdBlockEnabled)) {
                        recordBlockedAndScheduleUi()
                        ServiceBridge.logger.log("WEB", "Alt çerçeve reklam/şüpheli adres engellendi: ${StreamSniffer.extractSafeUrlForLog(targetUrl)}")
                        return true
                    }
                    return false
                }

                val allowedUrl = allowedOnceUrl
                if (allowedUrl != null && allowedUrl == targetUrl) {
                    allowedOnceUrl = null
                    return false
                }

                val current = view?.url ?: lastMainPageUrl
                if (AdBlockEngine.shouldBlockNavigation(
                        targetUrl = targetUrl,
                        currentPageUrl = current,
                        adBlockEnabled = cachedAdBlockEnabled,
                        strictRedirectGuard = cachedStrictRedirectGuard,
                        isUserGesture = request.hasGesture(),
                        isRedirect = request.isRedirect
                    )
                ) {
                    recordBlockedAndScheduleUi()
                    ServiceBridge.logger.log("WEB", "Tarayıcı yönlendirme engellendi: ${StreamSniffer.extractSafeUrlForLog(targetUrl)} (gesture=${request.hasGesture()}, redirect=${request.isRedirect})")

                    val lower = targetUrl.trim().lowercase(Locale.US)
                    val isHttp = lower.startsWith("http://") || lower.startsWith("https://")
                    val targetHost = AdBlockEngine.extractHost(targetUrl)
                    val isAdLike = AdBlockEngine.isAdOrBettingDomain(targetHost) ||
                        AdBlockEngine.isCloakedAdRedirectPath(targetUrl)

                    if (isHttp && !isAdLike) {
                        runOnUiThread {
                            showRedirectBanner(targetUrl, targetHost ?: targetUrl, current)
                        }
                    } else {
                        runOnUiThread {
                            showThrottledToast("🛡️ Reklam / Bahis yönlendirmesi engellendi")
                        }
                    }
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                isCssVideoMaximized = false
                isInPageVideoControlActive = false
                isCinemaModeActive = false
                isTempChallengeCursorActive = false
                smartNavBootstrappedForCurrentPage = false
                lastMainPageTitle = null
                if (!url.isNullOrBlank() && url != "about:blank" && url != "about:srcdoc") {
                    lastMainPageUrl = url
                    if (!browserUrlEdit.hasFocus()) {
                        browserUrlEdit.setText(url)
                    }
                }
                browserToolbar.visibility = View.VISIBLE
                clearCapturedStreamsForNewPage()
                // No mid-load JS tampering (PRE_INJECT_GUARD_JS is intentionally removed)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val pageTitle = view?.title
                if (!url.isNullOrBlank() && url != "about:blank" && url != "about:srcdoc") {
                    lastMainPageUrl = url
                    lastMainPageTitle = pageTitle
                    if (!browserUrlEdit.hasFocus()) {
                        browserUrlEdit.setText(url)
                    }
                    try {
                        CookieManager.getInstance().flush()
                    } catch (_: Throwable) {
                    }
                }

                val isChallenge = BrowserIdentity.isChallengePageUrlOrTitle(url, pageTitle)
                if (isChallenge) {
                    enterChallengeCursorIfNeeded(url)
                    return
                }

                exitChallengeCursorIfNeeded()

                if (!url.isNullOrBlank() && url != "about:blank" && url != "about:srcdoc") {
                    checkMirrorBookmarkSwitch(url)
                    val token = ++pageFinishWatchRecordToken
                    recordCurrentPageWatchHistory()
                    uiHandler.postDelayed({
                        if (!isFinishing && !isDestroyed && token == pageFinishWatchRecordToken) {
                            recordCurrentPageWatchHistory()
                        }
                    }, 2500L)
                }
                if (view != null) {
                    if (cachedAdBlockEnabled) {
                        view.evaluateJavascript(AdBlockEngine.COSMETIC_HIDE_JS, null)
                    }
                    view.evaluateJavascript(AdBlockEngine.WEB_INPUT_BRIDGE_JS, null)
                    smartNavBootstrappedForCurrentPage = true
                    view.evaluateJavascript(BrowserSmartNav.SMART_NAV_BOOTSTRAP_JS, null)
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame != true) return
                val code = error?.errorCode ?: return
                if (code == -999 || code == -1) return
                val failedUrl = request.url?.toString() ?: return
                runOnUiThread {
                    showLoadErrorDialog(failedUrl, error.description?.toString() ?: "Bağlantı hatası ($code)")
                }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.parseColor("#0B0F17"))
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                lastMainPageTitle = title
                val curUrl = view?.url ?: lastMainPageUrl
                if (BrowserIdentity.isChallengePageUrlOrTitle(curUrl, title)) {
                    if (!isTempChallengeCursorActive) {
                        enterChallengeCursorIfNeeded(curUrl)
                    }
                } else if (isTempChallengeCursorActive &&
                    !title.isNullOrBlank() &&
                    !title.startsWith("http", ignoreCase = true)
                ) {
                    exitChallengeCursorIfNeeded()
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                return handlePopupWindow(view, isUserGesture, resultMsg)
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99) {
                    browserProgressBar.visibility = View.VISIBLE
                    browserProgressBar.progress = newProgress
                } else {
                    browserProgressBar.visibility = View.GONE
                }
                if (newProgress >= 65 && !smartNavBootstrappedForCurrentPage && view != null) {
                    val curUrl = view.url ?: lastMainPageUrl
                    val curTitle = view.title ?: lastMainPageTitle
                    if (!curUrl.isNullOrBlank() &&
                        curUrl != "about:blank" &&
                        curUrl != "about:srcdoc" &&
                        !BrowserIdentity.isChallengePageUrlOrTitle(curUrl, curTitle)
                    ) {
                        smartNavBootstrappedForCurrentPage = true
                        view.evaluateJavascript(BrowserSmartNav.SMART_NAV_BOOTSTRAP_JS, null)
                    }
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                if (customVideoView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customVideoView = view
                customVideoCallback = callback
                isInPageVideoControlActive = false
                cursorLayout.cursorEnabled = false
                fullscreenCursorLayout.cursorEnabled = false
                hideBanner()
                recordCurrentPageWatchHistory()

                // Hide browserMainContainer during fallback fullscreen video so Mali-T860 avoids double compositing
                browserMainContainer.visibility = View.GONE
                fullscreenCursorLayout.visibility = View.VISIBLE
                fullscreenVideoContainer.addView(
                    view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                fullscreenCursorLayout.requestFocus()
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    )
                showFullscreenHint("Tam Ekran · OK: Oynat/Duraklat · Menü: İmleç · Geri: Çık")
            }

            override fun onHideCustomView() {
                hideFullscreenVideo()
            }
        }
    }

    private fun enterChallengeCursorIfNeeded(url: String?) {
        ServiceBridge.logger.log(
            "WEB",
            "Doğrulama sayfası algılandı (JS enjeksiyonu atlandı): ${StreamSniffer.extractSafeUrlForLog(url)}"
        )
        if (browserSpeedDialPanel.visibility != View.VISIBLE && customVideoView == null) {
            if (currentNavMode == AppConfig.NAV_MODE_SMART_FOCUS) {
                isTempChallengeCursorActive = true
                cursorLayout.cursorEnabled = true
                cursorLayout.setCursorByRatio(0.5f, 0.45f)
                cursorLayout.requestFocus()
            }
            showModeHud(
                "🛡️ Doğrulama sayfası · Kutucuk varsa imleçle manuel tıklayın",
                durationMs = 5500L
            )
        }
    }

    private fun exitChallengeCursorIfNeeded() {
        if (isTempChallengeCursorActive) {
            isTempChallengeCursorActive = false
            applyNavModeUi(currentNavMode, resetSmartFocus = true)
        }
    }

    private fun destroyPopupProbe() {
        popupProbeCleanupRunnable?.let { uiHandler.removeCallbacks(it) }
        popupProbeCleanupRunnable = null
        val probe = activePopupProbe ?: return
        activePopupProbe = null
        try {
            probe.stopLoading()
            probe.destroy()
        } catch (_: Throwable) {
        }
    }

    private fun handleProposedPopupUrl(targetUrl: String, currentPageUrl: String?) {
        val lower = targetUrl.trim().lowercase(Locale.US)
        val isHttp = lower.startsWith("http://") || lower.startsWith("https://")
        val targetHost = AdBlockEngine.extractHost(targetUrl)

        if (!AdBlockEngine.shouldBlockNavigation(
                targetUrl = targetUrl,
                currentPageUrl = currentPageUrl,
                adBlockEnabled = cachedAdBlockEnabled,
                strictRedirectGuard = cachedStrictRedirectGuard,
                isUserGesture = true,
                isRedirect = false,
                isPopup = true
            )
        ) {
            if (isHttp && !isFinishing && !isDestroyed) {
                engineLoadUrl(targetUrl)
            }
            return
        }

        recordBlockedAndScheduleUi()
        ServiceBridge.logger.log(
            "WEB",
            "Popup / yeni sekme engellendi: ${StreamSniffer.extractSafeUrlForLog(targetUrl)}"
        )
        val isAdLike = AdBlockEngine.isAdOrBettingDomain(targetHost) ||
            AdBlockEngine.isCloakedAdRedirectPath(targetUrl)
        if (isHttp && !isAdLike) {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    showRedirectBanner(targetUrl, targetHost ?: targetUrl, currentPageUrl)
                }
            }
        } else {
            runOnUiThread {
                showThrottledToast("🛡️ Reklam açılır penceresi engellendi")
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun handlePopupWindow(
        view: WebView?,
        isUserGesture: Boolean,
        resultMsg: Message?
    ): Boolean {
        if (!isUserGesture || view == null) {
            recordBlockedAndScheduleUi()
            ServiceBridge.logger.log("WEB", "Otomatik popup pencere girişimi engellendi.")
            return false
        }

        val currentUrl = view.url ?: lastMainPageUrl
        val hit = try {
            view.hitTestResult
        } catch (_: Throwable) {
            null
        }
        val extraUrl = hit?.extra?.trim()
        if (!extraUrl.isNullOrEmpty() &&
            (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)
        ) {
            handleProposedPopupUrl(extraUrl, currentUrl)
            return false
        }

        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: run {
            recordBlockedAndScheduleUi()
            ServiceBridge.logger.log("WEB", "İsimsiz popup pencere engellendi.")
            return false
        }

        destroyPopupProbe()
        val probe = try {
            WebView(this).apply {
                settings.javaScriptEnabled = false
                settings.blockNetworkImage = true
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
            }
        } catch (_: Throwable) {
            recordBlockedAndScheduleUi()
            return false
        }
        activePopupProbe = probe
        val cleanup = Runnable {
            destroyPopupProbe()
        }
        popupProbeCleanupRunnable = cleanup
        uiHandler.postDelayed(cleanup, 3000L)

        var handled = false
        probe.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                val url = req?.url?.toString()
                if (!handled && !url.isNullOrBlank()) {
                    handled = true
                    destroyPopupProbe()
                    handleProposedPopupUrl(url, currentUrl)
                }
                return true
            }

            override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                if (!handled && !url.isNullOrBlank() && url != "about:blank") {
                    handled = true
                    destroyPopupProbe()
                    handleProposedPopupUrl(url, currentUrl)
                }
            }
        }
        transport.webView = probe
        resultMsg.sendToTarget()
        return true
    }

    private fun checkMirrorBookmarkSwitch(loadedUrl: String) {
        val bmId = lastLaunchedBookmarkId ?: return
        val bm = ServiceBridge.configRepository.currentBookmarks().firstOrNull { it.id == bmId } ?: return
        val oldHost = AdBlockEngine.extractHost(bm.url)
        val newHost = AdBlockEngine.extractHost(loadedUrl)
        if (AdBlockEngine.isLikelyMirrorDomainSwitch(oldHost, newHost)) {
            showMirrorUpdateBanner(bm.id, loadedUrl, newHost ?: loadedUrl)
        }
    }

    private fun showLoadErrorDialog(failedUrl: String, reason: String) {
        if (isFinishing || isDestroyed) return
        val now = SystemClock.uptimeMillis()
        if (now - lastErrorDialogMs < 2000L) return
        lastErrorDialogMs = now

        val host = AdBlockEngine.extractHost(failedUrl) ?: failedUrl
        val searchQuery = AdBlockEngine.registrableRoot(host)
            .substringBefore('.')
            .replace(Regex("[-_]?\\d+$"), "")
            .ifBlank { host }

        AlertDialog.Builder(this)
            .setTitle("Sayfa Yüklenemedi")
            .setMessage("Adres: $host\nSebep: $reason\n\nSite güncel alan adına taşınmış olabilir.")
            .setPositiveButton("🔎 Güncel Adresi Bul (Google)") { _, _ ->
                loadInput("$searchQuery güncel giriş adresi")
            }
            .setNeutralButton("↻ Yeniden Dene") { _, _ ->
                engineReload()
            }
            .setNegativeButton("🏠 Hızlı Giriş") { _, _ ->
                showSpeedDial(true)
            }
            .show()
    }

    private fun launchVoiceSearch(prompt: String, targetEdit: EditText? = null) {
        voiceTargetEditRef = targetEdit?.let { WeakReference(it) }
        val intent = Intent(this, VoiceCaptureActivity::class.java).apply {
            putExtra(VoiceCaptureActivity.EXTRA_FOR_IME, false)
            putExtra(VoiceCaptureActivity.EXTRA_AUTO_SUBMIT, targetEdit == null)
            putExtra(VoiceCaptureActivity.EXTRA_PROMPT, prompt)
        }
        voiceLauncher.launch(intent)
    }

    private fun showWebInputDialog(initialText: String, hintText: String, inputType: String = "text") {
        activeInputDialog?.dismiss()
        val lowerType = inputType.lowercase(Locale.US)
        val isPassword = lowerType.contains("password")
        val isUrl = lowerType.contains("url") || lowerType.contains("email")

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 8)
        }
        val input = EditText(this).apply {
            hint = hintText.ifBlank {
                if (isUrl) "Adres veya e-posta..." else "Film / dizi adı veya metin..."
            }
            setText(initialText)
            setSingleLine()
            this.inputType = when {
                isPassword -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                isUrl -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            }
            setSelection(text.length)
        }
        container.addView(input)

        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 4)
        }
        val voiceBtn = Button(this).apply {
            text = "🎤 Sesle Yaz"
            isAllCaps = false
            setOnClickListener {
                launchVoiceSearch("Sayfa Kutusu İçin Konuşun", targetEdit = input)
            }
        }
        quickRow.addView(voiceBtn)

        if (!isPassword && !isUrl) {
            val chips = listOf("izle", "türkçe dublaj", "altyazılı", "1080p")
            for (chip in chips) {
                val chipBtn = Button(this).apply {
                    text = chip
                    isAllCaps = false
                    setOnClickListener {
                        val cur = input.text.toString().trim()
                        val updated = if (cur.isEmpty()) chip else "$cur $chip"
                        input.setText(updated)
                        input.setSelection(updated.length)
                    }
                }
                quickRow.addView(chipBtn)
            }
        }
        container.addView(quickRow)

        val kbBtn = Button(this).apply {
            text = "⌨️ Kumandan Sesli Klavyeyi Seç"
            isAllCaps = false
            setOnClickListener { KeyboardSetupHelper.activateOrOpenSettings(this@BrowserActivity) }
        }
        container.addView(kbBtn)

        val dlg = AlertDialog.Builder(this)
            .setTitle("Sayfa İçi Yazı / Arama")
            .setView(container)
            .setPositiveButton("Yaz ve Ara (Enter)") { _, _ ->
                injectTextIntoWebView(input.text.toString(), submit = true)
            }
            .setNeutralButton("Sadece Yaz") { _, _ ->
                injectTextIntoWebView(input.text.toString(), submit = false)
            }
            .setNegativeButton("Kapat", null)
            .create()
        activeInputDialog = dlg
        dlg.show()
        input.requestFocus()
        uiHandler.postDelayed({
            try {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            } catch (_: Throwable) {
            }
        }, 120L)
    }

    private fun injectTextIntoWebView(text: String, submit: Boolean) {
        if (browserSpeedDialPanel.visibility == View.VISIBLE) {
            showSpeedDial(false)
        }
        runFillInput(text, submit) { res ->
            if (res == "false" || res == null) {
                Toast.makeText(
                    this,
                    "Sayfada aktif metin kutusu bulunamadı; önce imleçle arama kutusuna tıklayın.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun hideFullscreenVideo(): Boolean {
        val v = customVideoView ?: return false
        fullscreenVideoContainer.removeView(v)
        fullscreenCursorLayout.cursorEnabled = false
        fullscreenCursorLayout.visibility = View.GONE
        fullscreenHintText.visibility = View.GONE
        uiHandler.removeCallbacks(hideFullscreenHintRunnable)

        browserMainContainer.visibility = View.VISIBLE
        customVideoView = null
        try {
            customVideoCallback?.onCustomViewHidden()
        } catch (_: Throwable) {
        }
        customVideoCallback = null
        applyNavModeUi(currentNavMode, resetSmartFocus = false)
        if (browserSpeedDialPanel.visibility != View.VISIBLE) {
            focusContentArea()
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        return true
    }

    private fun showFullscreenHint(text: String) {
        fullscreenHintText.text = text
        fullscreenHintText.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideFullscreenHintRunnable)
        uiHandler.postDelayed(hideFullscreenHintRunnable, 3500L)
    }

    private fun showModeHud(text: String, durationMs: Long = 2600L) {
        browserModeHudBadge.text = text
        browserModeHudBadge.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideModeHudRunnable)
        uiHandler.postDelayed(hideModeHudRunnable, durationMs)
    }

    private fun setupRedirectBanner() {
        btnAllowRedirect.setOnClickListener {
            when (bannerMode) {
                BannerMode.REDIRECT_BLOCKED -> {
                    val url = pendingBlockedUrl
                    val referer = pendingBlockedReferer
                    hideBanner()
                    if (!url.isNullOrBlank()) {
                        allowedOnceUrl = url
                        loadUrlWithReferer(url, referer)
                    }
                }
                BannerMode.MIRROR_UPDATE -> {
                    val bmId = pendingMirrorBookmarkId
                    val newUrl = pendingMirrorNewUrl
                    hideBanner()
                    if (bmId != null && !newUrl.isNullOrBlank()) {
                        val updated = ServiceBridge.configRepository.updateBookmarkUrl(bmId, newUrl)
                        if (updated != null) {
                            Toast.makeText(
                                this,
                                "✅ Kısayol güncellendi: ${AdBlockEngine.extractHost(updated.url)}",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
                BannerMode.NONE -> hideBanner()
            }
        }
        btnDismissRedirect.setOnClickListener {
            hideBanner()
            cursorLayout.requestFocus()
        }
    }

    private fun showRedirectBanner(targetUrl: String, hostLabel: String, referer: String?) {
        bannerMode = BannerMode.REDIRECT_BLOCKED
        pendingBlockedUrl = targetUrl
        pendingBlockedReferer = referer
        pendingMirrorBookmarkId = null
        pendingMirrorNewUrl = null
        btnAllowRedirect.text = "Yine de Aç"
        blockedRedirectText.text = "🛡️ Dış yönlendirme engellendi: $hostLabel"
        blockedRedirectBar.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideRedirectBannerRunnable)
        uiHandler.postDelayed(hideRedirectBannerRunnable, 8000L)
    }

    private fun showMirrorUpdateBanner(bookmarkId: String, newUrl: String, newHost: String) {
        bannerMode = BannerMode.MIRROR_UPDATE
        pendingMirrorBookmarkId = bookmarkId
        pendingMirrorNewUrl = newUrl
        pendingBlockedUrl = null
        pendingBlockedReferer = null
        btnAllowRedirect.text = "⭐ Kısayolu Güncelle"
        blockedRedirectText.text = "🔄 Site yeni adrese taşındı ($newHost). Hızlı Giriş kısayolu güncellensin mi?"
        blockedRedirectBar.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideRedirectBannerRunnable)
        uiHandler.postDelayed(hideRedirectBannerRunnable, 12_000L)
    }

    private fun hideBanner() {
        uiHandler.removeCallbacks(hideRedirectBannerRunnable)
        bannerMode = BannerMode.NONE
        pendingBlockedUrl = null
        pendingBlockedReferer = null
        pendingMirrorBookmarkId = null
        pendingMirrorNewUrl = null
        blockedRedirectBar.visibility = View.GONE
    }

    private fun recordBlockedAndScheduleUi() {
        blockedCount.incrementAndGet()
        if (!guardRefreshScheduled) {
            guardRefreshScheduled = true
            uiHandler.postDelayed(refreshGuardRunnable, 400L)
        }
    }

    private fun setupToolbarActions() {
        findViewById<Button>(R.id.btnNavBack).setOnClickListener {
            if (browserSpeedDialPanel.visibility == View.VISIBLE) {
                finish()
            } else if (isCssVideoMaximized) {
                isCssVideoMaximized = false
                runExitMaximizeVideo()
            } else if (engineCanGoBack()) {
                engineGoBack()
            } else {
                showSpeedDial(true)
            }
        }
        findViewById<Button>(R.id.btnNavForward).setOnClickListener {
            if (engineCanGoForward()) engineGoForward()
        }
        findViewById<Button>(R.id.btnNavReload).setOnClickListener {
            showSpeedDial(false)
            engineReload()
        }
        findViewById<Button>(R.id.btnNavHome).setOnClickListener {
            showSpeedDial(true)
        }
        btnUrlGo.setOnClickListener {
            lastLaunchedBookmarkId = null
            loadInput(browserUrlEdit.text.toString())
        }
        btnVoiceSearch.setOnClickListener {
            launchVoiceSearch("Sesli Site veya Film/Dizi Ara")
        }
        browserUrlEdit.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                lastLaunchedBookmarkId = null
                loadInput(browserUrlEdit.text.toString())
                true
            } else {
                false
            }
        }
        findViewById<Button>(R.id.btnBookmarkStar).setOnClickListener {
            val currentUrl = engineCurrentUrl() ?: browserUrlEdit.text.toString()
            if (currentUrl.isBlank() || currentUrl == "about:blank") {
                showBookmarkDialog(null)
            } else {
                val title = engineCurrentTitle()?.trim().takeUnless { it.isNullOrBlank() }
                    ?: AdBlockEngine.extractHost(currentUrl)
                    ?: "Site"
                showBookmarkDialog(null, defaultTitle = title, defaultUrl = currentUrl)
            }
        }
        btnToggleNavMode.setOnClickListener {
            toggleNavMode(preservePosition = true)
        }
        btnToggleAdBlock.setOnClickListener {
            val updated = ServiceBridge.configRepository.updateConfig {
                it.copy(adBlockEnabled = !it.adBlockEnabled)
            }
            geckoBridge?.applyAdBlockConfig(updated.adBlockEnabled)
            Toast.makeText(
                this,
                if (updated.adBlockEnabled) "Reklam Engelleyici: AÇIK" else "Reklam Engelleyici: KAPALI",
                Toast.LENGTH_SHORT
            ).show()
        }
        btnToggleRedirectGuard.setOnClickListener {
            val updated = ServiceBridge.configRepository.updateConfig {
                it.copy(strictRedirectGuard = !it.strictRedirectGuard)
            }
            Toast.makeText(
                this,
                if (updated.strictRedirectGuard) "Yönlendirme Koruması: AÇIK" else "Yönlendirme Koruması: KAPALI",
                Toast.LENGTH_SHORT
            ).show()
        }
        btnToggleUa.setOnClickListener {
            val updated = ServiceBridge.configRepository.updateConfig {
                it.copy(desktopUserAgent = !it.desktopUserAgent)
            }
            applyUserAgent(updated.desktopUserAgent)
            val msg = if (isUsingGecko()) {
                if (updated.desktopUserAgent) {
                    "Masaüstü Firefox kimliği açık"
                } else {
                    "Orijinal Firefox kimliği (Önerilen)"
                }
            } else {
                if (updated.desktopUserAgent) {
                    "Masaüstü kimliği açık (Cloudflare döngüsü yaparsa kapatın)"
                } else {
                    "Orijinal WebView kimliği (Önerilen)"
                }
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            if (browserSpeedDialPanel.visibility != View.VISIBLE) {
                engineReload()
            }
        }
        btnMaximizeVideo.setOnClickListener {
            toggleCinemaMode()
        }
        btnPlayNative.setOnClickListener {
            val best = bestCapturedStream()
            if (best != null) {
                launchNativePlayer(best)
            } else {
                showThrottledToast("Bu sayfada henüz yayın akışı yakalanmadı; önce videoyu başlatın.")
            }
        }
        btnPlayNative.setOnLongClickListener {
            showCapturedStreamsDialog()
            true
        }
        btnBrowserMenu.setOnClickListener {
            showBrowserToolsMenu()
        }
        findViewById<Button>(R.id.btnCloseBrowser).setOnClickListener {
            finish()
        }
    }

    private fun setupStreamBanner() {
        btnStreamOpenNow.setOnClickListener {
            uiHandler.removeCallbacks(autoOpenNativeRunnable)
            val best = bestCapturedStream()
            if (best != null) {
                launchNativePlayer(best)
            }
        }
        btnStreamDismiss.setOnClickListener {
            uiHandler.removeCallbacks(autoOpenNativeRunnable)
            streamDismissedForPageUrl = lastMainPageUrl
            streamDetectedBar.visibility = View.GONE
            focusContentArea()
            showModeHud("Tarayıcıda kalındı · Üstteki '▶ Oynat' ile istediğiniz an açabilirsiniz")
        }
    }

    private fun clearCapturedStreamsForNewPage() {
        uiHandler.removeCallbacks(autoOpenNativeRunnable)
        synchronized(capturedStreamsLock) {
            capturedStreams.clear()
            capturedSubtitles.clear()
        }
        latestStream = null
        autoOpenedForStreamUrl = null
        streamDismissedForPageUrl = null
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                btnPlayNative.visibility = View.GONE
                streamDetectedBar.visibility = View.GONE
            }
        }
    }

    private fun onStreamCaptured(stream: StreamSniffer.CapturedStream) {
        val updatedBest: StreamSniffer.CapturedStream
        val shouldNotify: Boolean
        synchronized(capturedStreamsLock) {
            val prev = capturedStreams[stream.url]
            if (prev != null && prev.score >= stream.score) {
                return
            }
            capturedStreams[stream.url] = stream
            updatedBest = capturedStreams.values.maxByOrNull { it.score } ?: stream
            val prevLatest = latestStream
            shouldNotify = (prevLatest == null || prevLatest.url != updatedBest.url && updatedBest.score >= prevLatest.score)
            latestStream = updatedBest
        }
        if (!shouldNotify) return

        ServiceBridge.logger.log(
            "STREAM",
            "Yakalandı [${updatedBest.kind.name}] score=${updatedBest.score} host=${StreamSniffer.extractSafeUrlForLog(updatedBest.url)} hdrs=[${StreamSniffer.redactHeadersForLog(updatedBest.headers)}]"
        )

        runOnUiThread {
            if (isFinishing || isDestroyed || isNativePlayerLaunching) return@runOnUiThread
            btnPlayNative.visibility = View.VISIBLE
            btnPlayNative.text = "▶ Oynat"
            val curPage = lastMainPageUrl.orEmpty()
            val shouldAuto = (cachedAutoNativePlayer && StreamSniffer.shouldAutoOpenStream(updatedBest)) || forceAutoOpenAfterRefresh
            if (!forceAutoOpenAfterRefresh && streamDismissedForPageUrl == curPage) return@runOnUiThread
            val autoText = if (shouldAuto) {
                "Donanım oynatıcıda açılıyor... (${updatedBest.kind.name})"
            } else {
                "Donanım oynatıcıda açmak için tıklayın (${updatedBest.kind.name})"
            }
            streamDetectedText.text = "🎬 ${updatedBest.hostLabel} yayını yakalandı · $autoText"
            streamDetectedBar.visibility = View.VISIBLE
            if (shouldAuto && autoOpenedForStreamUrl != updatedBest.url) {
                uiHandler.removeCallbacks(autoOpenNativeRunnable)
                uiHandler.postDelayed(autoOpenNativeRunnable, if (forceAutoOpenAfterRefresh) 450L else 1100L)
            }
        }
    }

    private fun bestCapturedStream(): StreamSniffer.CapturedStream? {
        synchronized(capturedStreamsLock) {
            return capturedStreams.values.maxByOrNull { it.score } ?: latestStream
        }
    }

    private fun launchNativePlayer(stream: StreamSniffer.CapturedStream) {
        if (isNativePlayerLaunching || isFinishing || isDestroyed) return
        isNativePlayerLaunching = true
        autoOpenedForStreamUrl = stream.url
        forceAutoOpenAfterRefresh = false
        uiHandler.removeCallbacks(autoOpenNativeRunnable)
        streamDetectedBar.visibility = View.GONE

        // Stop duplicate segment downloading and decoding inside the browser while ExoPlayer plays
        try {
            runPauseAllMedia()
        } catch (_: Throwable) {
        }
        if (isGeckoFullscreen) {
            geckoBridge?.exitFullScreen()
        }
        if (customVideoView != null) {
            hideFullscreenVideo()
        }

        val curPage = lastMainPageUrl ?: engineCurrentUrl() ?: ""
        val pageTitle = engineCurrentTitle()?.trim()
            ?.takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }
            ?: stream.hostLabel
        val siteName = resolveCurrentSiteName(curPage)
        val (allStreams, subs) = synchronized(capturedStreamsLock) {
            capturedStreams.values.sortedByDescending { it.score } to capturedSubtitles.values.toList()
        }

        try {
            runFindEpisodes { rawLinks ->
                if (isFinishing || isDestroyed) {
                    isNativePlayerLaunching = false
                    return@runFindEpisodes
                }
                val epLinks = BrowserSmartNav.parseEpisodeLinksResult(rawLinks)
                val intent = NativePlayerActivity.createIntent(
                    context = this,
                    stream = stream,
                    allStreams = allStreams.ifEmpty { listOf(stream) },
                    subtitles = subs,
                    pageUrl = curPage,
                    nextEpisodeUrl = epLinks.nextUrl,
                    title = pageTitle,
                    siteName = siteName
                )
                geckoBridge?.setActive(false)
                playerLauncher.launch(intent)
            }
        } catch (_: Throwable) {
            val intent = NativePlayerActivity.createIntent(
                context = this,
                stream = stream,
                allStreams = allStreams.ifEmpty { listOf(stream) },
                subtitles = subs,
                pageUrl = curPage,
                nextEpisodeUrl = null,
                title = pageTitle,
                siteName = siteName
            )
            geckoBridge?.setActive(false)
            playerLauncher.launch(intent)
        }
    }

    private fun showCapturedStreamsDialog() {
        val list = synchronized(capturedStreamsLock) {
            capturedStreams.values.sortedByDescending { it.score }
        }
        if (list.isEmpty()) {
            Toast.makeText(this, "Bu sayfada henüz yayın akışı yakalanmadı.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = list.mapIndexed { idx, s ->
            val shortUrl = s.url.substringAfter("://").take(46)
            "${idx + 1}. [${s.kind.name}] ${s.hostLabel} — $shortUrl"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Yakalanan Yayın Akışları (${list.size})")
            .setItems(labels) { _, which ->
                launchNativePlayer(list[which])
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun resolveCurrentSiteName(currentUrl: String): String {
        val host = AdBlockEngine.extractHost(currentUrl) ?: "Web"
        val bmSite = lastLaunchedBookmarkId?.let { id ->
            ServiceBridge.configRepository.currentBookmarks().firstOrNull { it.id == id }?.title
        }
        return bmSite ?: host.removePrefix("www.").substringBefore('.')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
    }

    private fun toggleCinemaMode() {
        if (browserSpeedDialPanel.visibility == View.VISIBLE) {
            showThrottledToast("Önce bir video sayfası açın.")
            return
        }
        val best = bestCapturedStream()
        if (best != null) {
            launchNativePlayer(best)
            return
        }
        if (isCinemaModeActive || isCssVideoMaximized) {
            exitCinemaMode(showHud = true)
            return
        }
        isCinemaModeActive = true
        browserToolbar.visibility = View.GONE

        runMaximizeVideo { res ->
            val mode = BrowserSmartNav.unwrapJsString(res)
            isCssVideoMaximized = (mode == "css")
            if (mode == "none") {
                runFocusPlayer { focusRes ->
                    val parsed = BrowserSmartNav.parseActivateResult(focusRes)
                    if (parsed.isPlayer) {
                        lastSmartFocusXRatio = parsed.xRatio
                        lastSmartFocusYRatio = parsed.yRatio
                        val targetView = activeEngineView()
                        cursorLayout.dispatchTapAtRatio(targetView, parsed.xRatio, parsed.yRatio)
                        targetView.requestFocus()
                        isInPageVideoControlActive = true
                        showModeHud("Tam Ekran · OK: Oynat/Duraklat · ◀/▶: ±10 sn · Geri: Çık")
                    } else {
                        isCinemaModeActive = false
                        browserToolbar.visibility = View.VISIBLE
                        showThrottledToast("Sayfada oynatılan video veya oynatıcı çerçevesi bulunamadı.")
                    }
                }
            } else {
                activeEngineView().requestFocus()
                isInPageVideoControlActive = true
                showModeHud("Tam Ekran · OK: Oynat/Duraklat · ◀/▶: ±10 sn · Geri: Çık")
            }
        }
    }

    private fun exitCinemaMode(showHud: Boolean) {
        isCinemaModeActive = false
        isInPageVideoControlActive = false
        if (isCssVideoMaximized) {
            isCssVideoMaximized = false
            runExitMaximizeVideo()
        }
        if (browserSpeedDialPanel.visibility != View.VISIBLE) {
            browserToolbar.visibility = View.VISIBLE
            focusContentArea()
        }
        if (showHud) {
            showModeHud("Tam ekran kapatıldı")
        }
    }

    private fun recordCurrentPageWatchHistory() {
        val currentUrl = engineCurrentUrl() ?: lastMainPageUrl ?: return
        val pageTitle = engineCurrentTitle()?.trim()
        if (!ConfigJsonCodec.shouldRecordWatchHistory(currentUrl, pageTitle)) return

        val host = AdBlockEngine.extractHost(currentUrl) ?: "Web"
        val siteName = resolveCurrentSiteName(currentUrl)
        val displayTitle = pageTitle
            ?.takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }
            ?: host
        ServiceBridge.configRepository.recordWatchHistory(
            url = currentUrl,
            title = displayTitle,
            siteName = siteName
        )
    }

    private fun toggleNavMode(preservePosition: Boolean) {
        isTempChallengeCursorActive = false
        val updated = ServiceBridge.configRepository.updateConfig { cfg ->
            val nextMode = if (cfg.browserNavMode == AppConfig.NAV_MODE_SMART_FOCUS) {
                AppConfig.NAV_MODE_CURSOR
            } else {
                AppConfig.NAV_MODE_SMART_FOCUS
            }
            cfg.copy(browserNavMode = nextMode)
        }
        if (preservePosition && browserSpeedDialPanel.visibility != View.VISIBLE && !isAnyFullscreen()) {
            if (updated.browserNavMode == AppConfig.NAV_MODE_CURSOR) {
                cursorLayout.setCursorByRatio(lastSmartFocusXRatio, lastSmartFocusYRatio)
            } else {
                val (xr, yr) = cursorLayout.currentRatios()
                lastSmartFocusXRatio = xr
                lastSmartFocusYRatio = yr
                runSmartFocusNear(xr, yr)
            }
        }
        showModeHud(
            if (updated.browserNavMode == AppConfig.NAV_MODE_SMART_FOCUS) {
                "🎮 Akıllı Odak Modu (Basılı OK: İmleç)"
            } else {
                "↗️ Hassas İmleç Modu (Basılı OK: Akıllı Odak)"
            }
        )
    }

    private fun showBrowserToolsMenu() {
        val cfg = ServiceBridge.configRepository.currentConfig()
        val speedName = when (cfg.cursorSpeedMode) {
            0 -> "Hassas"
            2 -> "Hızlı"
            else -> "Dengeli"
        }
        val navName = if (cfg.browserNavMode == AppConfig.NAV_MODE_SMART_FOCUS) {
            "Akıllı Odak"
        } else {
            "Hassas İmleç"
        }
        val streamCount = synchronized(capturedStreamsLock) { capturedStreams.size }
        val usingGecko = isUsingGecko()
        val diagBadge = if (usingGecko) {
            "🔍 Robot Doğrulama & Motor Teşhisi (${GeckoRuntimeHost.geckoMajorLabel()})"
        } else if (BrowserIdentity.isWebViewOutdated(installedWebViewMajor)) {
            "🔍 Robot Doğrulama & Motor Teşhisi ($installedWebViewLabel ⚠️)"
        } else {
            "🔍 Robot Doğrulama & Motor Teşhisi ($installedWebViewLabel)"
        }
        val engineBadge = if (usingGecko) {
            "🦊 Tarayıcı Motoru: Firefox 153 ESR (Sistem WebView'e Geç)"
        } else {
            "🌐 Tarayıcı Motoru: Sistem WebView (Firefox 153 ESR'ye Geç)"
        }
        val uaBadge = if (usingGecko) {
            "🌐 Tarayıcı Kimliği: ${if (cfg.desktopUserAgent) "Masaüstü Firefox" else "Orijinal Firefox (Önerilen)"}"
        } else {
            "🌐 Tarayıcı Kimliği: ${if (cfg.desktopUserAgent) "Masaüstü (Aynı Chrome)" else "Orijinal WebView (Önerilen)"}"
        }
        val items = arrayOf(
            diagBadge,
            engineBadge,
            "🎬 Yerel Donanım Oynatıcı (${if (streamCount > 0) "$streamCount akış yakalandı" else "Henüz yok"})",
            "⚡ Otomatik Donanım Oynatıcı: ${if (cfg.autoNativePlayer) "AÇIK (Önerilen)" else "KAPALI"}",
            "📦 Tampon Testi & Profil (Şu an: ${cfg.playerBufferMb} MB)",
            "🎮 Gezinme Modunu Değiştir ($navName)",
            "🔒 Yönlendirme Koruması: ${if (cfg.strictRedirectGuard) "AÇIK" else "KAPALI"}",
            uaBadge,
            "⛶ Sayfada Videoyu Büyüt",
            "🎤 Sesle Film / Dizi Ara",
            "⌨️ Sayfa İçi Metin / Arama Yaz",
            "⌨️ Kumandan Sesli Klavyeyi Seç",
            "🔍 Sayfa Boyutu (Şu an: %${cfg.browserZoomPercent})",
            "↗️ İmleç Hızı (Şu an: $speedName)",
            "🧹 Çerez & Önbelleği Temizle (Cloudflare Döngüsü)",
            "📥 Önerilen İzleme Kısayollarını Geri Yükle"
        )
        AlertDialog.Builder(this)
            .setTitle("Tarayıcı Araçları")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showBrowserDiagnosticsDialog(cfg)
                    1 -> {
                        val nextEngine = if (usingGecko) AppConfig.ENGINE_WEBVIEW else AppConfig.ENGINE_GECKO
                        ServiceBridge.configRepository.updateConfig { it.copy(browserEngine = nextEngine) }
                        if (browserSpeedDialPanel.visibility == View.VISIBLE) {
                            intent.removeExtra(EXTRA_INITIAL_URL)
                        } else {
                            val resumeUrl = engineCurrentUrl() ?: lastMainPageUrl
                            if (!resumeUrl.isNullOrBlank() && resumeUrl != "about:blank") {
                                intent.putExtra(EXTRA_INITIAL_URL, resumeUrl)
                            }
                        }
                        Toast.makeText(
                            this,
                            if (nextEngine == AppConfig.ENGINE_GECKO) {
                                "🦊 Gömülü Firefox 153 ESR motoruna geçiliyor..."
                            } else {
                                "🌐 Sistem WebView (yedek) motoruna geçiliyor..."
                            },
                            Toast.LENGTH_SHORT
                        ).show()
                        recreate()
                    }
                    2 -> showCapturedStreamsDialog()
                    3 -> {
                        val updated = ServiceBridge.configRepository.updateConfig {
                            it.copy(autoNativePlayer = !it.autoNativePlayer)
                        }
                        Toast.makeText(
                            this,
                            if (updated.autoNativePlayer) "Otomatik Yerel Oynatıcı: AÇIK" else "Otomatik Yerel Oynatıcı: KAPALI",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    4 -> BufferDialogHelper.showTestAndPickerDialog(this)
                    5 -> toggleNavMode(preservePosition = true)
                    6 -> {
                        val updated = ServiceBridge.configRepository.updateConfig {
                            it.copy(strictRedirectGuard = !it.strictRedirectGuard)
                        }
                        Toast.makeText(
                            this,
                            if (updated.strictRedirectGuard) "Yönlendirme Koruması: AÇIK" else "Yönlendirme Koruması: KAPALI",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    7 -> {
                        val updated = ServiceBridge.configRepository.updateConfig {
                            it.copy(desktopUserAgent = !it.desktopUserAgent)
                        }
                        applyUserAgent(updated.desktopUserAgent)
                        val msg = if (isUsingGecko()) {
                            if (updated.desktopUserAgent) "Masaüstü Firefox kimliği açık" else "Orijinal Firefox kimliği (Önerilen)"
                        } else {
                            if (updated.desktopUserAgent) {
                                "Masaüstü kimliği açık (Cloudflare döngüsü yaparsa kapatın)"
                            } else {
                                "Orijinal WebView kimliği (Önerilen)"
                            }
                        }
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                        if (browserSpeedDialPanel.visibility != View.VISIBLE) engineReload()
                    }
                    8 -> toggleCinemaMode()
                    9 -> launchVoiceSearch("Sesli Site veya Film/Dizi Ara")
                    10 -> showWebInputDialog("", "", "text")
                    11 -> KeyboardSetupHelper.activateOrOpenSettings(this)
                    12 -> {
                        val nextZoom = when (cfg.browserZoomPercent) {
                            100 -> 115
                            115 -> 130
                            130 -> 150
                            else -> 100
                        }
                        ServiceBridge.configRepository.updateConfig { it.copy(browserZoomPercent = nextZoom) }
                        Toast.makeText(this, "Sayfa boyutu: %$nextZoom", Toast.LENGTH_SHORT).show()
                    }
                    13 -> {
                        val nextSpeed = (cfg.cursorSpeedMode + 1) % 3
                        val name = when (nextSpeed) {
                            0 -> "Hassas"
                            2 -> "Hızlı"
                            else -> "Dengeli"
                        }
                        ServiceBridge.configRepository.updateConfig { it.copy(cursorSpeedMode = nextSpeed) }
                        Toast.makeText(this, "İmleç hızı: $name", Toast.LENGTH_SHORT).show()
                    }
                    14 -> {
                        try {
                            webView?.clearCache(true)
                            webView?.clearHistory()
                            CookieManager.getInstance().removeAllCookies(null)
                            CookieManager.getInstance().flush()
                        } catch (_: Throwable) {
                        }
                        if (isUsingGecko()) {
                            geckoBridge?.clearData {
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        Toast.makeText(
                                            this,
                                            "✅ Firefox 153 ESR çerez ve önbelleği temizlendi.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        } else {
                            GeckoRuntimeHost.clearStorageIfInitialized()
                            Toast.makeText(this, "✅ Tarayıcı önbelleği ve çerezler temizlendi.", Toast.LENGTH_SHORT).show()
                        }
                    }
                    15 -> {
                        val added = ServiceBridge.configRepository.restoreDefaultBookmarks()
                        Toast.makeText(
                            this,
                            if (added > 0) "✅ $added izleme kısayolu eklendi." else "Tüm önerilen kısayollar zaten mevcut.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showBrowserDiagnosticsDialog(cfg: AppConfig) {
        Toast.makeText(this, "🔍 TV tarayıcı, saat ve uyumluluk teşhisi yapılıyor...", Toast.LENGTH_SHORT).show()
        val usingGeckoNow = isUsingGecko()
        val geckoVerNow = if (usingGeckoNow) GeckoRuntimeHost.geckoVersionString() else null
        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                BrowserDiagnostics.collectLive(
                    context = applicationContext,
                    desktopUaEnabled = cfg.desktopUserAgent,
                    adBlockEnabled = cfg.adBlockEnabled,
                    usingGeckoEngine = usingGeckoNow,
                    geckoVersion = geckoVerNow
                )
            }
            if (isFinishing || isDestroyed) return@launch
            val builder = AlertDialog.Builder(this@BrowserActivity)
                .setTitle("🔍 Robot Doğrulama & Motor Teşhisi")
                .setMessage(report.summaryText)
                .setPositiveButton("Tamam", null)
            if (report.needsCompatRepair) {
                builder.setNeutralButton("🔧 Hızlandır / Onar'ı Aç") { _, _ ->
                    val intent = Intent(this@BrowserActivity, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_INITIAL_TAB, 2)
                    }
                    startActivity(intent)
                }
            }
            builder.show()
        }
    }

    private fun setupSpeedDial() {
        speedDialHistoryAdapter = WatchHistoryAdapter(
            onItemClick = { item ->
                lastLaunchedBookmarkId = null
                loadInput(item.url)
            },
            onItemLongClick = { item -> showWatchHistoryDialog(item) }
        )
        speedDialHistoryRv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        speedDialHistoryRv.adapter = speedDialHistoryAdapter
        speedDialHistoryRv.itemAnimator = null
        speedDialHistoryRv.nextFocusDownId = R.id.speedDialRecyclerView

        speedDialAdapter = BookmarkAdapter(
            showAddCard = false,
            onBookmarkClick = { bm ->
                lastLaunchedBookmarkId = bm.id
                loadInput(bm.url)
            },
            onBookmarkLongClick = { bm -> showBookmarkOptions(bm) },
            onAddClick = { showBookmarkDialog(null) }
        )
        val rv = findViewById<RecyclerView>(R.id.speedDialRecyclerView)
        rv.layoutManager = GridLayoutManager(this, 4)
        rv.adapter = speedDialAdapter

        findViewById<Button>(R.id.btnSpeedDialVoice).setOnClickListener {
            launchVoiceSearch("Film, Dizi veya Site Adı Söyleyin")
        }
        findViewById<Button>(R.id.btnSpeedDialAdd).setOnClickListener {
            showBookmarkDialog(null)
        }
    }

    private fun showWatchHistoryDialog(item: WatchHistoryItem) {
        AlertDialog.Builder(this)
            .setTitle(item.title)
            .setItems(
                arrayOf(
                    "▶️ Kaldığım Yerden Aç",
                    "🗑️ Listeden Kaldır",
                    "🧹 Tüm Geçmişi Temizle"
                )
            ) { _, which ->
                when (which) {
                    0 -> {
                        lastLaunchedBookmarkId = null
                        loadInput(item.url)
                    }
                    1 -> {
                        ServiceBridge.configRepository.removeWatchHistory(item.url)
                        Toast.makeText(this, "İzleme geçmişinden kaldırıldı.", Toast.LENGTH_SHORT).show()
                    }
                    2 -> {
                        ServiceBridge.configRepository.clearWatchHistory()
                        Toast.makeText(this, "Tüm izleme geçmişi temizlendi.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun observeBrowserConfig() {
        lifecycleScope.launch {
            ServiceBridge.configRepository.config.collectLatest { cfg ->
                cachedAdBlockEnabled = cfg.adBlockEnabled
                cachedStrictRedirectGuard = cfg.strictRedirectGuard
                cachedAutoNativePlayer = cfg.autoNativePlayer
                if (isUsingGecko()) {
                    geckoBridge?.applyZoom(cfg.browserZoomPercent)
                    geckoBridge?.applyAdBlockConfig(cfg.adBlockEnabled)
                } else {
                    webView?.settings?.textZoom = cfg.browserZoomPercent
                }
                cursorLayout.speedMode = cfg.cursorSpeedMode
                fullscreenCursorLayout.speedMode = cfg.cursorSpeedMode
                val navChanged = currentNavMode != cfg.browserNavMode
                currentNavMode = cfg.browserNavMode
                applyNavModeUi(cfg.browserNavMode, resetSmartFocus = navChanged)
                refreshGuardButtons()
            }
        }
        lifecycleScope.launch {
            ServiceBridge.configRepository.watchHistory.collectLatest { history ->
                speedDialHistoryAdapter.submitList(history)
                speedDialHistoryContainer.visibility = if (history.isEmpty()) View.GONE else View.VISIBLE
            }
        }
        lifecycleScope.launch {
            ServiceBridge.configRepository.bookmarks.collectLatest { list ->
                speedDialAdapter.submitList(list)
            }
        }
        lifecycleScope.launch {
            ServiceBridge.localServerUrl.collectLatest { url ->
                val engineNote = if (isUsingGecko()) "🦊 Firefox 153 ESR" else "🌐 Sistem WebView"
                browserWebHintText.text = if (url != null) {
                    "$engineNote · Bir bölümde video başladığında otomatik Donanım Oynatıcıda açılır. OK basılı tutarak Akıllı Odak ↔ İmleç geçebilirsiniz. Web: $url"
                } else {
                    "$engineNote · Film/dizi bölümlerinde yayın yakalandığında otomatik olarak Donanım Oynatıcıda açılır. Kartlarda OK basılı tutarak güncel adres arayabilirsiniz."
                }
            }
        }
    }

    private fun applyNavModeUi(navMode: Int, resetSmartFocus: Boolean) {
        val isSmart = navMode == AppConfig.NAV_MODE_SMART_FOCUS
        btnToggleNavMode.text = if (isSmart) "🎮 Akıllı" else "↗️ İmleç"
        btnToggleNavMode.setBackgroundResource(
            if (isSmart) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
        if (browserSpeedDialPanel.visibility == View.VISIBLE || isAnyFullscreen()) {
            cursorLayout.cursorEnabled = false
        } else if (isTempChallengeCursorActive) {
            cursorLayout.cursorEnabled = true
        } else {
            cursorLayout.cursorEnabled = !isSmart
            if (isSmart && resetSmartFocus) {
                runSmartBootstrap()
            } else if (!isSmart) {
                runSmartClear()
            }
        }
    }

    private fun refreshGuardButtons() {
        val cfg = ServiceBridge.configRepository.currentConfig()
        btnToggleAdBlock.text = if (cfg.adBlockEnabled) "🛡️ ${blockedCount.get()}" else "🛡️ Kapalı"
        btnToggleAdBlock.setBackgroundResource(
            if (cfg.adBlockEnabled) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
        btnToggleRedirectGuard.text = if (cfg.strictRedirectGuard) "🔒 Yönl." else "🔓 Serbest"
        btnToggleRedirectGuard.setBackgroundResource(
            if (cfg.strictRedirectGuard) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
        btnToggleUa.text = if (cfg.desktopUserAgent) {
            "🖥️ Masaüstü"
        } else if (isUsingGecko()) {
            "🦊 Firefox"
        } else {
            "🌐 WebView"
        }
    }

    private fun applyUserAgent(desktop: Boolean) {
        if (isUsingGecko()) {
            geckoBridge?.applyUserAgentMode(desktop)
            return
        }
        val baseUa = systemDefaultUserAgent.ifBlank {
            try {
                WebSettings.getDefaultUserAgent(this)
            } catch (_: Throwable) {
                DEFAULT_DESKTOP_UA
            }
        }
        val ua = BrowserIdentity.resolveUserAgent(baseUa, desktop)
        cachedUserAgent = ua
        webView?.settings?.userAgentString = ua
    }

    private fun showSpeedDial(visible: Boolean) {
        browserSpeedDialPanel.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) {
            isTempChallengeCursorActive = false
            destroyPopupProbe()
            uiHandler.removeCallbacks(autoOpenNativeRunnable)
            streamDetectedBar.visibility = View.GONE
            isInPageVideoControlActive = false
            if (isCinemaModeActive || isCssVideoMaximized) {
                exitCinemaMode(showHud = false)
            }
            browserToolbar.visibility = View.VISIBLE
            cursorLayout.cursorEnabled = false
            hideBanner()
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (speedDialHistoryContainer.visibility == View.VISIBLE) {
                speedDialHistoryRv.requestFocus()
            } else {
                findViewById<RecyclerView>(R.id.speedDialRecyclerView).requestFocus()
            }
        } else {
            hideKeyboard(browserUrlEdit)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            focusContentArea()
        }
    }

    private fun focusContentArea() {
        val useCursor = currentNavMode != AppConfig.NAV_MODE_SMART_FOCUS || isTempChallengeCursorActive
        cursorLayout.cursorEnabled = useCursor && !isAnyFullscreen()
        if (useCursor && !isTempChallengeCursorActive) {
            cursorLayout.placeBelowTopEdge()
        }
        cursorLayout.requestFocus()
    }

    private fun loadInput(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val targetUrl = when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
            else -> "https://www.google.com/search?q=" + URLEncoder.encode(trimmed, "UTF-8")
        }
        isTempChallengeCursorActive = false
        browserUrlEdit.setText(targetUrl)
        hideBanner()
        showSpeedDial(false)
        engineLoadUrl(targetUrl)
    }

    private fun loadUrlWithReferer(targetUrl: String, referer: String?) {
        isTempChallengeCursorActive = false
        browserUrlEdit.setText(targetUrl)
        hideBanner()
        showSpeedDial(false)
        engineLoadUrl(targetUrl, referer)
    }

    private fun hideKeyboard(view: View) {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(view.windowToken, 0)
        } catch (_: Throwable) {
        }
    }

    private fun sendPlayerCommand(cmd: String, showFeedback: Boolean = true) {
        runPlayerCmd(cmd) { res ->
            val mode = BrowserSmartNav.unwrapJsString(res)
            if (mode == "iframe" ||
                (mode == "none" && (isAnyFullscreen() || isInPageVideoControlActive || isCinemaModeActive))
            ) {
                dispatchPlayerKeyToWebView(cmd)
            } else if (mode == "none" &&
                (cmd == "toggle" || cmd == "play") &&
                browserSpeedDialPanel.visibility != View.VISIBLE &&
                !isAnyFullscreen()
            ) {
                runFocusPlayer { focusRes ->
                    val parsed = BrowserSmartNav.parseActivateResult(focusRes)
                    if (parsed.isPlayer) {
                        lastSmartFocusXRatio = parsed.xRatio
                        lastSmartFocusYRatio = parsed.yRatio
                        val targetView = activeEngineView()
                        cursorLayout.dispatchTapAtRatio(targetView, parsed.xRatio, parsed.yRatio)
                        targetView.requestFocus()
                        isInPageVideoControlActive = true
                    }
                }
            }
            if (showFeedback) {
                val hudText = when (cmd) {
                    "toggle" -> "⏯️ Oynat / Duraklat"
                    "play" -> "▶️ Oynat"
                    "pause" -> "⏸️ Duraklat"
                    "fwd" -> "⏩ +10 sn"
                    "rwd" -> "⏪ -10 sn"
                    else -> null
                }
                if (hudText != null) {
                    if (customVideoView != null) showFullscreenHint(hudText) else showModeHud(hudText)
                }
            }
        }
    }

    private fun dispatchPlayerKeyToWebView(cmd: String) {
        val keyCode = when (cmd) {
            "toggle", "play", "pause" -> KeyEvent.KEYCODE_SPACE
            "fwd" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "rwd" -> KeyEvent.KEYCODE_DPAD_LEFT
            "fs" -> KeyEvent.KEYCODE_F
            else -> return
        }
        val targetView = activeEngineView()
        isDispatchingToWebViewPlayer = true
        try {
            if (!isAnyFullscreen() || (!fullscreenCursorLayout.cursorEnabled && !cursorLayout.cursorEnabled)) {
                targetView.requestFocus()
            }
            val now = SystemClock.uptimeMillis()
            targetView.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            targetView.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        } finally {
            isDispatchingToWebViewPlayer = false
        }
    }

    private fun moveSmartFocus(dir: String) {
        runSmartMove(dir) { res ->
            val parsed = BrowserSmartNav.parseMoveResult(res)
            when (parsed.status) {
                BrowserSmartNav.MoveStatus.MOVED -> {
                    lastSmartFocusXRatio = parsed.xRatio
                    lastSmartFocusYRatio = parsed.yRatio
                    if (parsed.isPlayer) {
                        showModeHud("🎬 Oynatıcı Odaklı · OK: Başlat (Yayın yakalanınca Donanım Oynatıcı açılır)")
                    }
                }
                BrowserSmartNav.MoveStatus.TOP_EDGE -> {
                    if (dir == "up") {
                        if (browserToolbar.visibility != View.VISIBLE) {
                            browserToolbar.visibility = View.VISIBLE
                        }
                        btnUrlGo.requestFocus()
                    }
                }
                else -> Unit
            }
        }
    }

    private fun activateSmartFocusedElement() {
        runSmartActivate { res ->
            val parsed = BrowserSmartNav.parseActivateResult(res)
            lastSmartFocusXRatio = parsed.xRatio
            lastSmartFocusYRatio = parsed.yRatio
            when (parsed.action) {
                "input" -> showWebInputDialog(parsed.value, parsed.hint, parsed.inputType)
                "select" -> showWebSelectDialog(parsed.selectTitle, parsed.selectOptions)
                "tap" -> {
                    val targetView = activeEngineView()
                    cursorLayout.dispatchTapAtRatio(targetView, parsed.xRatio, parsed.yRatio)
                    if (parsed.isPlayer) {
                        targetView.requestFocus()
                        isInPageVideoControlActive = true
                        showModeHud("🎬 Oynatıcı başlatılıyor · Yayın yakalanınca Donanım Oynatıcı açılır")
                    }
                }
                else -> Unit
            }
        }
    }

    private fun showWebSelectDialog(title: String, options: List<BrowserSmartNav.SelectOption>) {
        if (options.isEmpty() || isFinishing || isDestroyed) return
        val labels = options.map { opt ->
            val clean = opt.label.trim().ifBlank { opt.value }
            if (opt.selected) "$clean ✓" else clean
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(title.ifBlank { "Kaynak / Seçenek Seç" })
            .setItems(labels) { _, which ->
                runApplySelect(which)
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isDispatchingToWebViewPlayer) {
            return super.dispatchKeyEvent(event)
        }

        val keyCode = event.keyCode
        val action = event.action
        val toolbarFocused = browserToolbar.hasFocus()

        if (swallowNextDpadDownUp && keyCode == KeyEvent.KEYCODE_DPAD_DOWN && action == KeyEvent.ACTION_UP) {
            swallowNextDpadDownUp = false
            return true
        }
        if (swallowNextMenuUp && keyCode == KeyEvent.KEYCODE_MENU && action == KeyEvent.ACTION_UP) {
            swallowNextMenuUp = false
            return true
        }
        if (swallowNextFsCenterUp &&
            (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) &&
            action == KeyEvent.ACTION_UP
        ) {
            swallowNextFsCenterUp = false
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_MENU && action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            swallowNextMenuUp = true
            if (customVideoView != null) {
                val nextEnabled = !fullscreenCursorLayout.cursorEnabled
                fullscreenCursorLayout.cursorEnabled = nextEnabled
                if (nextEnabled) {
                    fullscreenCursorLayout.placeBelowTopEdge()
                    fullscreenCursorLayout.requestFocus()
                } else {
                    activeEngineView().requestFocus()
                }
                showFullscreenHint(
                    if (nextEnabled) "Tam Ekran İmleci: AÇIK (Menü ile kapat)" else "Tam Ekran İmleci: KAPALI (OK: Oynat/Duraklat)"
                )
                return true
            }
            if (isGeckoFullscreen) {
                val nextEnabled = !cursorLayout.cursorEnabled
                cursorLayout.cursorEnabled = nextEnabled
                if (nextEnabled) {
                    cursorLayout.placeBelowTopEdge()
                    cursorLayout.requestFocus()
                } else {
                    activeEngineView().requestFocus()
                }
                showModeHud(
                    if (nextEnabled) "Tam Ekran İmleci: AÇIK (Menü ile kapat)" else "Tam Ekran İmleci: KAPALI (OK: Oynat/Duraklat)",
                    durationMs = 3000L
                )
                return true
            }
            if (browserSpeedDialPanel.visibility != View.VISIBLE) {
                if (browserToolbar.visibility != View.VISIBLE) {
                    isInPageVideoControlActive = false
                    browserToolbar.visibility = View.VISIBLE
                    btnBrowserMenu.requestFocus()
                    return true
                }
                if (toolbarFocused) {
                    hideKeyboard(browserUrlEdit)
                    focusContentArea()
                } else {
                    btnBrowserMenu.requestFocus()
                }
                return true
            }
        }

        if (toolbarFocused &&
            !isAnyFullscreen() &&
            browserSpeedDialPanel.visibility != View.VISIBLE &&
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
            action == KeyEvent.ACTION_DOWN
        ) {
            swallowNextDpadDownUp = true
            if (browserUrlEdit.hasFocus()) {
                hideKeyboard(browserUrlEdit)
            }
            focusContentArea()
            if (currentNavMode == AppConfig.NAV_MODE_SMART_FOCUS && !isTempChallengeCursorActive) {
                moveSmartFocus("down")
            }
            return true
        }

        // Universal remote media keys (work in both fullscreen & embedded cross-origin players)
        if ((isAnyFullscreen() || browserSpeedDialPanel.visibility != View.VISIBLE) &&
            action == KeyEvent.ACTION_DOWN &&
            event.repeatCount == 0
        ) {
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    sendPlayerCommand("toggle")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    sendPlayerCommand("play")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    sendPlayerCommand("pause")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    sendPlayerCommand("fwd")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    sendPlayerCommand("rwd")
                    return true
                }
            }
        }

        if (!isAnyFullscreen() &&
            browserSpeedDialPanel.visibility != View.VISIBLE &&
            !toolbarFocused &&
            action == KeyEvent.ACTION_DOWN
        ) {
            when (keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                    cursorLayout.scrollPage(-1, activeEngineView())
                    return true
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                    cursorLayout.scrollPage(+1, activeEngineView())
                    return true
                }
            }
        }

        if (customVideoView != null) {
            if (fullscreenCursorLayout.cursorEnabled) {
                val target = customVideoView ?: fullscreenVideoContainer
                val handled = fullscreenCursorLayout.handleDpadKeyEvent(
                    event = event,
                    targetView = target,
                    allowScroll = false,
                    onTopEdgeReached = null
                )
                if (handled) return true
            } else if (action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (event.repeatCount == 0) {
                            swallowNextFsCenterUp = true
                            sendPlayerCommand("toggle")
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        val now = SystemClock.uptimeMillis()
                        if (event.repeatCount == 0 || now - lastSmartMoveMs >= 180L) {
                            lastSmartMoveMs = now
                            sendPlayerCommand("fwd")
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        val now = SystemClock.uptimeMillis()
                        if (event.repeatCount == 0 || now - lastSmartMoveMs >= 180L) {
                            lastSmartMoveMs = now
                            sendPlayerCommand("rwd")
                        }
                        return true
                    }
                }
            }
        }

        if (isGeckoFullscreen) {
            if (cursorLayout.cursorEnabled) {
                val handled = cursorLayout.handleDpadKeyEvent(
                    event = event,
                    targetView = activeEngineView(),
                    allowScroll = false,
                    onTopEdgeReached = null
                )
                if (handled) return true
            } else if (action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (event.repeatCount == 0) {
                            swallowNextFsCenterUp = true
                            sendPlayerCommand("toggle")
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        val now = SystemClock.uptimeMillis()
                        if (event.repeatCount == 0 || now - lastSmartMoveMs >= 180L) {
                            lastSmartMoveMs = now
                            sendPlayerCommand("fwd")
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        val now = SystemClock.uptimeMillis()
                        if (event.repeatCount == 0 || now - lastSmartMoveMs >= 180L) {
                            lastSmartMoveMs = now
                            sendPlayerCommand("rwd")
                        }
                        return true
                    }
                }
            }
        }

        val bannerFocused = blockedRedirectBar.hasFocus()
        if (!isAnyFullscreen() &&
            browserSpeedDialPanel.visibility != View.VISIBLE &&
            !toolbarFocused &&
            !bannerFocused
        ) {
            if (isInPageVideoControlActive) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                    if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        playerCenterLongPressFired = false
                        uiHandler.removeCallbacks(playerCenterLongPressRunnable)
                        uiHandler.postDelayed(playerCenterLongPressRunnable, 500L)
                    } else if (action == KeyEvent.ACTION_UP) {
                        uiHandler.removeCallbacks(playerCenterLongPressRunnable)
                        if (!playerCenterLongPressFired) {
                            sendPlayerCommand("toggle")
                        }
                        playerCenterLongPressFired = false
                    }
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (action == KeyEvent.ACTION_DOWN) {
                        val now = SystemClock.uptimeMillis()
                        if (event.repeatCount == 0 || now - lastSmartMoveMs >= 180L) {
                            lastSmartMoveMs = now
                            sendPlayerCommand("fwd")
                        }
                    }
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (action == KeyEvent.ACTION_DOWN) {
                        val now = SystemClock.uptimeMillis()
                        if (event.repeatCount == 0 || now - lastSmartMoveMs >= 180L) {
                            lastSmartMoveMs = now
                            sendPlayerCommand("rwd")
                        }
                    }
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        isInPageVideoControlActive = false
                        if (isCinemaModeActive) {
                            exitCinemaMode(showHud = false)
                        } else {
                            focusContentArea()
                        }
                        showModeHud("🎮 Sayfa Gezinmesine Dönüldü")
                        if (currentNavMode == AppConfig.NAV_MODE_SMART_FOCUS && !isTempChallengeCursorActive) {
                            moveSmartFocus(if (keyCode == KeyEvent.KEYCODE_DPAD_UP) "up" else "down")
                        }
                    }
                    return true
                }
            }

            if (currentNavMode == AppConfig.NAV_MODE_SMART_FOCUS && !isTempChallengeCursorActive) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                    if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        smartCenterLongPressFired = false
                        uiHandler.removeCallbacks(smartCenterLongPressRunnable)
                        uiHandler.postDelayed(smartCenterLongPressRunnable, 500L)
                    } else if (action == KeyEvent.ACTION_UP) {
                        uiHandler.removeCallbacks(smartCenterLongPressRunnable)
                        if (!smartCenterLongPressFired) {
                            activateSmartFocusedElement()
                        }
                        smartCenterLongPressFired = false
                    }
                    return true
                }
                val dir = when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> "left"
                    KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
                    KeyEvent.KEYCODE_DPAD_UP -> "up"
                    KeyEvent.KEYCODE_DPAD_DOWN -> "down"
                    else -> null
                }
                if (dir != null) {
                    if (action == KeyEvent.ACTION_DOWN) {
                        val now = SystemClock.uptimeMillis()
                        if (event.repeatCount == 0 || now - lastSmartMoveMs >= 150L) {
                            lastSmartMoveMs = now
                            moveSmartFocus(dir)
                        }
                    }
                    return true
                }
            } else {
                val handled = cursorLayout.handleDpadKeyEvent(
                    event = event,
                    targetView = activeEngineView(),
                    allowScroll = true,
                    onTopEdgeReached = {
                        if (browserToolbar.visibility != View.VISIBLE) {
                            browserToolbar.visibility = View.VISIBLE
                        }
                        btnUrlGo.requestFocus()
                    }
                )
                if (handled) return true
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun showBookmarkDialog(
        existing: WebBookmark?,
        defaultTitle: String = "",
        defaultUrl: String = ""
    ) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 12)
        }
        val titleInput = EditText(this).apply {
            hint = "Site Başlığı (örn. HDFilmCehennemi)"
            setText(existing?.title ?: defaultTitle)
            setSingleLine()
        }
        val urlInput = EditText(this).apply {
            hint = "Adres (örn. https://...)"
            setText(existing?.url ?: defaultUrl)
            setSingleLine()
        }
        container.addView(titleInput)
        container.addView(urlInput)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Hızlı Giriş Kısayolu Ekle" else "Kısayolu Düzenle")
            .setView(container)
            .setPositiveButton("Kaydet") { _, _ ->
                val url = urlInput.text.toString().trim()
                if (url.isNotEmpty()) {
                    val bm = WebBookmark(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        title = titleInput.text.toString().trim().ifBlank { url },
                        url = ConfigRepository.normalizeUrl(url),
                        colorHex = existing?.colorHex ?: "#38BDF8"
                    )
                    ServiceBridge.configRepository.upsertBookmark(bm)
                    Toast.makeText(
                        this,
                        if (existing == null) "Kısayol eklendi: ${bm.title}" else "Kısayol güncellendi: ${bm.title}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showBookmarkOptions(bm: WebBookmark) {
        AlertDialog.Builder(this)
            .setTitle(bm.title)
            .setItems(
                arrayOf(
                    "Siteyi Aç",
                    "🔎 Güncel Adresi Bul (Google)",
                    "Düzenle",
                    "⬅️ Sola Taşı",
                    "➡️ Sağa Taşı",
                    "Sil"
                )
            ) { _, which ->
                when (which) {
                    0 -> {
                        lastLaunchedBookmarkId = bm.id
                        loadInput(bm.url)
                    }
                    1 -> {
                        lastLaunchedBookmarkId = bm.id
                        val siteName = bm.title.substringBefore('(').trim()
                        loadInput("$siteName güncel giriş adresi")
                    }
                    2 -> showBookmarkDialog(bm)
                    3 -> ServiceBridge.configRepository.moveBookmark(bm.id, -1)
                    4 -> ServiceBridge.configRepository.moveBookmark(bm.id, +1)
                    5 -> ServiceBridge.configRepository.deleteBookmark(bm.id)
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showThrottledToast(msg: String) {
        val now = System.currentTimeMillis()
        if (now - lastToastMs > 3000L) {
            lastToastMs = now
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun emptyBlockedResponse(): WebResourceResponse {
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    companion object {
        const val EXTRA_INITIAL_URL = "extra_initial_url"

        const val DEFAULT_DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 9; BRAVIA 4K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    }
}
