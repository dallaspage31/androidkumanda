package com.kumandan.tv.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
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
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kumandan.tv.R
import com.kumandan.tv.core.ConfigRepository
import com.kumandan.tv.core.WebBookmark
import com.kumandan.tv.service.ServiceBridge
import com.kumandan.tv.ui.BookmarkAdapter
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayInputStream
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
            if (now - lastInputPromptMs < 700L) return
            lastInputPromptMs = now
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    showWebInputDialog(
                        initialText = currentValue.orEmpty(),
                        hintText = hint.orEmpty()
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
    private lateinit var webView: WebView
    private lateinit var browserUrlEdit: EditText
    private lateinit var browserProgressBar: ProgressBar
    private lateinit var browserSpeedDialPanel: LinearLayout
    private lateinit var browserWebHintText: TextView

    private lateinit var blockedRedirectBar: LinearLayout
    private lateinit var blockedRedirectText: TextView
    private lateinit var btnAllowRedirect: Button
    private lateinit var btnDismissRedirect: Button

    private lateinit var btnToggleAdBlock: Button
    private lateinit var btnToggleRedirectGuard: Button
    private lateinit var btnToggleUa: Button
    private lateinit var btnBrowserMenu: Button
    private lateinit var btnUrlGo: Button

    private lateinit var speedDialAdapter: BookmarkAdapter

    private val uiHandler = Handler(Looper.getMainLooper())
    private val blockedCount = AtomicInteger(0)
    private var guardRefreshScheduled = false

    private var customVideoView: View? = null
    private var customVideoCallback: WebChromeClient.CustomViewCallback? = null
    private var lastToastMs: Long = 0L
    private var lastInputPromptMs: Long = 0L
    private var lastErrorDialogMs: Long = 0L
    private var activeInputDialog: AlertDialog? = null

    @Volatile
    private var allowedOnceUrl: String? = null
    private var bannerMode: BannerMode = BannerMode.NONE
    private var pendingBlockedUrl: String? = null
    private var pendingBlockedReferer: String? = null
    private var lastLaunchedBookmarkId: String? = null
    private var pendingMirrorBookmarkId: String? = null
    private var pendingMirrorNewUrl: String? = null
    private var lastMainPageUrl: String? = null

    private var swallowNextDpadDownUp = false
    private var swallowNextMenuUp = false
    private var swallowNextFsCenterUp = false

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_browser)

        bindViews()
        setupWebView()
        setupToolbarActions()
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
        webView.onResume()
        ServiceBridge.registerBrowserBridge(remoteBridge)
    }

    override fun onPause() {
        ServiceBridge.unregisterBrowserBridge(remoteBridge)
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        activeInputDialog?.dismiss()
        activeInputDialog = null
        uiHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun bindViews() {
        browserMainContainer = findViewById(R.id.browserMainContainer)
        browserToolbar = findViewById(R.id.browserToolbar)
        fullscreenCursorLayout = findViewById(R.id.fullscreenCursorLayout)
        fullscreenVideoContainer = findViewById(R.id.fullscreenVideoContainer)
        fullscreenHintText = findViewById(R.id.fullscreenHintText)
        cursorLayout = findViewById(R.id.cursorLayout)
        webView = findViewById(R.id.browserWebView)
        browserUrlEdit = findViewById(R.id.browserUrlEdit)
        browserProgressBar = findViewById(R.id.browserProgressBar)
        browserSpeedDialPanel = findViewById(R.id.browserSpeedDialPanel)
        browserWebHintText = findViewById(R.id.browserWebHintText)

        blockedRedirectBar = findViewById(R.id.blockedRedirectBar)
        blockedRedirectText = findViewById(R.id.blockedRedirectText)
        btnAllowRedirect = findViewById(R.id.btnAllowRedirect)
        btnDismissRedirect = findViewById(R.id.btnDismissRedirect)

        btnToggleAdBlock = findViewById(R.id.btnToggleAdBlock)
        btnToggleRedirectGuard = findViewById(R.id.btnToggleRedirectGuard)
        btnToggleUa = findViewById(R.id.btnToggleUa)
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
        if (hideFullscreenVideo()) return
        if (blockedRedirectBar.visibility == View.VISIBLE) {
            hideBanner()
            return
        }
        if (browserUrlEdit.hasFocus() && browserSpeedDialPanel.visibility != View.VISIBLE) {
            hideKeyboard(browserUrlEdit)
            cursorLayout.placeBelowTopEdge()
            cursorLayout.requestFocus()
            return
        }
        if (browserSpeedDialPanel.visibility != View.VISIBLE) {
            if (webView.canGoBack()) {
                webView.goBack()
                return
            }
            showSpeedDial(true)
            return
        }
        finish()
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun setupWebView() {
        webView.setBackgroundColor(Color.parseColor("#0B0F17"))
        webView.isFocusable = false
        webView.isFocusableInTouchMode = false

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.allowFileAccess = false

        val cfg = ServiceBridge.configRepository.currentConfig()
        applyUserAgent(cfg.desktopUserAgent)
        settings.textZoom = cfg.browserZoomPercent
        cursorLayout.speedMode = cfg.cursorSpeedMode
        fullscreenCursorLayout.speedMode = cfg.cursorSpeedMode

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.addJavascriptInterface(JsInputBridge(), "KumandanBridge")
        webView.setDownloadListener { url, _, _, _, _ ->
            ServiceBridge.logger.log("WEB", "İndirme engellendi/desteklenmiyor: $url")
            showThrottledToast("Dosya indirme devre dışı; medyayı doğrudan tarayıcıda oynatabilirsiniz.")
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                val curCfg = ServiceBridge.configRepository.currentConfig()
                if (AdBlockEngine.shouldBlockRequest(url, curCfg.adBlockEnabled)) {
                    recordBlockedAndScheduleUi()
                    return emptyBlockedResponse()
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val targetUrl = request?.url?.toString() ?: return false
                val allowedUrl = allowedOnceUrl
                if (allowedUrl != null && allowedUrl == targetUrl) {
                    allowedOnceUrl = null
                    return false
                }

                val curCfg = ServiceBridge.configRepository.currentConfig()
                val current = view?.url ?: lastMainPageUrl
                if (AdBlockEngine.shouldBlockNavigation(
                        targetUrl = targetUrl,
                        currentPageUrl = current,
                        adBlockEnabled = curCfg.adBlockEnabled,
                        strictRedirectGuard = curCfg.strictRedirectGuard,
                        isUserGesture = request.hasGesture(),
                        isRedirect = request.isRedirect
                    )
                ) {
                    recordBlockedAndScheduleUi()
                    ServiceBridge.logger.log("WEB", "Tarayıcı yönlendirme engellendi: $targetUrl")

                    val lower = targetUrl.trim().lowercase(Locale.US)
                    val isHttp = lower.startsWith("http://") || lower.startsWith("https://")
                    val targetHost = AdBlockEngine.extractHost(targetUrl)

                    if (isHttp && !AdBlockEngine.isAdOrBettingDomain(targetHost)) {
                        runOnUiThread {
                            showRedirectBanner(targetUrl, targetHost ?: targetUrl, current)
                        }
                    } else {
                        runOnUiThread {
                            showThrottledToast("🛡️ Reklam / Bahis açılır penceresi engellendi")
                        }
                    }
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (!url.isNullOrBlank() && url != "about:blank" && !browserUrlEdit.hasFocus()) {
                    browserUrlEdit.setText(url)
                }
                val curCfg = ServiceBridge.configRepository.currentConfig()
                if (curCfg.adBlockEnabled && view != null) {
                    view.evaluateJavascript(AdBlockEngine.PRE_INJECT_GUARD_JS, null)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank() && url != "about:blank") {
                    lastMainPageUrl = url
                    if (!browserUrlEdit.hasFocus()) {
                        browserUrlEdit.setText(url)
                    }
                    checkMirrorBookmarkSwitch(url)
                }
                val curCfg = ServiceBridge.configRepository.currentConfig()
                if (view != null) {
                    if (curCfg.adBlockEnabled) {
                        view.evaluateJavascript(AdBlockEngine.COSMETIC_HIDE_JS, null)
                    }
                    view.evaluateJavascript(AdBlockEngine.WEB_INPUT_BRIDGE_JS, null)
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

        webView.webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.parseColor("#0B0F17"))
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                recordBlockedAndScheduleUi()
                ServiceBridge.logger.log("WEB", "Popup pencere açılma girişimi engellendi.")
                return false
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99) {
                    browserProgressBar.visibility = View.VISIBLE
                    browserProgressBar.progress = newProgress
                } else {
                    browserProgressBar.visibility = View.GONE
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
                cursorLayout.cursorEnabled = false
                fullscreenCursorLayout.cursorEnabled = false
                hideBanner()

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
                showFullscreenHint("Tam Ekran · Geri: Çık · Menü: İmleç Aç/Kapat · OK: Oynat/Duraklat")
            }

            override fun onHideCustomView() {
                hideFullscreenVideo()
            }
        }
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
            .replace(Regex("\\d+$"), "")
            .ifBlank { host }

        AlertDialog.Builder(this)
            .setTitle("Sayfa Yüklenemedi")
            .setMessage("Adres: $host\nSebep: $reason\n\nSite alan adını değiştirmiş olabilir.")
            .setPositiveButton("🔎 Google'da Güncel Adresi Ara") { _, _ ->
                loadInput(searchQuery)
            }
            .setNeutralButton("↻ Yeniden Dene") { _, _ ->
                webView.reload()
            }
            .setNegativeButton("🏠 Hızlı Giriş") { _, _ ->
                showSpeedDial(true)
            }
            .show()
    }

    private fun showWebInputDialog(initialText: String, hintText: String) {
        activeInputDialog?.dismiss()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 8)
        }
        val input = EditText(this).apply {
            hint = hintText.ifBlank { "Aranacak kelime veya metin..." }
            setText(initialText)
            setSingleLine()
            setSelection(text.length)
        }
        val tip = TextView(this).apply {
            text = "İpucu: Uzun metinleri telefonunuzdaki Web Konsolundan da TV'ye gönderebilirsiniz."
            setPadding(0, 14, 0, 0)
            textSize = 12f
        }
        container.addView(input)
        container.addView(tip)

        val dlg = AlertDialog.Builder(this)
            .setTitle("⌨️ Sayfa İçi Yazı / Arama")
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
    }

    private fun injectTextIntoWebView(text: String, submit: Boolean) {
        if (browserSpeedDialPanel.visibility == View.VISIBLE) {
            showSpeedDial(false)
        }
        val quoted = JSONObject.quote(text)
        val js = "(function(){ if (window.__kumandanFillInput) { return window.__kumandanFillInput($quoted, $submit); } return false; })();"
        webView.evaluateJavascript(js) { res ->
            if (res == "false") {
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
        cursorLayout.cursorEnabled = browserSpeedDialPanel.visibility != View.VISIBLE
        if (browserSpeedDialPanel.visibility != View.VISIBLE) {
            cursorLayout.requestFocus()
        }
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
            } else if (webView.canGoBack()) {
                webView.goBack()
            } else {
                showSpeedDial(true)
            }
        }
        findViewById<Button>(R.id.btnNavForward).setOnClickListener {
            if (webView.canGoForward()) webView.goForward()
        }
        findViewById<Button>(R.id.btnNavReload).setOnClickListener {
            showSpeedDial(false)
            webView.reload()
        }
        findViewById<Button>(R.id.btnNavHome).setOnClickListener {
            showSpeedDial(true)
        }
        btnUrlGo.setOnClickListener {
            lastLaunchedBookmarkId = null
            loadInput(browserUrlEdit.text.toString())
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
            val currentUrl = webView.url ?: browserUrlEdit.text.toString()
            if (currentUrl.isBlank() || currentUrl == "about:blank") {
                showBookmarkDialog(null)
            } else {
                val title = webView.title?.trim().takeUnless { it.isNullOrBlank() }
                    ?: AdBlockEngine.extractHost(currentUrl)
                    ?: "Site"
                showBookmarkDialog(null, defaultTitle = title, defaultUrl = currentUrl)
            }
        }
        btnToggleAdBlock.setOnClickListener {
            val updated = ServiceBridge.configRepository.updateConfig {
                it.copy(adBlockEnabled = !it.adBlockEnabled)
            }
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
            if (browserSpeedDialPanel.visibility != View.VISIBLE) {
                webView.reload()
            }
        }
        btnBrowserMenu.setOnClickListener {
            showBrowserToolsMenu()
        }
        findViewById<Button>(R.id.btnCloseBrowser).setOnClickListener {
            finish()
        }
    }

    private fun showBrowserToolsMenu() {
        val cfg = ServiceBridge.configRepository.currentConfig()
        val speedName = when (cfg.cursorSpeedMode) {
            0 -> "Hassas"
            2 -> "Hızlı"
            else -> "Dengeli"
        }
        val items = arrayOf(
            "🎬 Videoyu Tam Ekran Yap / Küçült",
            "⌨️ Sayfa İçi Metin / Arama Yaz",
            "🔍 Sayfa Boyutu (Şu an: %${cfg.browserZoomPercent})",
            "🎯 İmleç Hızı (Şu an: $speedName)",
            "🧹 Önbellek ve Çerezleri Temizle",
            "📥 Varsayılan Kısayolları Geri Yükle"
        )
        AlertDialog.Builder(this)
            .setTitle("Tarayıcı Araçları")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        if (browserSpeedDialPanel.visibility != View.VISIBLE) {
                            webView.evaluateJavascript(AdBlockEngine.MAXIMIZE_VIDEO_JS, null)
                        }
                    }
                    1 -> showWebInputDialog("", "")
                    2 -> {
                        val nextZoom = when (cfg.browserZoomPercent) {
                            100 -> 115
                            115 -> 130
                            130 -> 150
                            else -> 100
                        }
                        ServiceBridge.configRepository.updateConfig { it.copy(browserZoomPercent = nextZoom) }
                        Toast.makeText(this, "Sayfa boyutu: %$nextZoom", Toast.LENGTH_SHORT).show()
                    }
                    3 -> {
                        val nextSpeed = (cfg.cursorSpeedMode + 1) % 3
                        val name = when (nextSpeed) {
                            0 -> "Hassas"
                            2 -> "Hızlı"
                            else -> "Dengeli"
                        }
                        ServiceBridge.configRepository.updateConfig { it.copy(cursorSpeedMode = nextSpeed) }
                        Toast.makeText(this, "İmleç hızı: $name", Toast.LENGTH_SHORT).show()
                    }
                    4 -> {
                        webView.clearCache(true)
                        webView.clearHistory()
                        CookieManager.getInstance().removeAllCookies(null)
                        CookieManager.getInstance().flush()
                        Toast.makeText(this, "✅ Tarayıcı önbelleği ve çerezler temizlendi.", Toast.LENGTH_SHORT).show()
                    }
                    5 -> {
                        val added = ServiceBridge.configRepository.restoreDefaultBookmarks()
                        Toast.makeText(
                            this,
                            if (added > 0) "✅ $added varsayılan kısayol eklendi." else "Varsayılan kısayollar zaten mevcut.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun setupSpeedDial() {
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

        findViewById<Button>(R.id.btnSpeedDialAdd).setOnClickListener {
            showBookmarkDialog(null)
        }
    }

    private fun observeBrowserConfig() {
        lifecycleScope.launch {
            ServiceBridge.configRepository.config.collectLatest { cfg ->
                webView.settings.textZoom = cfg.browserZoomPercent
                cursorLayout.speedMode = cfg.cursorSpeedMode
                fullscreenCursorLayout.speedMode = cfg.cursorSpeedMode
                refreshGuardButtons()
            }
        }
        lifecycleScope.launch {
            ServiceBridge.configRepository.bookmarks.collectLatest { list ->
                speedDialAdapter.submitList(list)
            }
        }
        lifecycleScope.launch {
            ServiceBridge.localServerUrl.collectLatest { url ->
                browserWebHintText.text = if (url != null) {
                    "İpucu: Telefondan $url açarak site kısayolu ekleyebilir veya arama metni gönderebilirsiniz. Düzenlemek için kartta OK basılı tutun."
                } else {
                    "İpucu: Kısayolu düzenlemek için kartta OK tuşuna basılı tutun. Yeni site eklemek için '+ Yeni Kısayol Ekle'ye basın."
                }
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
        btnToggleUa.text = if (cfg.desktopUserAgent) "🖥️ PC" else "📱 Mobil"
    }

    private fun applyUserAgent(desktop: Boolean) {
        webView.settings.userAgentString = if (desktop) DESKTOP_UA else MOBILE_UA
    }

    private fun showSpeedDial(visible: Boolean) {
        browserSpeedDialPanel.visibility = if (visible) View.VISIBLE else View.GONE
        cursorLayout.cursorEnabled = !visible && customVideoView == null
        if (visible) {
            hideBanner()
            findViewById<RecyclerView>(R.id.speedDialRecyclerView).requestFocus()
        } else {
            hideKeyboard(browserUrlEdit)
            cursorLayout.placeBelowTopEdge()
            cursorLayout.requestFocus()
        }
    }

    private fun loadInput(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val targetUrl = when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
            else -> "https://www.google.com/search?q=" + URLEncoder.encode(trimmed, "UTF-8")
        }
        browserUrlEdit.setText(targetUrl)
        hideBanner()
        showSpeedDial(false)
        webView.loadUrl(targetUrl)
    }

    private fun loadUrlWithReferer(targetUrl: String, referer: String?) {
        browserUrlEdit.setText(targetUrl)
        hideBanner()
        showSpeedDial(false)
        if (!referer.isNullOrBlank()) {
            webView.loadUrl(targetUrl, mapOf("Referer" to referer))
        } else {
            webView.loadUrl(targetUrl)
        }
    }

    private fun hideKeyboard(view: View) {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(view.windowToken, 0)
        } catch (_: Throwable) {
        }
    }

    private fun toggleHtml5VideoPlayPause() {
        runVideoJs("if (v.paused) { v.play(); } else { v.pause(); }")
        showFullscreenHint("⏯️ Oynat / Duraklat")
    }

    private fun runVideoJs(body: String) {
        val js = "(function(){try{var v=document.querySelector('video');if(v){$body}}catch(e){}})();"
        webView.evaluateJavascript(js, null)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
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
                }
                showFullscreenHint(
                    if (nextEnabled) "Tam Ekran İmleci: AÇIK (Menü ile kapat)" else "Tam Ekran İmleci: KAPALI (OK: Oynat/Duraklat)"
                )
                return true
            }
            if (browserSpeedDialPanel.visibility != View.VISIBLE) {
                if (toolbarFocused) {
                    hideKeyboard(browserUrlEdit)
                    cursorLayout.placeBelowTopEdge()
                    cursorLayout.requestFocus()
                } else {
                    btnBrowserMenu.requestFocus()
                }
                return true
            }
        }

        if (toolbarFocused &&
            customVideoView == null &&
            browserSpeedDialPanel.visibility != View.VISIBLE &&
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
            action == KeyEvent.ACTION_DOWN
        ) {
            swallowNextDpadDownUp = true
            if (browserUrlEdit.hasFocus()) {
                hideKeyboard(browserUrlEdit)
            }
            cursorLayout.placeBelowTopEdge()
            cursorLayout.requestFocus()
            return true
        }

        if (customVideoView == null &&
            browserSpeedDialPanel.visibility != View.VISIBLE &&
            !toolbarFocused &&
            action == KeyEvent.ACTION_DOWN
        ) {
            when (keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                    cursorLayout.scrollPage(-1, webView)
                    return true
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                    cursorLayout.scrollPage(+1, webView)
                    return true
                }
            }
        }

        if (customVideoView != null) {
            if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                when (keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        toggleHtml5VideoPlayPause()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> {
                        runVideoJs("v.play();")
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        runVideoJs("v.pause();")
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        runVideoJs("v.currentTime = Math.min(v.duration || 1e9, v.currentTime + 10);")
                        showFullscreenHint("⏩ +10 sn")
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        runVideoJs("v.currentTime = Math.max(0, v.currentTime - 10);")
                        showFullscreenHint("⏪ -10 sn")
                        return true
                    }
                }
            }
            if (fullscreenCursorLayout.cursorEnabled) {
                val target = customVideoView ?: fullscreenVideoContainer
                val handled = fullscreenCursorLayout.handleDpadKeyEvent(
                    event = event,
                    targetView = target,
                    allowScroll = false,
                    onTopEdgeReached = null
                )
                if (handled) return true
            } else if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        swallowNextFsCenterUp = true
                        toggleHtml5VideoPlayPause()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        runVideoJs("v.currentTime = Math.min(v.duration || 1e9, v.currentTime + 10);")
                        showFullscreenHint("⏩ +10 sn")
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        runVideoJs("v.currentTime = Math.max(0, v.currentTime - 10);")
                        showFullscreenHint("⏪ -10 sn")
                        return true
                    }
                }
            }
        }

        val bannerFocused = blockedRedirectBar.hasFocus()
        if (customVideoView == null &&
            browserSpeedDialPanel.visibility != View.VISIBLE &&
            !toolbarFocused &&
            !bannerFocused
        ) {
            val handled = cursorLayout.handleDpadKeyEvent(
                event = event,
                targetView = webView,
                allowScroll = true,
                onTopEdgeReached = {
                    btnUrlGo.requestFocus()
                }
            )
            if (handled) return true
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
            hint = "Site Başlığı (örn. Favori Film)"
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
            .setItems(arrayOf("Siteyi Aç", "Düzenle", "⬅️ Sola Taşı", "➡️ Sağa Taşı", "Sil")) { _, which ->
                when (which) {
                    0 -> {
                        lastLaunchedBookmarkId = bm.id
                        loadInput(bm.url)
                    }
                    1 -> showBookmarkDialog(bm)
                    2 -> ServiceBridge.configRepository.moveBookmark(bm.id, -1)
                    3 -> ServiceBridge.configRepository.moveBookmark(bm.id, +1)
                    4 -> ServiceBridge.configRepository.deleteBookmark(bm.id)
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

        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 9; BRAVIA 4K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
