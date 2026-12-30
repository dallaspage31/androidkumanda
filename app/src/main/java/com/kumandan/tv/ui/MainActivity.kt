package com.kumandan.tv.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kumandan.tv.BuildConfig
import com.kumandan.tv.R
import com.kumandan.tv.adb.AccessibilitySelfHealer
import com.kumandan.tv.adb.SonyDebloatCatalog
import com.kumandan.tv.adb.TvBoosterManager
import com.kumandan.tv.core.AppConfig
import com.kumandan.tv.core.ButtonActionType
import com.kumandan.tv.core.ButtonRule
import com.kumandan.tv.core.ConfigRepository
import com.kumandan.tv.core.EmergencyResetTracker
import com.kumandan.tv.core.KeyLearner
import com.kumandan.tv.core.WebBookmark
import com.kumandan.tv.keyboard.KeyboardSetupHelper
import com.kumandan.tv.network.LanWebServer
import com.kumandan.tv.network.OtaUpdater
import com.kumandan.tv.service.KumandanKeepAliveService
import com.kumandan.tv.service.ServiceBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private lateinit var navButtons: List<Button>
    private lateinit var panels: List<View>
    private lateinit var sidebarQuickStatus: TextView

    // Status panel
    private lateinit var statusTitleText: TextView
    private lateinit var statusSubtitleText: TextView
    private lateinit var statusAccessibilityText: TextView
    private lateinit var statusInstallPermText: TextView
    private lateinit var statusRulesCountText: TextView
    private lateinit var statusDeviceInfoText: TextView
    private lateinit var statusWebUrlText: TextView
    private lateinit var statusKeyboardText: TextView
    private lateinit var btnOpenAccessibility: Button
    private lateinit var btnOpenInstallPerm: Button
    private lateinit var btnBackToLauncher: Button
    private lateinit var btnToggleLauncherTakeover: Button
    private lateinit var btnActivateKeyboard: Button
    private lateinit var btnEmergencyReset: Button

    // Buttons panel
    private lateinit var btnStartLearnKey: Button
    private lateinit var btnQuickLearn1x: Button
    private lateinit var btnSonyPresets: Button
    private lateinit var btnRecentKeys: Button
    private lateinit var btnToggleWatchdog: Button
    private lateinit var btnToggleAlwaysBlockLiveTv: Button
    private lateinit var buttonsEmptyHint: TextView
    private lateinit var rulesAdapter: RulesAdapter

    // Booster (On-TV Local ADB) panel
    private lateinit var boosterRamAndAdbStatusText: TextView
    private lateinit var btnBoosterOpenDevOpts: Button
    private lateinit var btnBoosterConnectAdb: Button
    private lateinit var btnBoosterRunSafeDebloat: Button
    private lateinit var btnBoosterRestoreAll: Button
    private lateinit var btnBoosterFreezeStockLauncher: Button
    private lateinit var btnBoosterPartnerAndApps: Button
    private lateinit var btnBoosterRepairCompat: Button
    private lateinit var btnBoosterInspectDisabled: Button
    private lateinit var boosterOutputText: TextView
    private lateinit var boosterManager: TvBoosterManager
    private var boosterBusy: Boolean = false

    // Browser panel
    private lateinit var browserPanelSummaryText: TextView
    private lateinit var btnBrowserOpenNow: Button
    private lateinit var btnBrowserAddShortcut: Button
    private lateinit var btnBrowserRestoreDefaults: Button
    private lateinit var btnBrowserToggleAdBlock: Button
    private lateinit var btnBrowserToggleRedirect: Button
    private lateinit var btnBrowserToggleUa: Button
    private lateinit var btnBrowserCycleZoom: Button
    private lateinit var btnBrowserCycleCursor: Button
    private lateinit var btnBrowserClearData: Button
    private lateinit var btnBrowserToggleEngine: Button
    private lateinit var btnBrowserToggleNavMode: Button

    // Web, OTA, USB & Logs panel
    private lateinit var webAddressBanner: TextView
    private lateinit var btnToggleWebServer: Button
    private lateinit var btnToggleWebPin: Button
    private lateinit var otaUrlEdit: EditText
    private lateinit var btnRunOta: Button
    private lateinit var btnForceOta: Button
    private lateinit var otaStatusText: TextView
    private lateinit var btnUsbInstallApk: Button
    private lateinit var btnUsbExportBackup: Button
    private lateinit var btnUsbImportBackup: Button
    private lateinit var logsScrollView: ScrollView
    private lateinit var logsTextView: TextView

    private var activeLearnDialog: AlertDialog? = null
    private val backupResetTracker = EmergencyResetTracker(requiredCount = 4, windowMs = 2500L)
    private var currentTabIndex: Int = 0
    private var pendingRuleDraft: ButtonRule? = null
    private var pendingStorageAction: (() -> Unit)? = null

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingStorageAction
        pendingStorageAction = null
        if (granted) {
            action?.invoke()
        } else {
            Toast.makeText(
                this,
                "USB dosyalarını okuyabilmek için depolama izni gerekiyor.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        boosterManager = TvBoosterManager(
            context = this,
            configRepository = ServiceBridge.configRepository,
            logger = ServiceBridge.logger
        )

        bindViews()
        setupNavigation()
        setupStatusPanel()
        setupButtonsPanel()
        setupBoosterPanel()
        setupBrowserPanel()
        setupWebUsbAndLogsPanel()
        observeState()

        ensureKeepAliveStarted()
        val initialTab = intent?.getIntExtra(EXTRA_INITIAL_TAB, 0)?.coerceIn(0, 4) ?: 0
        selectTab(initialTab)

        val serviceOk = ServiceBridge.serviceConnected.value || isAccessibilityServiceEnabledInSystem()
        when {
            initialTab != 0 -> navButtons[initialTab].requestFocus()
            !serviceOk -> btnOpenAccessibility.requestFocus()
            !OtaUpdater.canInstallPackages(this) -> btnOpenInstallPerm.requestFocus()
            else -> navButtons[0].requestFocus()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val tab = intent.getIntExtra(EXTRA_INITIAL_TAB, -1)
        if (tab in 0..4) {
            selectTab(tab)
            navButtons[tab].requestFocus()
        }
    }

    override fun onResume() {
        super.onResume()
        ServiceBridge.setSettingsUiForeground(true)
        AccessibilitySelfHealer.ensureEnabledIfPermitted(this)
        refreshStatusViews(
            ServiceBridge.configRepository.currentConfig(),
            ServiceBridge.configRepository.currentRules(),
            ServiceBridge.serviceConnected.value
        )
        refreshBoosterPanelStatus()
    }

    override fun onPause() {
        ServiceBridge.setSettingsUiForeground(false)
        super.onPause()
    }

    override fun onDestroy() {
        activeLearnDialog?.dismiss()
        activeLearnDialog = null
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!ServiceBridge.serviceConnected.value &&
            !ServiceBridge.isLearningActive() &&
            event.action == KeyEvent.ACTION_DOWN &&
            event.repeatCount == 0
        ) {
            val progress = backupResetTracker.onKey(
                keyCode = event.keyCode,
                action = EmergencyResetTracker.ACTION_DOWN,
                repeatCount = event.repeatCount,
                nowMs = SystemClock.uptimeMillis(),
                allowBackKey = true
            )
            if (progress.triggered) {
                ServiceBridge.performFullReset("Menü 4x EXIT/Geri")
                Toast.makeText(
                    this,
                    "✅ Kumandan sıfırlandı! Tüm tuş kuralları temizlendi.",
                    Toast.LENGTH_LONG
                ).show()
                return true
            } else if (progress.count in 2..3) {
                Toast.makeText(
                    this,
                    "Sıfırlamak için ${progress.required - progress.count} kez daha basın",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        return super.dispatchKeyEvent(event)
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
        findViewById<TextView>(R.id.sidebarVersionText).text =
            "v${BuildConfig.VERSION_NAME} · Sony TV & Launcher"
        sidebarQuickStatus = findViewById(R.id.sidebarQuickStatus)

        navButtons = listOf(
            findViewById(R.id.navStatusBtn),
            findViewById(R.id.navButtonsBtn),
            findViewById(R.id.navBoosterBtn),
            findViewById(R.id.navBrowserBtn),
            findViewById(R.id.navWebBtn)
        )
        panels = listOf(
            findViewById(R.id.panelStatus),
            findViewById(R.id.panelButtons),
            findViewById(R.id.panelBooster),
            findViewById(R.id.panelBrowser),
            findViewById(R.id.panelWeb)
        )

        statusTitleText = findViewById(R.id.statusTitleText)
        statusSubtitleText = findViewById(R.id.statusSubtitleText)
        statusAccessibilityText = findViewById(R.id.statusAccessibilityText)
        statusInstallPermText = findViewById(R.id.statusInstallPermText)
        statusRulesCountText = findViewById(R.id.statusRulesCountText)
        statusDeviceInfoText = findViewById(R.id.statusDeviceInfoText)
        statusWebUrlText = findViewById(R.id.statusWebUrlText)
        statusKeyboardText = findViewById(R.id.statusKeyboardText)
        btnOpenAccessibility = findViewById(R.id.btnOpenAccessibility)
        btnOpenInstallPerm = findViewById(R.id.btnOpenInstallPerm)
        btnBackToLauncher = findViewById(R.id.btnBackToLauncher)
        btnToggleLauncherTakeover = findViewById(R.id.btnToggleLauncherTakeover)
        btnActivateKeyboard = findViewById(R.id.btnActivateKeyboard)
        btnEmergencyReset = findViewById(R.id.btnEmergencyReset)

        btnStartLearnKey = findViewById(R.id.btnStartLearnKey)
        btnQuickLearn1x = findViewById(R.id.btnQuickLearn1x)
        btnSonyPresets = findViewById(R.id.btnSonyPresets)
        btnRecentKeys = findViewById(R.id.btnRecentKeys)
        btnToggleWatchdog = findViewById(R.id.btnToggleWatchdog)
        btnToggleAlwaysBlockLiveTv = findViewById(R.id.btnToggleAlwaysBlockLiveTv)
        buttonsEmptyHint = findViewById(R.id.buttonsEmptyHint)

        boosterRamAndAdbStatusText = findViewById(R.id.boosterRamAndAdbStatusText)
        btnBoosterOpenDevOpts = findViewById(R.id.btnBoosterOpenDevOpts)
        btnBoosterConnectAdb = findViewById(R.id.btnBoosterConnectAdb)
        btnBoosterRunSafeDebloat = findViewById(R.id.btnBoosterRunSafeDebloat)
        btnBoosterRestoreAll = findViewById(R.id.btnBoosterRestoreAll)
        btnBoosterFreezeStockLauncher = findViewById(R.id.btnBoosterFreezeStockLauncher)
        btnBoosterPartnerAndApps = findViewById(R.id.btnBoosterPartnerAndApps)
        btnBoosterRepairCompat = findViewById(R.id.btnBoosterRepairCompat)
        btnBoosterInspectDisabled = findViewById(R.id.btnBoosterInspectDisabled)
        boosterOutputText = findViewById(R.id.boosterOutputText)

        browserPanelSummaryText = findViewById(R.id.browserPanelSummaryText)
        btnBrowserOpenNow = findViewById(R.id.btnBrowserOpenNow)
        btnBrowserAddShortcut = findViewById(R.id.btnBrowserAddShortcut)
        btnBrowserRestoreDefaults = findViewById(R.id.btnBrowserRestoreDefaults)
        btnBrowserToggleAdBlock = findViewById(R.id.btnBrowserToggleAdBlock)
        btnBrowserToggleRedirect = findViewById(R.id.btnBrowserToggleRedirect)
        btnBrowserToggleUa = findViewById(R.id.btnBrowserToggleUa)
        btnBrowserCycleZoom = findViewById(R.id.btnBrowserCycleZoom)
        btnBrowserCycleCursor = findViewById(R.id.btnBrowserCycleCursor)
        btnBrowserClearData = findViewById(R.id.btnBrowserClearData)
        btnBrowserToggleEngine = findViewById(R.id.btnBrowserToggleEngine)
        btnBrowserToggleNavMode = findViewById(R.id.btnBrowserToggleNavMode)

        webAddressBanner = findViewById(R.id.webAddressBanner)
        btnToggleWebServer = findViewById(R.id.btnToggleWebServer)
        btnToggleWebPin = findViewById(R.id.btnToggleWebPin)
        otaUrlEdit = findViewById(R.id.otaUrlEdit)
        btnRunOta = findViewById(R.id.btnRunOta)
        btnForceOta = findViewById(R.id.btnForceOta)
        otaStatusText = findViewById(R.id.otaStatusText)
        btnUsbInstallApk = findViewById(R.id.btnUsbInstallApk)
        btnUsbExportBackup = findViewById(R.id.btnUsbExportBackup)
        btnUsbImportBackup = findViewById(R.id.btnUsbImportBackup)
        logsScrollView = findViewById(R.id.logsScrollView)
        logsTextView = findViewById(R.id.logsTextView)
    }

    private fun setupNavigation() {
        navButtons.forEachIndexed { idx, btn ->
            btn.setOnClickListener { selectTab(idx) }
            btn.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    selectTab(idx)
                }
            }
        }
    }

    private fun selectTab(index: Int) {
        currentTabIndex = index
        navButtons.forEachIndexed { idx, btn -> btn.isSelected = (idx == index) }
        panels.forEachIndexed { idx, view ->
            view.visibility = if (idx == index) View.VISIBLE else View.GONE
        }
        when (index) {
            2 -> refreshBoosterPanelStatus()
            3 -> refreshBrowserPanel(
                ServiceBridge.configRepository.currentConfig(),
                ServiceBridge.configRepository.currentBookmarks().size
            )
            4 -> {
                logsTextView.text = ServiceBridge.logger.dumpPlainText()
                logsScrollView.post {
                    logsScrollView.scrollTo(0, logsTextView.bottom)
                }
            }
        }
    }

    private fun setupStatusPanel() {
        btnOpenAccessibility.setOnClickListener {
            TvSettingsNavigator.openAccessibilitySettings(this)
        }
        btnOpenInstallPerm.setOnClickListener {
            TvSettingsNavigator.openUnknownSourcesSettings(this)
        }
        btnBackToLauncher.setOnClickListener {
            val intent = Intent(this, LauncherActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(intent)
        }
        btnToggleLauncherTakeover.setOnClickListener {
            ServiceBridge.configRepository.updateConfig {
                it.copy(launcherTakeoverEnabled = !it.launcherTakeoverEnabled)
            }
        }
        btnActivateKeyboard.setOnClickListener {
            KeyboardSetupHelper.activateOrOpenSettings(this)
            refreshStatusViews(
                ServiceBridge.configRepository.currentConfig(),
                ServiceBridge.configRepository.currentRules(),
                ServiceBridge.serviceConnected.value
            )
        }
        btnEmergencyReset.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Tüm Ayarları Sıfırla?")
                .setMessage(
                    "Kayıtlı tüm tuş kuralları silinecek ve sistem ayarları varsayılana dönecek. Yerel Web Paneli ve kısayollar korunacaktır."
                )
                .setPositiveButton("Evet, Sıfırla") { _, _ ->
                    ServiceBridge.performFullReset("Menü Onayı")
                    Toast.makeText(this, "✅ Tüm kurallar ve ayarlar sıfırlandı.", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Vazgeç", null)
                .show()
        }
    }

    private fun setupButtonsPanel() {
        btnStartLearnKey.setOnClickListener { startKeyLearningFlow(requiredCount = 3) }
        btnQuickLearn1x.setOnClickListener { startKeyLearningFlow(requiredCount = 1) }
        btnSonyPresets.setOnClickListener { showSonyPresetsPicker() }
        btnRecentKeys.setOnClickListener { showRecentKeysPicker() }

        btnToggleWatchdog.setOnClickListener {
            ServiceBridge.configRepository.updateConfig {
                it.copy(watchdogEnabled = !it.watchdogEnabled)
            }
        }
        btnToggleAlwaysBlockLiveTv.setOnClickListener {
            val updated = ServiceBridge.configRepository.updateConfig {
                it.copy(alwaysBlockLiveTv = !it.alwaysBlockLiveTv)
            }
            if (updated.alwaysBlockLiveTv) {
                Toast.makeText(
                    this,
                    "Canlı TV kalıcı engeli AÇILDI. HDMI girişine Launcher'daki 📺 HDMI tuşundan geçebilirsiniz.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        rulesAdapter = RulesAdapter(
            onToggle = { rule ->
                val toggled = ServiceBridge.configRepository.toggleRuleEnabled(rule.id)
                if (toggled != null) {
                    Toast.makeText(
                        this,
                        "${toggled.label}: ${if (toggled.enabled) "Aktif" else "Pasif"}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onEdit = { rule -> showRuleEditorDialog(rule) },
            onDelete = { rule ->
                ServiceBridge.configRepository.deleteRule(rule.id)
                ServiceBridge.logger.log("KEY", "Kural silindi: ${rule.label}")
            }
        )
        val rv = findViewById<RecyclerView>(R.id.rulesRecyclerView)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = rulesAdapter
        rv.itemAnimator = null
    }

    private fun setupBoosterPanel() {
        btnBoosterOpenDevOpts.setOnClickListener {
            TvSettingsNavigator.openDeveloperOptions(this)
        }

        btnBoosterConnectAdb.setOnClickListener {
            runAdbTask("Yerel ADB Bağlantısı") { onWait, onProg ->
                boosterManager.testAndPairLocalAdb(onWait, onProg)
            }
        }

        btnBoosterRunSafeDebloat.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("🚀 Sony KD-55XF9005 Güvenli Hızlandırma")
                .setMessage(
                    "Gereksiz Sony/Google arka plan servisleri (ekran koruyucu, demo modu, promosyonlar, Samba telemetri, eski yazılımlar) kullanıcı bazında uyutulacak (~500 MB RAM açılır).\n\n" +
                        "HDMI 1–4, tuner, TV ayarları ve WebView kesinlikle korunur ve istediğin an 'Tümünü Geri Aç' ile döndürebilirsin. Başlatılsın mı?"
                )
                .setPositiveButton("Evet, Hızlandır") { _, _ ->
                    runAdbTask("Güvenli Hızlandırma") { onWait, onProg ->
                        boosterManager.runSafeSonyDebloat(onWait, onProg).map { it.reportText }
                    }
                }
                .setNegativeButton("İptal", null)
                .show()
        }

        btnBoosterRestoreAll.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("♻️ Tüm Paketleri Geri Aç?")
                .setMessage("Daha önce uyutulan tüm Sony/Google uygulamaları ve animasyon ölçekleri fabrika haline geri açılacak.")
                .setPositiveButton("Evet, Geri Aç") { _, _ ->
                    runAdbTask("Geri Yükleme") { onWait, onProg ->
                        boosterManager.restoreAllDebloatedPackages(onWait, onProg)
                    }
                }
                .setNegativeButton("İptal", null)
                .show()
        }

        btnBoosterFreezeStockLauncher.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("🏠 Stok Google TV Launcher Yönetimi")
                .setItems(
                    arrayOf(
                        "🔒 Stok Launcher'ı Dondur (Home tuşu anında Kumandan açar · ~80 MB RAM tasarrufu)",
                        "♻️ Stok Launcher'ı Geri Aç"
                    )
                ) { _, which ->
                    val freeze = which == 0
                    runAdbTask("Launcher Güncelleme") { onWait, onProg ->
                        boosterManager.setStockLauncherFrozen(freeze, onWait, onProg)
                    }
                }
                .setNegativeButton("Vazgeç", null)
                .show()
        }

        btnBoosterPartnerAndApps.setOnClickListener {
            openPartnerAndAppsChecklist()
        }

        btnBoosterRepairCompat.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("🔧 Tarayıcı & Google Uyumunu Onar")
                .setMessage(
                    "Önceki hızlandırmalarda uyutulmuş olabilecek Sony/Google tarayıcı uyumluluk paketleri " +
                        "(Vewd/WebApp, Google Feedback, Takvim/Kişiler sağlayıcıları) ile Chrome/WebView/Play Services kontrol edilip geri açılır; " +
                        "animatör süresi web/Cloudflare uyumu için 0.5x yapılır.\n\n" +
                        "Uyutulan Sony çöpleri (Samba, Demo, Promosyonlar vb.) kapalı kalmaya devam eder. Başlatılsın mı?"
                )
                .setPositiveButton("Evet, Onar") { _, _ ->
                    runAdbTask("Tarayıcı & Google Uyumu Onarımı") { onWait, onProg ->
                        boosterManager.repairWebAndGoogleCompat(onWait, onProg)
                    }
                }
                .setNegativeButton("İptal", null)
                .show()
        }

        btnBoosterInspectDisabled.setOnClickListener {
            openDisabledPackagesInspector()
        }
    }

    private fun refreshBoosterPanelStatus() {
        val (freeMb, totalMb) = boosterManager.readRamMb()
        val adbKeyOk = boosterManager.hasKeyPair()
        val autoAccOk = AccessibilitySelfHealer.hasSecureSettingsPermission(this)
        boosterRamAndAdbStatusText.text =
            "Boş RAM: $freeMb / $totalMb MB  ·  ADB Anahtarı: ${if (adbKeyOk) "✅ Hazır" else "İlk eşleme bekleniyor"}  ·  " +
            "Oto-Erişilebilirlik: ${if (autoAccOk) "✅ Aktif" else "Kapalı"}"
    }

    private fun runAdbTask(
        title: String,
        block: suspend (onWaitAuth: () -> Unit, onProg: (String) -> Unit) -> Result<String>
    ) {
        if (boosterBusy) {
            Toast.makeText(this, "Önceki ADB işlemi devam ediyor, bekleyin...", Toast.LENGTH_SHORT).show()
            return
        }
        boosterBusy = true
        boosterOutputText.text = "⏳ $title başlatılıyor..."

        val onWaitAuth: () -> Unit = {
            runOnUiThread {
                boosterOutputText.text =
                    "👀 TV ekranında 'USB/Ağ hata ayıklamaya izin verilsin mi?' penceresi çıktığında\n" +
                    "'Bu bilgisayardan her zaman izin ver' kutucuğunu işaretleyip TAMAM'a basın!"
                Toast.makeText(
                    this,
                    "👀 Ekrandaki 'Hata ayıklamaya izin ver' penceresine Tamam deyin!",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        val onProgress: (String) -> Unit = { msg ->
            runOnUiThread {
                boosterOutputText.text = msg
            }
        }

        lifecycleScope.launch {
            val res = block(onWaitAuth, onProgress)
            boosterBusy = false
            res.fold(
                onSuccess = { msg ->
                    boosterOutputText.text = msg
                    refreshBoosterPanelStatus()
                    refreshStatusViews(
                        ServiceBridge.configRepository.currentConfig(),
                        ServiceBridge.configRepository.currentRules(),
                        ServiceBridge.serviceConnected.value
                    )
                },
                onFailure = { err ->
                    val errText = "❌ $title başarısız:\n${err.message}\n\n" +
                        "Kontrol Listesi:\n" +
                        "1. TV Ayarlar → Cihaz Tercihleri → Hakkında → Yapı numarasına 7 kez basın\n" +
                        "2. Geliştirici Seçenekleri → ADB Hata Ayıklama = AÇIK yapın\n" +
                        "3. Ekranda çıkan onay kutusuna Tamam deyin."
                    boosterOutputText.text = errText
                    ServiceBridge.logger.log("SYS", "ADB hatası ($title): ${err.message}")
                }
            )
        }
    }

    private fun openPartnerAndAppsChecklist() {
        if (boosterBusy) return
        boosterBusy = true
        boosterOutputText.text = "⏳ Mevcut paket durumları TV'den okunuyor..."

        lifecycleScope.launch {
            val disabledRes = boosterManager.getDisabledPackagesSet {
                runOnUiThread {
                    boosterOutputText.text = "👀 Ekrandaki 'Hata ayıklamaya izin ver' uyarısına Tamam deyin!"
                }
            }
            boosterBusy = false

            disabledRes.fold(
                onSuccess = { disabledSet ->
                    val entries = SonyDebloatCatalog.PARTNER_KEY_ENTRIES +
                        SonyDebloatCatalog.OPTIONAL_HEAVY_STREAMING_PACKAGES
                    val labels = entries.map { "${it.label}\n(${it.packageName})" }.toTypedArray()
                    val checked = BooleanArray(entries.size) { i ->
                        entries[i].packageName in disabledSet
                    }
                    boosterOutputText.text = "Paket listesi yüklendi. İşaretliler şu an uyutulmuş durumda."

                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("🎮 PartnerKey & Önyüklü Uygulamaları Seç")
                        .setMultiChoiceItems(labels, checked) { _, idx, isChecked ->
                            checked[idx] = isChecked
                        }
                        .setPositiveButton("Uygula (Seçilileri Uyut / İşaretsizleri Aç)") { _, _ ->
                            val toFreeze = entries.indices
                                .filter { checked[it] }
                                .map { entries[it].packageName }
                            val toEnable = entries.indices
                                .filter { !checked[it] && entries[it].packageName in disabledSet }
                                .map { entries[it].packageName }

                            runAdbTask("Paket Durumları Güncelleme") { onWait, onProg ->
                                val outParts = mutableListOf<String>()
                                if (toFreeze.isNotEmpty()) {
                                    val r1 = boosterManager.setPackagesFrozen(toFreeze, freeze = true, onWait, onProg)
                                    r1.getOrNull()?.let { outParts.add(it) }
                                }
                                if (toEnable.isNotEmpty()) {
                                    val r2 = boosterManager.setPackagesFrozen(toEnable, freeze = false, onWait, onProg)
                                    r2.getOrNull()?.let { outParts.add(it) }
                                }
                                if (outParts.isEmpty()) {
                                    Result.success("Değişiklik yapılmadı.")
                                } else {
                                    Result.success(outParts.joinToString("\n\n"))
                                }
                            }
                        }
                        .setNegativeButton("İptal", null)
                        .show()
                },
                onFailure = { err ->
                    boosterOutputText.text = "❌ Paket listesi okunamadı:\n${err.message}"
                }
            )
        }
    }

    private fun openDisabledPackagesInspector() {
        if (boosterBusy) return
        boosterBusy = true
        boosterOutputText.text = "⏳ TV'de uyutulmuş paketler taranıyor..."

        lifecycleScope.launch {
            val disabledRes = boosterManager.getDisabledPackagesSet {
                runOnUiThread {
                    boosterOutputText.text = "👀 Ekrandaki 'Hata ayıklamaya izin ver' uyarısına Tamam deyin!"
                }
            }
            boosterBusy = false

            disabledRes.fold(
                onSuccess = { disabledSet ->
                    val sorted = disabledSet.sorted()
                    if (sorted.isEmpty()) {
                        boosterOutputText.text = "✅ TV'de şu an uyutulmuş (devre dışı) paket görünmüyor."
                        Toast.makeText(
                            this@MainActivity,
                            "TV'de uyutulmuş paket bulunmadı.",
                            Toast.LENGTH_SHORT
                        ).show()
                        return@fold
                    }

                    val compatSet = SonyDebloatCatalog.WEB_AND_GOOGLE_COMPAT_ENTRIES
                        .map { it.packageName }
                        .toSet() + SonyDebloatCatalog.CRITICAL_PROTECTED_PACKAGES
                    val labels = sorted.map { pkg ->
                        val prefix = if (pkg in compatSet) "⚠️ [Önerilen] " else ""
                        "$prefix${SonyDebloatCatalog.friendlyLabelFor(pkg)}"
                    }.toTypedArray()
                    val checked = BooleanArray(sorted.size) { i -> sorted[i] in compatSet }
                    boosterOutputText.text = "📋 Toplam ${sorted.size} uyutulmuş paket bulundu. Geri açmak istediklerinizi seçin."

                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("📋 Uyutulan Paketler (${sorted.size}) — Açılacakları Seç")
                        .setMultiChoiceItems(labels, checked) { _, idx, isChecked ->
                            checked[idx] = isChecked
                        }
                        .setPositiveButton("♻️ Seçilileri Geri Aç") { _, _ ->
                            val toEnable = sorted.indices
                                .filter { checked[it] }
                                .map { sorted[it] }
                            if (toEnable.isEmpty()) {
                                Toast.makeText(this@MainActivity, "Geri açılacak paket seçilmedi.", Toast.LENGTH_SHORT).show()
                            } else {
                                runAdbTask("Seçili Paketleri Geri Açma") { onWait, onProg ->
                                    boosterManager.reEnableRawPackages(toEnable, onWait, onProg)
                                }
                            }
                        }
                        .setNeutralButton("🔧 Web/Google Uyumunu Onar") { _, _ ->
                            runAdbTask("Tarayıcı & Google Uyumu Onarımı") { onWait, onProg ->
                                boosterManager.repairWebAndGoogleCompat(onWait, onProg)
                            }
                        }
                        .setNegativeButton("Kapat", null)
                        .show()
                },
                onFailure = { err ->
                    boosterOutputText.text = "❌ Uyutulan paket listesi okunamadı:\n${err.message}"
                }
            )
        }
    }

    private fun setupBrowserPanel() {
        btnBrowserOpenNow.setOnClickListener { ServiceBridge.openBrowser(null) }
        btnBrowserAddShortcut.setOnClickListener { showAddBookmarkDialog() }
        btnBrowserRestoreDefaults.setOnClickListener {
            val added = ServiceBridge.configRepository.restoreDefaultBookmarks()
            Toast.makeText(
                this,
                if (added > 0) "✅ $added varsayılan kısayol eklendi." else "Tüm varsayılan kısayollar zaten mevcut.",
                Toast.LENGTH_SHORT
            ).show()
        }
        btnBrowserToggleAdBlock.setOnClickListener {
            ServiceBridge.configRepository.updateConfig { it.copy(adBlockEnabled = !it.adBlockEnabled) }
        }
        btnBrowserToggleRedirect.setOnClickListener {
            ServiceBridge.configRepository.updateConfig { it.copy(strictRedirectGuard = !it.strictRedirectGuard) }
        }
        btnBrowserToggleUa.setOnClickListener {
            ServiceBridge.configRepository.updateConfig { it.copy(desktopUserAgent = !it.desktopUserAgent) }
        }
        btnBrowserCycleZoom.setOnClickListener {
            val updated = ServiceBridge.configRepository.updateConfig { cur ->
                val nextZoom = when (cur.browserZoomPercent) {
                    100 -> 115
                    115 -> 130
                    130 -> 150
                    else -> 100
                }
                cur.copy(browserZoomPercent = nextZoom)
            }
            Toast.makeText(this, "Sayfa boyutu: %${updated.browserZoomPercent}", Toast.LENGTH_SHORT).show()
        }
        btnBrowserCycleCursor.setOnClickListener {
            val updated = ServiceBridge.configRepository.updateConfig { cur ->
                cur.copy(cursorSpeedMode = (cur.cursorSpeedMode + 1) % 3)
            }
            val label = when (updated.cursorSpeedMode) {
                0 -> "Hassas"
                2 -> "Hızlı"
                else -> "Dengeli"
            }
            Toast.makeText(this, "İmleç hızı: $label", Toast.LENGTH_SHORT).show()
        }
        btnBrowserClearData.setOnClickListener {
            try {
                WebStorage.getInstance().deleteAllData()
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                val tmpWebView = WebView(applicationContext)
                try {
                    tmpWebView.clearCache(true)
                } finally {
                    tmpWebView.destroy()
                }
                com.kumandan.tv.browser.GeckoRuntimeHost.clearStorageIfInitialized()
                Toast.makeText(this, "✅ Tarayıcı önbelleği ve çerezler temizlendi.", Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                Toast.makeText(this, "Temizleme hatası: ${t.message}", Toast.LENGTH_SHORT).show()
            }
        }
        btnBrowserToggleEngine.setOnClickListener {
            val updated = ServiceBridge.configRepository.updateConfig { cur ->
                val next = if (cur.browserEngine == AppConfig.ENGINE_GECKO) {
                    AppConfig.ENGINE_WEBVIEW
                } else {
                    AppConfig.ENGINE_GECKO
                }
                cur.copy(browserEngine = next)
            }
            Toast.makeText(
                this,
                if (updated.browserEngine == AppConfig.ENGINE_GECKO) {
                    "Tarayıcı Motoru: 🦊 Gömülü Firefox 153 ESR (GeckoView)"
                } else {
                    "Tarayıcı Motoru: 🌐 Sistem WebView (Hafif Yedek)"
                },
                Toast.LENGTH_SHORT
            ).show()
        }
        btnBrowserToggleNavMode.setOnClickListener {
            val updated = ServiceBridge.configRepository.updateConfig { cur ->
                val next = if (cur.browserNavMode == AppConfig.NAV_MODE_SMART_FOCUS) {
                    AppConfig.NAV_MODE_CURSOR
                } else {
                    AppConfig.NAV_MODE_SMART_FOCUS
                }
                cur.copy(browserNavMode = next)
            }
            Toast.makeText(
                this,
                if (updated.browserNavMode == AppConfig.NAV_MODE_SMART_FOCUS) {
                    "Kumanda Modu: 🎮 Akıllı TV Odak"
                } else {
                    "Kumanda Modu: 🎯 Serbest İmleç"
                },
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun setupWebUsbAndLogsPanel() {
        btnToggleWebServer.setOnClickListener {
            ServiceBridge.configRepository.updateConfig {
                it.copy(webServerEnabled = !it.webServerEnabled)
            }
        }
        btnToggleWebPin.setOnClickListener {
            val cur = ServiceBridge.configRepository.currentConfig()
            if (cur.webPinEnabled && cur.webPinCode.isNotBlank()) {
                ServiceBridge.configRepository.updateConfig { it.copy(webPinEnabled = false) }
                Toast.makeText(this, "Web Konsolu PIN koruması kapatıldı.", Toast.LENGTH_SHORT).show()
            } else {
                val pin = Random.nextInt(1000, 10000).toString()
                ServiceBridge.configRepository.updateConfig {
                    it.copy(webPinEnabled = true, webPinCode = pin)
                }
                AlertDialog.Builder(this)
                    .setTitle("🔒 Web Konsolu PIN Kodu Aktif")
                    .setMessage("Telefondan Web Konsolunda değişiklik yaparken bu PIN kodunu girin:\n\nPIN: $pin")
                    .setPositiveButton("Tamam", null)
                    .show()
            }
        }
        findViewById<Button>(R.id.btnSaveOtaUrl).setOnClickListener {
            val url = otaUrlEdit.text.toString().trim().ifBlank { AppConfig.DEFAULT_OTA_URL }
            ServiceBridge.configRepository.updateConfig { it.copy(otaUrl = url) }
            otaStatusText.text = "OTA URL kaydedildi."
        }
        btnRunOta.setOnClickListener { runOtaCheck(forceInstall = false) }
        btnForceOta.setOnClickListener { runOtaCheck(forceInstall = true) }

        btnUsbInstallApk.setOnClickListener {
            withReadStoragePermission { pickAndInstallApkFromUsb() }
        }
        btnUsbExportBackup.setOnClickListener {
            exportBackupToUsbOrStorage()
        }
        btnUsbImportBackup.setOnClickListener {
            withReadStoragePermission { pickAndImportBackupFromUsb() }
        }

        findViewById<Button>(R.id.btnAddTestLog).setOnClickListener {
            ServiceBridge.logger.log("SYS", "Manuel test logu eklendi.")
        }
        findViewById<Button>(R.id.btnClearLogs).setOnClickListener {
            ServiceBridge.logger.clear()
        }
    }

    private fun withReadStoragePermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            action()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            action()
        } else {
            pendingStorageAction = action
            storagePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun pickAndInstallApkFromUsb() {
        lifecycleScope.launch {
            otaStatusText.text = "USB bellek ve depolama alanlarında .apk aranıyor..."
            val files = withContext(Dispatchers.IO) {
                UsbFlashHelper.findFiles(this@MainActivity, ".apk")
            }
            if (files.isEmpty()) {
                otaStatusText.text = "USB bellek veya Download klasöründe .apk dosyası bulunamadı."
                Toast.makeText(
                    this@MainActivity,
                    "USB belleğin ana klasörüne .apk koyup tekrar deneyin.",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }
            val labels = files.map { it.displayLabel }.toTypedArray()
            AlertDialog.Builder(this@MainActivity)
                .setTitle("💾 Kurulacak APK'yı Seçin")
                .setItems(labels) { _, idx ->
                    val chosen = files[idx]
                    val res = OtaUpdater.triggerInstall(this@MainActivity, chosen.file, ServiceBridge.logger)
                    otaStatusText.text = res.message
                }
                .setNegativeButton("İptal", null)
                .show()
        }
    }

    private fun exportBackupToUsbOrStorage() {
        lifecycleScope.launch {
            val json = ServiceBridge.configRepository.exportBackupJson().toString(2)
            val res = withContext(Dispatchers.IO) {
                UsbFlashHelper.writeBackupToBestLocation(this@MainActivity, json)
            }
            res.fold(
                onSuccess = { outFile ->
                    otaStatusText.text = "✅ Yedek kaydedildi: ${outFile.absolutePath}"
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("💾 Yedek Kaydedildi")
                        .setMessage("Tuş kuralları, site kısayolları ve tüm ayarlar kaydedildi:\n\n${outFile.absolutePath}")
                        .setPositiveButton("Tamam", null)
                        .show()
                },
                onFailure = { err ->
                    otaStatusText.text = "❌ Yedek yazılamadı: ${err.message}"
                }
            )
        }
    }

    private fun pickAndImportBackupFromUsb() {
        lifecycleScope.launch {
            otaStatusText.text = "USB bellek ve depolama alanlarında .json yedeği aranıyor..."
            val files = withContext(Dispatchers.IO) {
                UsbFlashHelper.findFiles(this@MainActivity, ".json")
                    .filter { it.file.name.contains("kumandan", ignoreCase = true) || it.file.length() < 512 * 1024 }
            }
            if (files.isEmpty()) {
                otaStatusText.text = "Geri yüklenecek kumandan-*.json yedek dosyası bulunamadı."
                Toast.makeText(
                    this@MainActivity,
                    "USB bellekte kumandan yedek (.json) dosyası bulunamadı.",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }
            val labels = files.map { it.displayLabel }.toTypedArray()
            AlertDialog.Builder(this@MainActivity)
                .setTitle("📂 Geri Yüklenecek Yedeği Seçin")
                .setItems(labels) { _, idx ->
                    val chosen = files[idx]
                    lifecycleScope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            try {
                                val text = chosen.file.readText(Charsets.UTF_8)
                                ServiceBridge.configRepository.importBackupJson(JSONObject(text))
                            } catch (_: Throwable) {
                                false
                            }
                        }
                        if (ok) {
                            otaStatusText.text = "✅ Yedek geri yüklendi: ${chosen.file.name}"
                            ServiceBridge.logger.log("SYS", "USB yedekten geri yüklendi: ${chosen.file.name}")
                            Toast.makeText(this@MainActivity, "✅ Tüm ayarlar ve kurallar geri yüklendi.", Toast.LENGTH_SHORT).show()
                        } else {
                            otaStatusText.text = "❌ Geçersiz yedek dosyası: ${chosen.file.name}"
                        }
                    }
                }
                .setNegativeButton("İptal", null)
                .show()
        }
    }

    private fun runOtaCheck(forceInstall: Boolean) {
        val url = otaUrlEdit.text.toString().trim().ifBlank { AppConfig.DEFAULT_OTA_URL }
        ServiceBridge.configRepository.updateConfig { it.copy(otaUrl = url) }
        otaStatusText.text = if (forceInstall) "İndiriliyor ve kuruluyor..." else "GitHub sürümü kontrol ediliyor..."
        lifecycleScope.launch {
            val res = OtaUpdater.checkAndDownload(this@MainActivity, url, ServiceBridge.logger, forceInstall)
            otaStatusText.text = res.message
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            ServiceBridge.configRepository.config.collectLatest { cfg ->
                refreshStatusViews(
                    cfg,
                    ServiceBridge.configRepository.currentRules(),
                    ServiceBridge.serviceConnected.value
                )
                refreshButtonsPanel(cfg, ServiceBridge.configRepository.currentRules())
                refreshBrowserPanel(cfg, ServiceBridge.configRepository.currentBookmarks().size)
                refreshWebPanel(cfg, ServiceBridge.localServerUrl.value)
            }
        }
        lifecycleScope.launch {
            ServiceBridge.configRepository.rules.collectLatest { rules ->
                val cfg = ServiceBridge.configRepository.currentConfig()
                refreshStatusViews(cfg, rules, ServiceBridge.serviceConnected.value)
                refreshButtonsPanel(cfg, rules)
            }
        }
        lifecycleScope.launch {
            ServiceBridge.configRepository.bookmarks.collectLatest { bms ->
                refreshBrowserPanel(ServiceBridge.configRepository.currentConfig(), bms.size)
            }
        }
        lifecycleScope.launch {
            ServiceBridge.serviceConnected.collectLatest { connected ->
                refreshStatusViews(
                    ServiceBridge.configRepository.currentConfig(),
                    ServiceBridge.configRepository.currentRules(),
                    connected
                )
            }
        }
        lifecycleScope.launch {
            ServiceBridge.localServerUrl.collectLatest { url ->
                refreshStatusViews(
                    ServiceBridge.configRepository.currentConfig(),
                    ServiceBridge.configRepository.currentRules(),
                    ServiceBridge.serviceConnected.value
                )
                refreshWebPanel(ServiceBridge.configRepository.currentConfig(), url)
            }
        }
        lifecycleScope.launch {
            ServiceBridge.logger.entries.collectLatest {
                if (currentTabIndex == 4) {
                    logsTextView.text = ServiceBridge.logger.dumpPlainText()
                    logsScrollView.post { logsScrollView.scrollTo(0, logsTextView.bottom) }
                }
            }
        }
        lifecycleScope.launch {
            ServiceBridge.learnState.collectLatest { state ->
                handleLearnStateUpdate(state)
            }
        }
    }

    private fun refreshStatusViews(
        cfg: AppConfig,
        rules: List<ButtonRule>,
        serviceConnected: Boolean
    ) {
        val enabledInSystem = isAccessibilityServiceEnabledInSystem()
        val accReady = serviceConnected || enabledInSystem
        val canInstall = OtaUpdater.canInstallPackages(this)
        val autoHeal = AccessibilitySelfHealer.hasSecureSettingsPermission(this)

        statusTitleText.text = if (serviceConnected && canInstall) {
            "Kumandan Hazır & Aktif"
        } else {
            "Durum & Kurulum Özeti"
        }
        statusSubtitleText.text = if (serviceConnected) {
            "Erişilebilirlik bağlı. Sol menüden Tuş Yönetimi, TV Hızlandır (ADB), Tarayıcı veya Güncelleme sekmelerine geçebilirsiniz."
        } else {
            "Tuş yakalama ve Home koruması için aşağıdaki 1. butondan Erişilebilirlik servisini açın (veya ADB Hızlandır'dan oto-yetki alın)."
        }

        val statusLabel = when {
            serviceConnected -> if (autoHeal) "✅ AKTİF · Oto-Koruma Açık" else "✅ AKTİF ve Bağlı"
            enabledInSystem -> "⏳ Sistemde Açık (Bağlanıyor...)"
            else -> "❌ KAPALI — Lütfen aşağıdan açın"
        }
        statusAccessibilityText.text = "Erişilebilirlik Servisi: $statusLabel"
        sidebarQuickStatus.text = if (serviceConnected) {
            "Servis: ✅ Aktif\n${rules.size} tuş kuralı · Web: ${if (cfg.webServerEnabled) "Açık" else "Kapalı"}"
        } else {
            "Servis: ❌ Kapalı\nKurulumdan açın"
        }

        btnOpenAccessibility.setBackgroundResource(
            if (accReady) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
        btnOpenAccessibility.text = if (accReady) {
            "✓ Erişilebilirlik Açık (Ayarlar)"
        } else {
            "1. Erişilebilirlik Ayarlarını Aç"
        }

        statusInstallPermText.text =
            "Uygulama Güncelleme İzni: ${if (canInstall) "✅ Verildi" else "⚠️ Verilmedi (OTA/USB APK için açın)"}"
        btnOpenInstallPerm.setBackgroundResource(
            if (canInstall) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
        btnOpenInstallPerm.text = if (canInstall) {
            "✓ Yükleme İzni Verildi (Ayarlar)"
        } else {
            "2. Uygulama Yükleme İzni Aç"
        }

        btnToggleLauncherTakeover.text =
            "Home Koruması (ADB'siz): ${if (cfg.launcherTakeoverEnabled) "AÇIK" else "KAPALI"}"
        btnToggleLauncherTakeover.setBackgroundResource(
            if (cfg.launcherTakeoverEnabled) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )

        statusRulesCountText.text =
            "Kayıtlı Tuş Kuralları: ${rules.size} (Aktif: ${rules.count { it.enabled }})"
        statusDeviceInfoText.text =
            "Cihaz: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

        val ip = LanWebServer.getLocalIpAddress()
        val url = ServiceBridge.localServerUrl.value ?: ip?.let { "http://$it:${cfg.webServerPort}" } ?: "Ağ bekleniyor"
        statusWebUrlText.text = "Yerel Web Paneli: $url"

        val kbEnabled = KeyboardSetupHelper.isEnabled(this)
        val kbDefault = KeyboardSetupHelper.isSelectedAsDefault(this)
        statusKeyboardText.text = when {
            kbDefault -> "Klavye (Sesli & Hafif): ✅ Varsayılan olarak aktif"
            kbEnabled -> "Klavye (Sesli & Hafif): ⚠️ Etkin ama seçilmedi"
            else -> "Klavye (Sesli & Hafif): Kurulu (Seçmek için aşağıya basın)"
        }
        btnActivateKeyboard.setBackgroundResource(
            if (kbDefault) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
        btnActivateKeyboard.text = when {
            kbDefault -> "✓ Kumandan Hafif & Sesli Klavye (Aktif)"
            kbEnabled -> "⌨️ Kumandan Sesli Klavyeyi Varsayılan Yap"
            else -> "⌨️ Kumandan Hafif & Sesli Klavyeyi Seç"
        }
    }

    private fun refreshButtonsPanel(cfg: AppConfig, rules: List<ButtonRule>) {
        btnToggleWatchdog.text =
            "Sony TV Watchdog: ${if (cfg.watchdogEnabled) "AÇIK" else "KAPALI"}"
        btnToggleAlwaysBlockLiveTv.text =
            "Canlı TV (tvx) Kalıcı Engel: ${if (cfg.alwaysBlockLiveTv) "AÇIK" else "KAPALI"}"
        btnToggleAlwaysBlockLiveTv.setBackgroundResource(
            if (cfg.alwaysBlockLiveTv) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
        buttonsEmptyHint.visibility = if (rules.isEmpty()) View.VISIBLE else View.GONE
        rulesAdapter.submitList(rules)
    }

    private fun refreshBrowserPanel(cfg: AppConfig, bookmarkCount: Int) {
        val speedLabel = when (cfg.cursorSpeedMode) {
            0 -> "Hassas"
            2 -> "Hızlı"
            else -> "Dengeli"
        }
        val navLabel = if (cfg.browserNavMode == AppConfig.NAV_MODE_SMART_FOCUS) {
            "🎮 Akıllı Odak"
        } else {
            "🎯 Serbest İmleç"
        }
        val engineLabel = if (cfg.browserEngine == AppConfig.ENGINE_GECKO) {
            "🦊 Firefox 153 ESR (Gömülü)"
        } else {
            "🌐 Sistem WebView"
        }
        browserPanelSummaryText.text =
            "Motor: $engineLabel · Kısayol: $bookmarkCount · Mod: $navLabel · Reklam Engel: ${if (cfg.adBlockEnabled) "AÇIK" else "KAPALI"} · " +
            "Boyut: %${cfg.browserZoomPercent} · İmleç: $speedLabel"

        btnBrowserToggleAdBlock.text = "Reklam Engelleyici: ${if (cfg.adBlockEnabled) "AÇIK" else "KAPALI"}"
        btnBrowserToggleAdBlock.setBackgroundResource(
            if (cfg.adBlockEnabled) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
        btnBrowserToggleRedirect.text = "Yönlendirme Koruması: ${if (cfg.strictRedirectGuard) "AÇIK" else "KAPALI"}"
        btnBrowserToggleRedirect.setBackgroundResource(
            if (cfg.strictRedirectGuard) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
        btnBrowserToggleUa.text = "Kimlik: ${if (cfg.desktopUserAgent) "Masaüstü (UA)" else "Orijinal (Önerilen)"}"
        btnBrowserCycleZoom.text = "Sayfa Boyutu: %${cfg.browserZoomPercent}"
        btnBrowserCycleCursor.text = "İmleç Hızı: $speedLabel"
        btnBrowserToggleEngine.text = if (cfg.browserEngine == AppConfig.ENGINE_GECKO) {
            "🦊 Tarayıcı Motoru: Gömülü Firefox 153 ESR (Önerilen)"
        } else {
            "🌐 Tarayıcı Motoru: Sistem WebView (Hafif Yedek)"
        }
        btnBrowserToggleEngine.setBackgroundResource(
            if (cfg.browserEngine == AppConfig.ENGINE_GECKO) {
                R.drawable.tv_btn_success_selector
            } else {
                R.drawable.tv_focus_selector
            }
        )
        btnBrowserToggleNavMode.text = "🎮 Kumanda Modu: $navLabel (Basılı OK: Değiş)"
        btnBrowserToggleNavMode.setBackgroundResource(
            if (cfg.browserNavMode == AppConfig.NAV_MODE_SMART_FOCUS) {
                R.drawable.tv_btn_success_selector
            } else {
                R.drawable.tv_focus_selector
            }
        )
    }

    private fun refreshWebPanel(cfg: AppConfig, url: String?) {
        val ip = LanWebServer.getLocalIpAddress()
        val displayUrl = when {
            !cfg.webServerEnabled -> "Web Paneli Kapalı"
            url != null -> url
            ip != null -> "http://$ip:${cfg.webServerPort}"
            else -> "TV ağ bağlantısı bekleniyor (Port ${cfg.webServerPort})"
        }
        val pinSuffix = if (cfg.webPinEnabled && cfg.webPinCode.isNotBlank()) "   ·   PIN: ${cfg.webPinCode}" else ""
        webAddressBanner.text = "$displayUrl$pinSuffix"
        btnToggleWebServer.text =
            "Yerel Web Paneli (Port ${cfg.webServerPort}): ${if (cfg.webServerEnabled) "AÇIK" else "KAPALI"}"
        btnToggleWebPin.text = if (cfg.webPinEnabled && cfg.webPinCode.isNotBlank()) {
            "🔒 Web PIN: AÇIK (${cfg.webPinCode})"
        } else {
            "🔓 Web PIN: KAPALI"
        }
        btnToggleWebPin.setBackgroundResource(
            if (cfg.webPinEnabled && cfg.webPinCode.isNotBlank()) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
        if (otaUrlEdit.text.isNullOrEmpty() && cfg.otaUrl.isNotEmpty()) {
            otaUrlEdit.setText(cfg.otaUrl)
        }
    }

    private fun startKeyLearningFlow(requiredCount: Int) {
        if (!ServiceBridge.serviceConnected.value) {
            AlertDialog.Builder(this)
                .setTitle("Önce Erişilebilirlik İzni Gerekli")
                .setMessage(
                    "TV veya Amazon gibi kumanda tuşlarını sistemden önce yakalayıp engelleyebilmek için önce Erişilebilirlik Servisini açmalısınız."
                )
                .setPositiveButton("Erişilebilirlik Ayarlarını Aç") { _, _ ->
                    TvSettingsNavigator.openAccessibilitySettings(this)
                }
                .setNegativeButton("İptal", null)
                .show()
            return
        }

        ServiceBridge.startLearning(requiredCount)
        val instruction = if (requiredCount == 1) {
            "Şimdi engellemek veya atamak istediğiniz tuşa (ör. TV, Amazon, Netflix, Kırmızı) 1 KEZ basın.\n\n(İptal: Geri / EXIT / Home)"
        } else {
            "Şimdi engellemek veya atamak istediğiniz tuşa kumandadan 3 KEZ üst üste basın.\n\nİlerleme: 0 / 3\n\n(İptal: Geri / EXIT / Home · Yön/OK/Ses/Güç korunur)"
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (requiredCount == 1) "⚡ 1x Hızlı Tuş Yakala" else "Tuş Öğrenme (3 Kez Basın)")
            .setMessage(instruction)
            .setNegativeButton("İptal") { _, _ ->
                ServiceBridge.cancelLearning("Kullanıcı iptal etti")
            }
            .setOnCancelListener {
                ServiceBridge.cancelLearning("Diyalog kapatıldı")
            }
            .create()
        dialog.show()
        activeLearnDialog = dialog
    }

    private fun handleLearnStateUpdate(state: KeyLearner.LearnState) {
        val dlg = activeLearnDialog ?: return
        when (state) {
            is KeyLearner.LearnState.Waiting -> {
                val extra = if (!state.note.isNullOrBlank()) "\n\nNot: ${state.note}" else ""
                val msg = if (state.requiredCount == 1) {
                    "Şimdi hedef tuşa kumandadan 1 KEZ basın.\n\n(İptal: Geri / EXIT / Home)$extra"
                } else {
                    "Şimdi hedef tuşa kumandadan ${state.requiredCount} KEZ üst üste basın.\n\nİlerleme: 0 / ${state.requiredCount}\n(İptal: Geri / EXIT / Home)$extra"
                }
                dlg.setMessage(msg)
            }

            is KeyLearner.LearnState.Progress -> {
                val extra = if (!state.note.isNullOrBlank()) "\n\nNot: ${state.note}" else ""
                dlg.setMessage(
                    "Algılanan Tuş: ${state.keyName}\nkeyCode=${state.keyCode}, scanCode=${state.scanCode}\n\n" +
                        "Teyit için aynı tuşa tekrar basın: ${state.count} / ${state.requiredCount}$extra"
                )
            }

            is KeyLearner.LearnState.Confirmed -> {
                activeLearnDialog = null
                dlg.dismiss()
                ServiceBridge.resetLearning()
                val newRule = ButtonRule(
                    id = UUID.randomUUID().toString(),
                    label = KeyLearner.friendlyKeyLabel(state.keyCode, state.scanCode, state.keyName),
                    keyCode = state.keyCode,
                    scanCode = state.scanCode,
                    matchKeyCodeOnly = state.keyCode > 0,
                    actionType = ButtonActionType.BLOCK_NONE
                )
                showRuleEditorDialog(newRule)
            }

            is KeyLearner.LearnState.Cancelled -> {
                activeLearnDialog = null
                if (dlg.isShowing) dlg.dismiss()
                ServiceBridge.resetLearning()
            }

            is KeyLearner.LearnState.Idle -> Unit
        }
    }

    private fun showSonyPresetsPicker() {
        val presets = AppConfig.SONY_RMF_TX310E_PRESETS
        val labels = presets.map { "${it.label}  (key=${it.keyCode})\n${it.description}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("🎛️ Sony RMF-TX310E Hazır Tuşlar")
            .setItems(labels) { _, idx ->
                val p = presets[idx]
                val existing = ServiceBridge.configRepository.currentRules().firstOrNull {
                    it.keyCode == p.keyCode && (p.scanCode == 0 || it.scanCode == p.scanCode || it.matchKeyCodeOnly)
                }
                val rule = existing ?: ButtonRule(
                    id = UUID.randomUUID().toString(),
                    label = p.label,
                    keyCode = p.keyCode,
                    scanCode = p.scanCode,
                    matchKeyCodeOnly = p.keyCode > 0,
                    actionType = ButtonActionType.BLOCK_NONE
                )
                showRuleEditorDialog(rule)
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showRecentKeysPicker() {
        val recent = ServiceBridge.recentDetectedKeys.value
        if (recent.isEmpty()) {
            Toast.makeText(
                this,
                "Henüz ek tuş basışı kaydedilmedi. Engellemek istediğiniz tuşa bir kez basın veya 3x Öğren'i kullanın.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val labels = recent.map {
            "${it.friendlyLabel}  (key=${it.keyCode}, scan=${it.scanCode}) · ${it.timestamp}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("🕒 Son Algılanan Tuşlar (Tek Tıkla Kural Yap)")
            .setItems(labels) { _, idx ->
                val k = recent[idx]
                val existing = ServiceBridge.configRepository.currentRules().firstOrNull {
                    it.keyCode == k.keyCode && (it.scanCode == k.scanCode || (k.keyCode > 0 && it.matchKeyCodeOnly))
                }
                val rule = existing ?: ButtonRule(
                    id = UUID.randomUUID().toString(),
                    label = k.friendlyLabel,
                    keyCode = k.keyCode,
                    scanCode = k.scanCode,
                    matchKeyCodeOnly = k.keyCode > 0,
                    actionType = ButtonActionType.BLOCK_NONE
                )
                showRuleEditorDialog(rule)
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showRuleEditorDialog(initialRule: ButtonRule) {
        pendingRuleDraft = initialRule
        renderRuleEditorDialog()
    }

    private fun renderRuleEditorDialog() {
        val draft = pendingRuleDraft ?: return

        val shortSummary = describeRuleTarget(draft.actionType, draft.targetAppLabel, draft.targetUrl)
        val longSummary = draft.longPressActionType?.let {
            describeRuleTarget(it, draft.longPressTargetAppLabel, draft.longPressTargetUrl)
        } ?: "Yok (Sadece kısa basış çalışır)"
        val modeSummary = if (draft.matchKeyCodeOnly && draft.keyCode > 0) {
            "Esnek (IR + Bluetooth her iki scanCode'u yakalar)"
        } else {
            "Sıkı (Yalnızca key=${draft.keyCode}, scan=${draft.scanCode})"
        }

        val items = arrayOf(
            "1. Tuş Etiketini Düzenle: ${draft.label}",
            "2. Kısa Basış Aksiyonu: $shortSummary",
            "3. Uzun Basış (500ms) Aksiyonu: $longSummary",
            "4. Eşleme Modu: $modeSummary",
            "✅ Kuralı Kaydet"
        )

        AlertDialog.Builder(this)
            .setTitle("Tuş Düzenle · key=${draft.keyCode}, scan=${draft.scanCode}")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> promptRenameRule(draft)
                    1 -> showActionPicker(draft, isLongPress = false)
                    2 -> showActionPicker(draft, isLongPress = true)
                    3 -> {
                        pendingRuleDraft = draft.copy(matchKeyCodeOnly = !draft.matchKeyCodeOnly)
                        renderRuleEditorDialog()
                    }
                    4 -> {
                        ServiceBridge.configRepository.upsertRule(draft)
                        ServiceBridge.logger.log("KEY", "Kural kaydedildi: ${draft.label} -> ${draft.actionType.titleTr}")
                        Toast.makeText(this, "✅ Kaydedildi: ${draft.label}", Toast.LENGTH_SHORT).show()
                        pendingRuleDraft = null
                    }
                }
            }
            .setNegativeButton("Vazgeç") { _, _ ->
                pendingRuleDraft = null
            }
            .show()
    }

    private fun describeRuleTarget(type: ButtonActionType, appLabel: String?, url: String?): String {
        return when (type) {
            ButtonActionType.LAUNCH_APP -> if (!appLabel.isNullOrBlank()) "Uygulama ($appLabel)" else type.titleTr
            ButtonActionType.OPEN_BROWSER_URL -> if (!url.isNullOrBlank()) "Site ($url)" else type.titleTr
            else -> type.titleTr
        }
    }

    private fun promptRenameRule(draft: ButtonRule) {
        val input = EditText(this).apply {
            setText(draft.label)
            setSingleLine()
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("Tuş Adını Düzenle")
            .setView(input)
            .setPositiveButton("Tamam") { _, _ ->
                val newName = input.text.toString().trim().ifBlank { draft.label }
                pendingRuleDraft = draft.copy(label = newName)
                renderRuleEditorDialog()
            }
            .setNegativeButton("Geri") { _, _ -> renderRuleEditorDialog() }
            .show()
    }

    private fun showActionPicker(draft: ButtonRule, isLongPress: Boolean) {
        val actions = ButtonActionType.entries.toList()
        val titles = buildList {
            if (isLongPress) add("❌ Uzun Basışı Kaldır (Yok)")
            actions.forEach { add(it.titleTr) }
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(if (isLongPress) "Uzun Basış (500ms) Aksiyonu" else "Kısa Basış Aksiyonu")
            .setItems(titles) { _, which ->
                if (isLongPress && which == 0) {
                    pendingRuleDraft = draft.copy(
                        longPressActionType = null,
                        longPressTargetPackage = null,
                        longPressTargetAppLabel = null,
                        longPressTargetUrl = null
                    )
                    renderRuleEditorDialog()
                    return@setItems
                }
                val chosen = actions[if (isLongPress) which - 1 else which]
                when (chosen) {
                    ButtonActionType.LAUNCH_APP -> showInstalledAppsPicker(draft, isLongPress)
                    ButtonActionType.OPEN_BROWSER_URL -> showBookmarkOrUrlPicker(draft, isLongPress)
                    else -> {
                        pendingRuleDraft = if (isLongPress) {
                            draft.copy(
                                longPressActionType = chosen,
                                longPressTargetPackage = null,
                                longPressTargetAppLabel = null,
                                longPressTargetUrl = null
                            )
                        } else {
                            draft.copy(
                                actionType = chosen,
                                targetPackage = null,
                                targetAppLabel = null,
                                targetUrl = null
                            )
                        }
                        renderRuleEditorDialog()
                    }
                }
            }
            .setNegativeButton("Geri") { _, _ -> renderRuleEditorDialog() }
            .show()
    }

    private fun showBookmarkOrUrlPicker(draft: ButtonRule, isLongPress: Boolean) {
        val bms = ServiceBridge.configRepository.currentBookmarks()
        val items = (bms.map { "⭐ ${it.title} (${it.url})" } + "✍️ Özel Web Adresi Gir...").toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Hangi Site Açılsın?")
            .setItems(items) { _, idx ->
                if (idx < bms.size) {
                    val url = bms[idx].url
                    applyUrlToDraft(draft, url, isLongPress)
                } else {
                    val input = EditText(this).apply {
                        hint = "https://..."
                        setSingleLine()
                    }
                    AlertDialog.Builder(this)
                        .setTitle("Site Adresi Girin")
                        .setView(input)
                        .setPositiveButton("Tamam") { _, _ ->
                            val raw = input.text.toString().trim()
                            if (raw.isNotEmpty()) {
                                applyUrlToDraft(draft, ConfigRepository.normalizeUrl(raw), isLongPress)
                            } else {
                                renderRuleEditorDialog()
                            }
                        }
                        .setNegativeButton("Geri") { _, _ -> renderRuleEditorDialog() }
                        .show()
                }
            }
            .setNegativeButton("Geri") { _, _ -> renderRuleEditorDialog() }
            .show()
    }

    private fun applyUrlToDraft(draft: ButtonRule, url: String, isLongPress: Boolean) {
        pendingRuleDraft = if (isLongPress) {
            draft.copy(
                longPressActionType = ButtonActionType.OPEN_BROWSER_URL,
                longPressTargetPackage = null,
                longPressTargetAppLabel = null,
                longPressTargetUrl = url
            )
        } else {
            draft.copy(
                actionType = ButtonActionType.OPEN_BROWSER_URL,
                targetPackage = null,
                targetAppLabel = null,
                targetUrl = url
            )
        }
        renderRuleEditorDialog()
    }

    private fun showInstalledAppsPicker(draft: ButtonRule, isLongPress: Boolean) {
        val loadingDlg = AlertDialog.Builder(this)
            .setTitle("TV Uygulamaları Yükleniyor...")
            .setMessage("Lütfen bekleyin...")
            .setCancelable(false)
            .show()

        lifecycleScope.launch {
            val apps = withContext(Dispatchers.IO) { loadLaunchableApps() }
            loadingDlg.dismiss()
            if (apps.isEmpty()) {
                Toast.makeText(this@MainActivity, "Başlatılabilir uygulama bulunamadı.", Toast.LENGTH_SHORT).show()
                renderRuleEditorDialog()
                return@launch
            }
            val names = apps.map { "${it.first}  (${it.second})" }.toTypedArray()
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Hangi Uygulama Açılsın?")
                .setItems(names) { _, idx ->
                    val (appName, pkgName) = apps[idx]
                    pendingRuleDraft = if (isLongPress) {
                        draft.copy(
                            longPressActionType = ButtonActionType.LAUNCH_APP,
                            longPressTargetPackage = pkgName,
                            longPressTargetAppLabel = appName,
                            longPressTargetUrl = null
                        )
                    } else {
                        draft.copy(
                            actionType = ButtonActionType.LAUNCH_APP,
                            targetPackage = pkgName,
                            targetAppLabel = appName,
                            targetUrl = null
                        )
                    }
                    renderRuleEditorDialog()
                }
                .setNegativeButton("Geri") { _, _ -> renderRuleEditorDialog() }
                .show()
        }
    }

    private fun showAddBookmarkDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 12)
        }
        val titleInput = EditText(this).apply {
            hint = "Site Başlığı (örn. Favori Dizi)"
            setSingleLine()
        }
        val urlInput = EditText(this).apply {
            hint = "https://..."
            setSingleLine()
        }
        container.addView(titleInput)
        container.addView(urlInput)

        AlertDialog.Builder(this)
            .setTitle("Hızlı Giriş Kısayolu Ekle")
            .setView(container)
            .setPositiveButton("Kaydet") { _, _ ->
                val url = urlInput.text.toString().trim()
                if (url.isNotEmpty()) {
                    val bm = WebBookmark(
                        id = UUID.randomUUID().toString(),
                        title = titleInput.text.toString().trim().ifBlank { url },
                        url = ConfigRepository.normalizeUrl(url),
                        colorHex = "#38BDF8"
                    )
                    ServiceBridge.configRepository.upsertBookmark(bm)
                    Toast.makeText(this, "Kısayol eklendi: ${bm.title}", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun loadLaunchableApps(): List<Pair<String, String>> {
        val pm = packageManager
        val resultMap = linkedMapOf<String, String>()

        val leanbackIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val candidates = pm.queryIntentActivities(leanbackIntent, PackageManager.MATCH_ALL) +
            pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)

        for (ri in candidates) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == packageName) continue
            if (!resultMap.containsKey(pkg)) {
                val label = ri.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrBlank() } ?: pkg
                resultMap[pkg] = label
            }
        }
        return resultMap.entries
            .sortedBy { it.value.lowercase() }
            .map { it.value to it.key }
    }

    private fun isAccessibilityServiceEnabledInSystem(): Boolean {
        val target = "$packageName/${com.kumandan.tv.service.KumandanAccessibilityService::class.java.name}"
        val raw = android.provider.Settings.Secure.getString(
            contentResolver,
            android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return raw.split(':').any { it.equals(target, ignoreCase = true) }
    }

    companion object {
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }
}
