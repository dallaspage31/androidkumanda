package com.kumandan.tv.service

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.kumandan.tv.browser.BrowserActivity
import com.kumandan.tv.core.ConfigRepository
import com.kumandan.tv.core.DetectedKeyEvent
import com.kumandan.tv.core.EventLogger
import com.kumandan.tv.core.KeyLearner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ServiceBridge {
    interface BrowserRemoteBridge {
        fun injectText(text: String, submit: Boolean): Boolean
    }

    private lateinit var appContext: Context
    lateinit var configRepository: ConfigRepository
        private set
    lateinit var logger: EventLogger
        private set

    private val keyLearner = KeyLearner(defaultRequiredCount = 3)
    private val keyTimeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _serviceConnected = MutableStateFlow(false)
    val serviceConnected: StateFlow<Boolean> = _serviceConnected.asStateFlow()

    private val _learnState = MutableStateFlow<KeyLearner.LearnState>(KeyLearner.LearnState.Idle)
    val learnState: StateFlow<KeyLearner.LearnState> = _learnState.asStateFlow()

    private val _localServerUrl = MutableStateFlow<String?>(null)
    val localServerUrl: StateFlow<String?> = _localServerUrl.asStateFlow()

    private val _isSettingsUiForeground = MutableStateFlow(false)
    val isSettingsUiForeground: StateFlow<Boolean> = _isSettingsUiForeground.asStateFlow()

    private val _resetCounter = MutableStateFlow(0)
    val resetCounter: StateFlow<Int> = _resetCounter.asStateFlow()

    private val _recentDetectedKeys = MutableStateFlow<List<DetectedKeyEvent>>(emptyList())
    val recentDetectedKeys: StateFlow<List<DetectedKeyEvent>> = _recentDetectedKeys.asStateFlow()

    @Volatile
    private var learningGraceUntilMs: Long = 0L

    @Volatile
    private var tvInputPassUntilMs: Long = 0L

    @Volatile
    private var browserRemoteBridge: BrowserRemoteBridge? = null

    fun init(
        appContext: Context,
        configRepository: ConfigRepository,
        logger: EventLogger
    ) {
        this.appContext = appContext.applicationContext
        this.configRepository = configRepository
        this.logger = logger
    }

    fun isInitialized(): Boolean = ::configRepository.isInitialized

    fun setServiceConnected(connected: Boolean) {
        _serviceConnected.value = connected
    }

    fun setLocalServerUrl(url: String?) {
        _localServerUrl.value = url
    }

    fun setSettingsUiForeground(foreground: Boolean) {
        _isSettingsUiForeground.value = foreground
    }

    fun allowTvInputPass(durationMs: Long = 25_000L) {
        tvInputPassUntilMs = SystemClock.uptimeMillis() + durationMs
    }

    fun isTvInputPassActive(): Boolean {
        return SystemClock.uptimeMillis() < tvInputPassUntilMs
    }

    fun registerBrowserBridge(bridge: BrowserRemoteBridge) {
        browserRemoteBridge = bridge
    }

    fun unregisterBrowserBridge(bridge: BrowserRemoteBridge) {
        if (browserRemoteBridge === bridge) {
            browserRemoteBridge = null
        }
    }

    fun sendTextToBrowser(text: String, submit: Boolean): Boolean {
        val bridge = browserRemoteBridge ?: return false
        return bridge.injectText(text, submit)
    }

    fun startLearning(requiredCount: Int = 3) {
        learningGraceUntilMs = SystemClock.uptimeMillis() + 350L
        val next = keyLearner.start(requiredCount)
        _learnState.value = next
        logger.log("KEY", "${requiredCount}x tuş öğrenme modu başlatıldı.")
    }

    fun isInLearningGraceWindow(): Boolean {
        return SystemClock.uptimeMillis() < learningGraceUntilMs
    }

    fun cancelLearning(reason: String = "İptal edildi") {
        val next = keyLearner.cancel(reason)
        _learnState.value = next
        logger.log("KEY", "Tuş öğrenme iptal: $reason")
    }

    fun resetLearning() {
        _learnState.value = keyLearner.reset()
    }

    fun isLearningActive(): Boolean = keyLearner.isActive()

    fun handleLearnKeyEvent(
        keyCode: Int,
        scanCode: Int,
        action: Int,
        repeatCount: Int,
        keyName: String
    ): KeyLearner.LearnState {
        val next = keyLearner.onKey(keyCode, scanCode, action, repeatCount, keyName)
        _learnState.value = next
        return next
    }

    fun recordDetectedKey(keyCode: Int, scanCode: Int, keyName: String) {
        if (KeyLearner.isProtectedNavigationKey(keyCode)) return
        val entry = DetectedKeyEvent(
            keyCode = keyCode,
            scanCode = scanCode,
            keyName = keyName,
            friendlyLabel = KeyLearner.friendlyKeyLabel(keyCode, scanCode, keyName),
            timestamp = keyTimeFmt.format(Date())
        )
        val filtered = _recentDetectedKeys.value.filterNot {
            it.keyCode == keyCode && it.scanCode == scanCode
        }
        _recentDetectedKeys.value = (listOf(entry) + filtered).take(12)
    }

    fun performFullReset(source: String) {
        if (!isInitialized()) return
        resetLearning()
        configRepository.resetAllToDefaults()
        _resetCounter.value = _resetCounter.value + 1
        logger.log("SYS", "ACİL SIFIRLAMA ($source): Tüm tuş kuralları ve ayarlar varsayılana döndürüldü.")
    }

    fun openBrowser(url: String? = null): Boolean {
        if (!isInitialized()) return false
        return try {
            val intent = Intent(appContext, BrowserActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (!url.isNullOrBlank()) {
                    putExtra(BrowserActivity.EXTRA_INITIAL_URL, ConfigRepository.normalizeUrl(url))
                }
            }
            appContext.startActivity(intent)
            true
        } catch (t: Throwable) {
            logger.log("WEB", "Tarayıcı açılamadı: ${t.message}")
            false
        }
    }

    fun launchTargetApp(packageName: String): Boolean {
        if (!isInitialized()) return false
        return try {
            val pm = appContext.packageManager
            val intent = pm.getLeanbackLaunchIntentForPackage(packageName)
                ?: pm.getLaunchIntentForPackage(packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                appContext.startActivity(intent)
                logger.log("KEY", "Uygulama açıldı: $packageName")
                true
            } else {
                logger.log("KEY", "Uygulama başlatma intenti bulunamadı: $packageName")
                false
            }
        } catch (t: Throwable) {
            logger.log("KEY", "Uygulama açma hatası ($packageName): ${t.message}")
            false
        }
    }
}
