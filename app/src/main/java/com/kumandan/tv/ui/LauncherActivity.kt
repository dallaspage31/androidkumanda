package com.kumandan.tv.ui

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kumandan.tv.R
import com.kumandan.tv.browser.BrowserActivity
import com.kumandan.tv.core.AppConfig
import com.kumandan.tv.core.AppEntry
import com.kumandan.tv.core.ConfigRepository
import com.kumandan.tv.core.EmergencyResetTracker
import com.kumandan.tv.core.LauncherGridKey
import com.kumandan.tv.core.LauncherStateHelper
import com.kumandan.tv.adb.AccessibilitySelfHealer
import com.kumandan.tv.adb.SonyDebloatCatalog
import com.kumandan.tv.core.BufferAdvisor
import com.kumandan.tv.core.WebBookmark
import com.kumandan.tv.network.LanWebServer
import com.kumandan.tv.service.KumandanKeepAliveService
import com.kumandan.tv.service.ServiceBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class LauncherActivity : AppCompatActivity() {

    private lateinit var launcherServiceBadge: TextView
    private lateinit var launcherWebPill: TextView
    private lateinit var launcherDateText: TextView
    private lateinit var btnLauncherBrowser: Button
    private lateinit var btnLauncherInputs: Button
    private lateinit var btnLauncherRamClean: Button
    private lateinit var btnLauncherSettings: Button
    private lateinit var btnLauncherTakeover: Button
    private lateinit var btnLauncherShowHidden: Button
    private lateinit var btnLauncherRefreshApps: Button
    private lateinit var btnLauncherTvSettings: Button
    private lateinit var favoritesHeaderText: TextView
    private lateinit var launcherHistoryContainer: View
    private lateinit var launcherHistoryRv: RecyclerView
    private lateinit var launcherBookmarksRv: RecyclerView
    private lateinit var launcherFavoritesRv: RecyclerView
    private lateinit var launcherAllAppsRv: RecyclerView
    private lateinit var allAppsHeaderText: TextView

    private lateinit var historyAdapter: WatchHistoryAdapter
    private lateinit var bookmarkAdapter: BookmarkAdapter
    private lateinit var favoritesAdapter: AppGridAdapter
    private lateinit var allAppsAdapter: AppGridAdapter

    private var cachedInstalledApps: List<LauncherAppItem> = emptyList()
    private var lastGridKey: LauncherGridKey? = null
    private var showHiddenApps: Boolean = false
    private var initialFocusSettled: Boolean = false
    private var packageReceiverRegistered: Boolean = false

    private val dateFormatter = SimpleDateFormat("EEE, d MMM", Locale("tr", "TR"))
    private val backupResetTracker = EmergencyResetTracker(requiredCount = 4, windowMs = 2500L)

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            reloadInstalledApps()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_launcher)

        bindViews()
        setupLists()
        setupFocusWiring()
        setupButtons()
        observeState()
        registerPackageReceiver()

        ensureKeepAliveStarted()
        reloadInstalledApps()
    }

    override fun onResume() {
        super.onResume()
        AccessibilitySelfHealer.ensureEnabledIfPermitted(this)
        launcherDateText.text = dateFormatter.format(Date())
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode

        // Consume BACK cleanly without exiting the Home Launcher or triggering reset
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return true
        }

        // Backup 4x EXIT reset when AccessibilityService is not yet connected (allowBackKey = false)
        if (!ServiceBridge.serviceConnected.value &&
            event.action == KeyEvent.ACTION_DOWN &&
            event.repeatCount == 0
        ) {
            val p = backupResetTracker.onKey(
                keyCode = keyCode,
                action = EmergencyResetTracker.ACTION_DOWN,
                repeatCount = event.repeatCount,
                nowMs = SystemClock.uptimeMillis(),
                allowBackKey = false
            )
            if (p.triggered) {
                ServiceBridge.performFullReset("Launcher 4x EXIT")
                Toast.makeText(this, "✅ Kumandan sıfırlandı! Tüm tuş kuralları temizlendi.", Toast.LENGTH_SHORT).show()
                return true
            } else if (p.count in 2..3) {
                Toast.makeText(
                    this,
                    "Sıfırlamak için EXIT tuşuna ${p.required - p.count} kez daha basın",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun registerPackageReceiver() {
        if (packageReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        try {
            ContextCompat.registerReceiver(
                this,
                packageChangeReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            packageReceiverRegistered = true
        } catch (_: Throwable) {
        }
    }

    private fun ensureKeepAliveStarted() {
        try {
            ContextCompat.startForegroundService(
                this,
                Intent(this, KumandanKeepAliveService::class.java)
            )
        } catch (_: Throwable) {
        }
    }

    private fun bindViews() {
        launcherServiceBadge = findViewById(R.id.launcherServiceBadge)
        launcherWebPill = findViewById(R.id.launcherWebPill)
        launcherDateText = findViewById(R.id.launcherDateText)
        btnLauncherBrowser = findViewById(R.id.btnLauncherBrowser)
        btnLauncherInputs = findViewById(R.id.btnLauncherInputs)
        btnLauncherRamClean = findViewById(R.id.btnLauncherRamClean)
        btnLauncherSettings = findViewById(R.id.btnLauncherSettings)
        btnLauncherTakeover = findViewById(R.id.btnLauncherTakeover)
        btnLauncherShowHidden = findViewById(R.id.btnLauncherShowHidden)
        btnLauncherRefreshApps = findViewById(R.id.btnLauncherRefreshApps)
        btnLauncherTvSettings = findViewById(R.id.btnLauncherTvSettings)
        favoritesHeaderText = findViewById(R.id.favoritesHeaderText)
        launcherHistoryContainer = findViewById(R.id.launcherHistoryContainer)
        launcherHistoryRv = findViewById(R.id.launcherHistoryRv)
        launcherBookmarksRv = findViewById(R.id.launcherBookmarksRv)
        launcherFavoritesRv = findViewById(R.id.launcherFavoritesRv)
        launcherAllAppsRv = findViewById(R.id.launcherAllAppsRv)
        allAppsHeaderText = findViewById(R.id.allAppsHeaderText)
    }

    private fun setupLists() {
        historyAdapter = WatchHistoryAdapter(
            onItemClick = { item -> openBrowser(item.url) },
            onItemLongClick = { item -> showWatchHistoryDialog(item) }
        )
        launcherHistoryRv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        launcherHistoryRv.adapter = historyAdapter
        launcherHistoryRv.itemAnimator = null

        bookmarkAdapter = BookmarkAdapter(
            showAddCard = true,
            onBookmarkClick = { bm -> openBrowser(bm.url) },
            onBookmarkLongClick = { bm -> showBookmarkDialog(bm) },
            onAddClick = { showEditBookmarkDialog(null) }
        )
        launcherBookmarksRv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        launcherBookmarksRv.adapter = bookmarkAdapter
        launcherBookmarksRv.itemAnimator = null

        favoritesAdapter = AppGridAdapter(
            gridMode = false,
            onAppClick = { app -> ServiceBridge.launchTargetApp(app.packageName) },
            onAppLongClick = { app -> showAppContextDialog(app) }
        )
        launcherFavoritesRv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        launcherFavoritesRv.adapter = favoritesAdapter
        launcherFavoritesRv.itemAnimator = null

        allAppsAdapter = AppGridAdapter(
            gridMode = true,
            onAppClick = { app -> ServiceBridge.launchTargetApp(app.packageName) },
            onAppLongClick = { app -> showAppContextDialog(app) }
        )
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val widthDp = resources.displayMetrics.widthPixels / density
        val spanCount = ((widthDp - 96f) / 172f).toInt().coerceIn(4, 6)
        launcherAllAppsRv.layoutManager = GridLayoutManager(this, spanCount)
        launcherAllAppsRv.adapter = allAppsAdapter
        launcherAllAppsRv.itemAnimator = null
    }

    private fun setupFocusWiring() {
        launcherHistoryRv.nextFocusDownId = R.id.launcherBookmarksRv
        updateTopBarDownFocus(hasHistory = false)

        btnLauncherTakeover.nextFocusUpId = R.id.launcherAllAppsRv
        btnLauncherShowHidden.nextFocusUpId = R.id.launcherAllAppsRv
        btnLauncherRefreshApps.nextFocusUpId = R.id.launcherAllAppsRv
        btnLauncherTvSettings.nextFocusUpId = R.id.launcherAllAppsRv
    }

    private fun setupButtons() {
        btnLauncherBrowser.setOnClickListener { openBrowser(null) }
        btnLauncherInputs.setOnClickListener { openInputsOrDialog(preferDialog = false) }
        btnLauncherInputs.setOnLongClickListener {
            openInputsOrDialog(preferDialog = true)
            true
        }
        btnLauncherRamClean.setOnClickListener { boostMemoryAndCleanBackground() }
        btnLauncherRamClean.setOnLongClickListener {
            openSettings(tabIndex = 2)
            true
        }
        btnLauncherSettings.setOnClickListener { openSettings(tabIndex = 0) }
        launcherServiceBadge.setOnClickListener { openSettings(tabIndex = 0) }
        btnLauncherTvSettings.setOnClickListener { TvSettingsNavigator.openSystemSettings(this) }

        btnLauncherTakeover.setOnClickListener {
            if (!ServiceBridge.serviceConnected.value) {
                Toast.makeText(
                    this,
                    "Home Koruması için önce Ayarlar'dan Erişilebilirlik Servisini açmalısınız.",
                    Toast.LENGTH_LONG
                ).show()
                openSettings(tabIndex = 0)
                return@setOnClickListener
            }
            val updated = ServiceBridge.configRepository.updateConfig {
                it.copy(launcherTakeoverEnabled = !it.launcherTakeoverEnabled)
            }
            Toast.makeText(
                this,
                if (updated.launcherTakeoverEnabled) {
                    "Home Koruması AÇIK: Home tuşuna basınca Kumandan açılacak."
                } else {
                    "Home Koruması KAPALI."
                },
                Toast.LENGTH_SHORT
            ).show()
        }

        btnLauncherShowHidden.setOnClickListener {
            showHiddenApps = !showHiddenApps
            applyAppListsIfNeeded(ServiceBridge.configRepository.currentConfig())
        }

        btnLauncherRefreshApps.setOnClickListener {
            Toast.makeText(this, "Uygulama listesi yenileniyor...", Toast.LENGTH_SHORT).show()
            reloadInstalledApps()
        }
    }

    private fun openInputsOrDialog(preferDialog: Boolean) {
        if (!preferDialog && TvSettingsNavigator.openTvInputs(this)) {
            return
        }
        val inputs = TvSettingsNavigator.getExternalTvInputs(this)
        if (inputs.isEmpty()) {
            if (preferDialog) {
                TvSettingsNavigator.openTvInputs(this)
            }
            return
        }
        val labels = inputs.map { it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("TV & HDMI Girişleri")
            .setItems(labels) { _, idx ->
                val (_, inputId) = inputs[idx]
                if (!TvSettingsNavigator.launchTvInput(this, inputId)) {
                    Toast.makeText(this, "Giriş açılamadı: ${inputs[idx].first}", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private var isRamCleaning: Boolean = false

    private fun readFreeRamMb(): Pair<Int, Int> {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mi)
        val totalMb = (mi.totalMem / (1024L * 1024L)).toInt()
        val procAvailMb = try {
            val raw = File("/proc/meminfo").readText()
            BufferAdvisor.parseMemAvailableKb(raw)?.div(1024L)?.toInt()
        } catch (_: Throwable) {
            null
        }
        val availMb = procAvailMb ?: (mi.availMem / (1024L * 1024L)).toInt()
        return availMb to totalMb
    }

    private fun boostMemoryAndCleanBackground() {
        if (isRamCleaning) return
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        isRamCleaning = true
        val appsSnapshot = cachedInstalledApps.map { it.packageName }
        val selfPkg = packageName
        val protectedPkgs = SonyDebloatCatalog.CRITICAL_PROTECTED_PACKAGES + setOf(
            selfPkg,
            "com.google.android.katniss",
            "com.google.android.tvlauncher",
            "com.google.android.leanbacklauncher"
        )

        lifecycleScope.launch {
            val (beforeMb, afterMb, totalMb, cleanedCount) = withContext(Dispatchers.IO) {
                val (before, total) = readFreeRamMb()
                var cleaned = 0
                for (pkg in appsSnapshot) {
                    if (pkg in protectedPkgs) continue
                    try {
                        am.killBackgroundProcesses(pkg)
                        cleaned++
                    } catch (_: Throwable) {
                    }
                }
                val (after, _) = readFreeRamMb()
                Quad(before, after, total, cleaned)
            }
            isRamCleaning = false
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(
                    this@LauncherActivity,
                    "🧹 Bellek ferahlatıldı ($cleanedCount uygulama tarandı) · Boş RAM: $beforeMb → $afterMb / $totalMb MB\n(Derin hızlandırma/onarım için basılı tutun)",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private data class Quad(val a: Int, val b: Int, val c: Int, val d: Int)

    private fun observeState() {
        lifecycleScope.launch {
            ServiceBridge.configRepository.watchHistory.collectLatest { history ->
                historyAdapter.submitList(history)
                launcherHistoryContainer.visibility = if (history.isEmpty()) View.GONE else View.VISIBLE
                updateTopBarDownFocus(hasHistory = history.isNotEmpty())
            }
        }
        lifecycleScope.launch {
            ServiceBridge.configRepository.bookmarks.collectLatest { bms ->
                bookmarkAdapter.submitList(bms)
                if (!initialFocusSettled) {
                    launcherBookmarksRv.post {
                        if (!initialFocusSettled && currentFocus == null) {
                            val firstHistory = if (launcherHistoryContainer.visibility == View.VISIBLE) {
                                launcherHistoryRv.getChildAt(0)
                            } else {
                                null
                            }
                            val firstCard = firstHistory ?: launcherBookmarksRv.getChildAt(0)
                            if (firstCard != null) {
                                firstCard.requestFocus()
                                initialFocusSettled = true
                            } else {
                                btnLauncherBrowser.requestFocus()
                                initialFocusSettled = true
                            }
                        } else if (currentFocus != null) {
                            initialFocusSettled = true
                        }
                    }
                }
            }
        }
        lifecycleScope.launch {
            ServiceBridge.configRepository.config.collectLatest { cfg ->
                refreshTopAndBottomBars(cfg, ServiceBridge.serviceConnected.value, ServiceBridge.localServerUrl.value)
                applyAppListsIfNeeded(cfg)
            }
        }
        lifecycleScope.launch {
            ServiceBridge.serviceConnected.collectLatest { connected ->
                refreshTopAndBottomBars(
                    ServiceBridge.configRepository.currentConfig(),
                    connected,
                    ServiceBridge.localServerUrl.value
                )
            }
        }
        lifecycleScope.launch {
            ServiceBridge.localServerUrl.collectLatest { url ->
                refreshTopAndBottomBars(
                    ServiceBridge.configRepository.currentConfig(),
                    ServiceBridge.serviceConnected.value,
                    url
                )
            }
        }
    }

    private fun updateTopBarDownFocus(hasHistory: Boolean) {
        val targetId = if (hasHistory) R.id.launcherHistoryRv else R.id.launcherBookmarksRv
        btnLauncherBrowser.nextFocusDownId = targetId
        btnLauncherInputs.nextFocusDownId = targetId
        btnLauncherRamClean.nextFocusDownId = targetId
        btnLauncherSettings.nextFocusDownId = targetId
        launcherServiceBadge.nextFocusDownId = targetId
    }

    private fun showWatchHistoryDialog(item: com.kumandan.tv.core.WatchHistoryItem) {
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
                    0 -> openBrowser(item.url)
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

    private fun refreshTopAndBottomBars(
        cfg: AppConfig,
        serviceConnected: Boolean,
        localUrl: String?
    ) {
        if (serviceConnected) {
            launcherServiceBadge.text = "● Aktif (${ServiceBridge.configRepository.currentRules().size} kural)"
            launcherServiceBadge.setTextColor(getColor(R.color.accent_green))
        } else {
            launcherServiceBadge.text = "● Kurulum Gerekli (Ayarları Aç)"
            launcherServiceBadge.setTextColor(getColor(R.color.accent_amber))
        }

        val ip = LanWebServer.getLocalIpAddress()
        val displayUrl = localUrl ?: ip?.let { "http://$it:${cfg.webServerPort}" } ?: "Ağ bekleniyor"
        val pinHint = if (cfg.webPinEnabled && cfg.webPinCode.isNotBlank()) " · PIN: ${cfg.webPinCode}" else ""
        launcherWebPill.text = "Telefon Web Paneli: $displayUrl$pinHint"

        btnLauncherTakeover.text =
            "Home Koruması (ADB'siz): ${if (cfg.launcherTakeoverEnabled) "AÇIK" else "KAPALI"}"
        btnLauncherTakeover.setBackgroundResource(
            if (cfg.launcherTakeoverEnabled) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
    }

    private fun reloadInstalledApps() {
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { queryInstalledApps() }
            cachedInstalledApps = loaded
            lastGridKey = null
            applyAppListsIfNeeded(ServiceBridge.configRepository.currentConfig())
        }
    }

    private fun applyAppListsIfNeeded(cfg: AppConfig) {
        if (cachedInstalledApps.isEmpty()) return

        val nextKey = LauncherStateHelper.computeGridKey(
            appPackages = cachedInstalledApps.map { it.packageName },
            pinnedPackages = cfg.pinnedPackages,
            hiddenPackages = cfg.hiddenPackages,
            showHidden = showHiddenApps
        )
        if (nextKey == lastGridKey) {
            return
        }
        lastGridKey = nextKey

        val iconMap = cachedInstalledApps.associate { it.packageName to it.icon }
        val entries = cachedInstalledApps.map {
            AppEntry(packageName = it.packageName, label = it.label)
        }
        val sections = LauncherStateHelper.computeSections(
            apps = entries,
            pinnedPackages = cfg.pinnedPackages,
            hiddenPackages = cfg.hiddenPackages,
            showHidden = showHiddenApps
        )

        val favoriteItems = sections.favorites.map { entry ->
            LauncherAppItem(
                packageName = entry.packageName,
                label = entry.label,
                icon = iconMap[entry.packageName],
                isPinned = entry.isPinned,
                isHidden = entry.isHidden
            )
        }
        val visibleItems = sections.visibleAll.map { entry ->
            LauncherAppItem(
                packageName = entry.packageName,
                label = entry.label,
                icon = iconMap[entry.packageName],
                isPinned = entry.isPinned,
                isHidden = entry.isHidden
            )
        }

        if (favoriteItems.isEmpty()) {
            favoritesHeaderText.visibility = View.GONE
            launcherFavoritesRv.visibility = View.GONE
        } else {
            favoritesHeaderText.visibility = View.VISIBLE
            launcherFavoritesRv.visibility = View.VISIBLE
            favoritesHeaderText.text = if (cfg.pinnedPackages.isNotEmpty()) {
                "Favori Uygulamalar (${favoriteItems.size}) — Sıralamak/Kaldırmak için OK basılı tutun"
            } else {
                "Önerilen Medya Uygulamaları (Sabitlemek/Gizlemek için OK basılı tutun)"
            }
        }
        favoritesAdapter.submitList(favoriteItems)

        allAppsHeaderText.text = "Tüm Uygulamalar (${visibleItems.size})"
        allAppsAdapter.submitList(visibleItems)

        btnLauncherShowHidden.text = if (showHiddenApps) {
            "Gizliler: Gösteriliyor (${sections.hiddenCount})"
        } else {
            "Gizliler: Gizli (${sections.hiddenCount})"
        }
    }

    private fun queryInstalledApps(): List<LauncherAppItem> {
        val pm = packageManager
        val map = linkedMapOf<String, LauncherAppItem>()
        val leanbackIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val resolveInfos = pm.queryIntentActivities(leanbackIntent, PackageManager.MATCH_ALL) +
            pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)

        for (ri in resolveInfos) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == packageName) continue
            if (!map.containsKey(pkg)) {
                val label = ri.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrBlank() } ?: pkg
                val icon = try {
                    ri.loadIcon(pm)
                } catch (_: Throwable) {
                    null
                }
                map[pkg] = LauncherAppItem(pkg, label, icon, isPinned = false, isHidden = false)
            }
        }
        return map.values.sortedBy { it.label.lowercase() }
    }

    private fun showAppContextDialog(app: LauncherAppItem) {
        val pinLabel = if (app.isPinned) "Favoriden Çıkar" else "⭐ Favoriye Sabitle"
        val hideLabel = if (app.isHidden) "👁️ Gizliden Çıkar" else "🙈 Uygulamayı Gizle"

        val options = mutableListOf("Uygulamayı Aç", pinLabel)
        if (app.isPinned) {
            options.add("⬅️ Favorilerde Sola Taşı")
            options.add("➡️ Favorilerde Sağa Taşı")
        }
        options.add(hideLabel)
        options.add("ℹ️ Uygulama Bilgisi")

        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "Uygulamayı Aç" -> ServiceBridge.launchTargetApp(app.packageName)
                    pinLabel -> {
                        ServiceBridge.configRepository.updateConfig { cur ->
                            val list = cur.pinnedPackages.toMutableList()
                            if (app.packageName in list) list.remove(app.packageName) else list.add(app.packageName)
                            cur.copy(pinnedPackages = list)
                        }
                    }
                    "⬅️ Favorilerde Sola Taşı" -> ServiceBridge.configRepository.movePinnedApp(app.packageName, -1)
                    "➡️ Favorilerde Sağa Taşı" -> ServiceBridge.configRepository.movePinnedApp(app.packageName, +1)
                    hideLabel -> {
                        ServiceBridge.configRepository.updateConfig { cur ->
                            val list = cur.hiddenPackages.toMutableList()
                            if (app.packageName in list) list.remove(app.packageName) else list.add(app.packageName)
                            cur.copy(hiddenPackages = list)
                        }
                    }
                    "ℹ️ Uygulama Bilgisi" -> openAppInfo(app.packageName)
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun openAppInfo(pkg: String) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
            startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    private fun showBookmarkDialog(bm: WebBookmark) {
        AlertDialog.Builder(this)
            .setTitle(bm.title)
            .setItems(
                arrayOf(
                    "Tarayıcıda Aç",
                    "🔎 Güncel Adresi Bul (Google)",
                    "Düzenle",
                    "⬅️ Sola Taşı",
                    "➡️ Sağa Taşı",
                    "Sil"
                )
            ) { _, which ->
                when (which) {
                    0 -> openBrowser(bm.url)
                    1 -> {
                        val siteName = bm.title.substringBefore('(').trim()
                        openBrowser("$siteName güncel giriş adresi")
                    }
                    2 -> showEditBookmarkDialog(bm)
                    3 -> ServiceBridge.configRepository.moveBookmark(bm.id, -1)
                    4 -> ServiceBridge.configRepository.moveBookmark(bm.id, +1)
                    5 -> ServiceBridge.configRepository.deleteBookmark(bm.id)
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showEditBookmarkDialog(existing: WebBookmark?) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 12)
        }
        val titleInput = EditText(this).apply {
            hint = "Site Başlığı (örn. Dizi / Film)"
            setText(existing?.title ?: "")
            setSingleLine()
        }
        val urlInput = EditText(this).apply {
            hint = "URL (örn. https://...)"
            setText(existing?.url ?: "")
            setSingleLine()
        }
        container.addView(titleInput)
        container.addView(urlInput)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Hızlı Giriş Ekle" else "Kısayolu Düzenle")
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
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun openBrowser(url: String?) {
        val intent = Intent(this, BrowserActivity::class.java)
        if (!url.isNullOrBlank()) {
            intent.putExtra(BrowserActivity.EXTRA_INITIAL_URL, url)
        }
        startActivity(intent)
    }

    private fun openSettings(tabIndex: Int) {
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_INITIAL_TAB, tabIndex)
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        if (packageReceiverRegistered) {
            try {
                unregisterReceiver(packageChangeReceiver)
            } catch (_: Throwable) {
            }
            packageReceiverRegistered = false
        }
        super.onDestroy()
    }
}
