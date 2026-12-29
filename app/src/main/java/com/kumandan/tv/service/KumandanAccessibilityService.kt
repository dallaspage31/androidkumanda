package com.kumandan.tv.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.kumandan.tv.browser.BrowserActivity
import com.kumandan.tv.core.AppConfig
import com.kumandan.tv.core.ButtonActionType
import com.kumandan.tv.core.EmergencyResetTracker
import com.kumandan.tv.core.KeyLearner
import com.kumandan.tv.core.KeyPressId
import com.kumandan.tv.core.KeyPressRouter
import com.kumandan.tv.core.RouteDecision
import com.kumandan.tv.ui.LauncherActivity
import com.kumandan.tv.ui.MainActivity
import com.kumandan.tv.ui.TvSettingsNavigator

class KumandanAccessibilityService : AccessibilityService() {
    private enum class DesiredDestination {
        NONE,
        BLOCK_ONLY,
        APP,
        BROWSER,
        KUMANDAN,
        HOME
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val emergencyResetTracker = EmergencyResetTracker(requiredCount = 4, windowMs = 2500L)
    private val pressRouter = KeyPressRouter()
    private val pendingHoldRunnables = mutableMapOf<KeyPressId, Runnable>()

    @Volatile
    private var foregroundPackage: String? = null

    @Volatile
    private var lastSafeForegroundPackage: String? = null

    @Volatile
    private var lastBlockedTimestampMs: Long = 0L

    @Volatile
    private var lastWatchdogActionMs: Long = 0L

    @Volatile
    private var lastLauncherTakeoverMs: Long = 0L

    @Volatile
    private var lastLearnRestoreMs: Long = 0L

    @Volatile
    private var desiredDestination: DesiredDestination = DesiredDestination.NONE

    @Volatile
    private var desiredPackage: String? = null

    @Volatile
    private var desiredBrowserUrl: String? = null

    @Volatile
    private var desiredTimestampMs: Long = 0L

    private val learnTimeoutRunnable = Runnable {
        if (ServiceBridge.isInitialized() && ServiceBridge.isLearningActive()) {
            ServiceBridge.cancelLearning("30 sn işlem yapılmadığı için zaman aşımı")
            showToast("Tuş öğrenme zaman aşımına uğradı.")
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (!ServiceBridge.isInitialized()) return

        ServiceBridge.setServiceConnected(true)
        ServiceBridge.logger.log("SYS", "Erişilebilirlik servisi bağlandı.")
        ensureKeepAliveRunning()
    }

    private fun ensureKeepAliveRunning() {
        try {
            val intent = Intent(this, KumandanKeepAliveService::class.java)
            ContextCompat.startForegroundService(this, intent)
        } catch (t: Throwable) {
            ServiceBridge.logger.log("SYS", "KeepAlive servisi başlatılamadı: ${t.message}")
        }
    }

    private fun showToast(msg: String) {
        mainHandler.post {
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!ServiceBridge.isInitialized()) return super.onKeyEvent(event)

        val keyCode = event.keyCode
        val scanCode = event.scanCode
        val action = event.action
        val repeatCount = event.repeatCount

        if (action == KeyEvent.ACTION_DOWN && repeatCount == 0) {
            val isProtectedNav = KeyLearner.isProtectedNavigationKey(keyCode)
            if (!isProtectedNav) {
                val keyName = KeyEvent.keyCodeToString(keyCode)
                ServiceBridge.logger.log("KEY", "Basıldı: $keyName (key=$keyCode, scan=$scanCode)")
                ServiceBridge.recordDetectedKey(keyCode, scanCode, keyName)
            } else if (ServiceBridge.isLearningActive()) {
                val keyName = KeyEvent.keyCodeToString(keyCode)
                ServiceBridge.logger.log("KEY", "Öğrenme tuşu: $keyName (key=$keyCode, scan=$scanCode)")
            }
        }

        // 0. Emergency 4x EXIT / BACK Reset (always available)
        val allowBackForReset =
            ServiceBridge.isSettingsUiForeground.value && !ServiceBridge.isLearningActive()
        if (action == KeyEvent.ACTION_DOWN && repeatCount == 0) {
            val progress = emergencyResetTracker.onKey(
                keyCode = keyCode,
                action = EmergencyResetTracker.ACTION_DOWN,
                repeatCount = repeatCount,
                nowMs = SystemClock.uptimeMillis(),
                allowBackKey = allowBackForReset
            )
            if (progress.triggered) {
                clearAllHolds()
                pressRouter.clear()
                ServiceBridge.performFullReset("4x EXIT/Geri")
                showToast("✅ Kumandan sıfırlandı! Tüm tuş kuralları temizlendi.")
                if (keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == EmergencyResetTracker.KEYCODE_TV_EXIT) {
                    return true
                }
            } else if (progress.count in 2..3) {
                showToast("Sıfırlamak için EXIT/Geri tuşuna ${progress.required - progress.count} kez daha basın")
            }
        }

        // 1. Key Learning Mode (1x or 3x)
        if (ServiceBridge.isLearningActive()) {
            if (keyCode == KeyEvent.KEYCODE_HOME) {
                if (action == KeyEvent.ACTION_DOWN && repeatCount == 0) {
                    mainHandler.removeCallbacks(learnTimeoutRunnable)
                    ServiceBridge.cancelLearning("Home tuşuna basıldı")
                }
                return super.onKeyEvent(event)
            }

            if (ServiceBridge.isInLearningGraceWindow() &&
                action == KeyEvent.ACTION_UP &&
                (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                return super.onKeyEvent(event)
            }

            if (action == KeyEvent.ACTION_DOWN && repeatCount == 0) {
                rescheduleLearnTimeout()
                val next = ServiceBridge.handleLearnKeyEvent(
                    keyCode = keyCode,
                    scanCode = scanCode,
                    action = KeyLearner.ACTION_DOWN,
                    repeatCount = repeatCount,
                    keyName = KeyEvent.keyCodeToString(keyCode)
                )
                if (next is KeyLearner.LearnState.Confirmed) {
                    mainHandler.removeCallbacks(learnTimeoutRunnable)
                    ServiceBridge.logger.log(
                        "KEY",
                        "Doğrulandı -> ${next.keyName} (key=${next.keyCode}, scan=${next.scanCode})"
                    )
                } else if (next is KeyLearner.LearnState.Cancelled) {
                    mainHandler.removeCallbacks(learnTimeoutRunnable)
                }
            }
            return true
        }

        // 2. Hard-protect navigation, Back, Exit, Home, Power, Volume keys
        if (KeyLearner.isProtectedNavigationKey(keyCode)) {
            return super.onKeyEvent(event)
        }

        // 3. Route custom user button rules across ALL screens (including inside MainActivity)
        val rules = ServiceBridge.configRepository.currentRules()
        val decision = pressRouter.onKeyEvent(
            rules = rules,
            keyCode = keyCode,
            scanCode = scanCode,
            action = action,
            repeatCount = repeatCount,
            deviceId = event.deviceId,
            downTimeMs = event.downTime,
            foregroundPackage = foregroundPackage
        )

        return when (decision) {
            RouteDecision.PassThrough -> super.onKeyEvent(event)
            RouteDecision.ConsumeOnly -> {
                if (action == KeyEvent.ACTION_UP) {
                    cancelPendingHoldsMatching(event.deviceId, keyCode, scanCode)
                }
                true
            }
            is RouteDecision.WaitHold -> {
                scheduleHoldTimeout(decision.pressId)
                true
            }
            is RouteDecision.FireShort -> {
                cancelPendingHoldsMatching(event.deviceId, keyCode, scanCode)
                executeAction(
                    actionType = decision.rule.actionType,
                    targetPackage = decision.rule.targetPackage,
                    targetUrl = decision.rule.targetUrl,
                    sourceLabel = decision.rule.label
                )
                true
            }
        }
    }

    private fun rescheduleLearnTimeout() {
        mainHandler.removeCallbacks(learnTimeoutRunnable)
        mainHandler.postDelayed(learnTimeoutRunnable, LEARN_TIMEOUT_MS)
    }

    private fun scheduleHoldTimeout(pressId: KeyPressId) {
        cancelHold(pressId)
        val runnable = Runnable {
            pendingHoldRunnables.remove(pressId)
            val rule = pressRouter.onHoldTimeout(pressId) ?: return@Runnable
            val longAction = rule.longPressActionType ?: return@Runnable
            executeAction(
                actionType = longAction,
                targetPackage = rule.longPressTargetPackage,
                targetUrl = rule.longPressTargetUrl,
                sourceLabel = "${rule.label} [Uzun]"
            )
        }
        pendingHoldRunnables[pressId] = runnable
        mainHandler.postDelayed(runnable, LONG_PRESS_HOLD_MS)
    }

    private fun cancelHold(pressId: KeyPressId) {
        pendingHoldRunnables.remove(pressId)?.let { mainHandler.removeCallbacks(it) }
    }

    private fun cancelPendingHoldsMatching(deviceId: Int, keyCode: Int, scanCode: Int) {
        val matching = pendingHoldRunnables.keys.filter {
            it.deviceId == deviceId && it.keyCode == keyCode && it.scanCode == scanCode
        }
        for (id in matching) {
            cancelHold(id)
        }
    }

    private fun clearAllHolds() {
        pendingHoldRunnables.values.forEach { mainHandler.removeCallbacks(it) }
        pendingHoldRunnables.clear()
    }

    private fun executeAction(
        actionType: ButtonActionType,
        targetPackage: String?,
        targetUrl: String?,
        sourceLabel: String
    ) {
        val now = SystemClock.uptimeMillis()
        ServiceBridge.logger.log("KEY", "Kural çalıştı [$sourceLabel] -> ${actionType.titleTr}")

        when (actionType) {
            ButtonActionType.BLOCK_NONE -> {
                lastBlockedTimestampMs = now
                recordDesired(DesiredDestination.BLOCK_ONLY, null, null, now)
            }

            ButtonActionType.LAUNCH_APP -> {
                lastBlockedTimestampMs = now
                if (!targetPackage.isNullOrBlank()) {
                    recordDesired(DesiredDestination.APP, targetPackage, null, now)
                    ServiceBridge.launchTargetApp(targetPackage)
                }
            }

            ButtonActionType.OPEN_BROWSER -> {
                lastBlockedTimestampMs = now
                recordDesired(DesiredDestination.BROWSER, null, null, now)
                ServiceBridge.openBrowser(null)
            }

            ButtonActionType.OPEN_BROWSER_URL -> {
                lastBlockedTimestampMs = now
                val url = targetUrl?.trim()?.ifBlank { null }
                recordDesired(DesiredDestination.BROWSER, null, url, now)
                ServiceBridge.openBrowser(url)
            }

            ButtonActionType.SWITCH_HDMI_INPUTS -> {
                TvSettingsNavigator.openTvInputs(this)
            }

            ButtonActionType.SYSTEM_HOME -> {
                lastBlockedTimestampMs = now
                recordDesired(DesiredDestination.HOME, null, null, now)
                val cfg = ServiceBridge.configRepository.currentConfig()
                if (cfg.launcherTakeoverEnabled) {
                    launchKumandanLauncher()
                } else {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            }

            ButtonActionType.SYSTEM_BACK -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }

            ButtonActionType.SYSTEM_RECENTS -> {
                performGlobalAction(GLOBAL_ACTION_RECENTS)
            }

            ButtonActionType.SYSTEM_QUICK_SETTINGS -> {
                performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            }

            ButtonActionType.OPEN_KUMANDAN -> {
                lastBlockedTimestampMs = now
                recordDesired(DesiredDestination.KUMANDAN, null, null, now)
                launchKumandanSettings()
            }
        }
    }

    private fun recordDesired(
        dest: DesiredDestination,
        pkg: String?,
        url: String?,
        now: Long
    ) {
        desiredDestination = dest
        desiredPackage = pkg
        desiredBrowserUrl = url
        desiredTimestampMs = now
    }

    private fun launchKumandanLauncher() {
        val homeIntent = Intent(this, LauncherActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
        startActivity(homeIntent)
    }

    private fun launchKumandanSettings(noAnimation: Boolean = false) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            if (noAnimation) {
                addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
        }
        startActivity(intent)
    }

    private fun isSafeToReturnApp(pkg: String): Boolean {
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return false
        if (pkg in AppConfig.LIVE_TV_PACKAGES) return false
        if (pkg in AppConfig.DEFAULT_WATCHDOG_PACKAGES) return false
        if (pkg in AppConfig.STOCK_LAUNCHER_PACKAGES) return false
        return try {
            packageManager.getLeanbackLaunchIntentForPackage(pkg) != null ||
                packageManager.getLaunchIntentForPackage(pkg) != null
        } catch (_: Throwable) {
            false
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !ServiceBridge.isInitialized()) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        val cls = event.className?.toString() ?: "?"
        val now = SystemClock.uptimeMillis()

        foregroundPackage = pkg
        if (isSafeToReturnApp(pkg)) {
            lastSafeForegroundPackage = pkg
        }

        // If user is learning a Sony partner key and Sony briefly brings up an activity, pull Kumandan back without aborting!
        if (ServiceBridge.isLearningActive()) {
            if (pkg != packageName && pkg != "android" && pkg != "com.android.systemui" &&
                now - lastLearnRestoreMs > 250L
            ) {
                lastLearnRestoreMs = now
                ServiceBridge.logger.log("KEY", "Öğrenme sırasında ön plana geçen pencere geri itildi: $pkg ($cls)")
                mainHandler.post { launchKumandanSettings(noAnimation = true) }
            }
            return
        }

        val cfg = ServiceBridge.configRepository.currentConfig()

        // Optional ADB-free Home Takeover: redirect stock Google TV Launcher to Kumandan Launcher
        if (cfg.launcherTakeoverEnabled &&
            pkg in AppConfig.STOCK_LAUNCHER_PACKAGES &&
            now - lastLauncherTakeoverMs > 700L
        ) {
            lastLauncherTakeoverMs = now
            ServiceBridge.logger.log("SYS", "Stok launcher yakalandı ($pkg/$cls) -> Kumandan Launcher açılıyor.")
            launchKumandanLauncher()
            return
        }

        // Optional Permanent Live TV Guard: block Sony Live TV app outside intentional HDMI input switches
        if (cfg.alwaysBlockLiveTv &&
            pkg in AppConfig.LIVE_TV_PACKAGES &&
            pkg != packageName &&
            !ServiceBridge.isTvInputPassActive() &&
            now - lastWatchdogActionMs >= WATCHDOG_DEBOUNCE_MS
        ) {
            lastWatchdogActionMs = now
            ServiceBridge.logger.log(
                "WATCHDOG",
                "Canlı TV kalıcı koruması devrede ($pkg/$cls) -> Çıkılıyor"
            )
            mainHandler.postDelayed({ escapeUnwantedApp(cfg, pkg) }, 80L)
            return
        }

        if (!cfg.watchdogEnabled) return
        if (now - lastBlockedTimestampMs > WATCHDOG_WINDOW_MS) return
        if (now - lastWatchdogActionMs < WATCHDOG_DEBOUNCE_MS) return

        if (pkg in cfg.watchdogPackages && pkg != packageName) {
            lastWatchdogActionMs = now
            ServiceBridge.logger.log(
                "WATCHDOG",
                "Engellenen Sony/TV paketi yarışarak öne geçti ($pkg/$cls) -> Geri çevriliyor."
            )
            mainHandler.postDelayed({ escapeUnwantedApp(cfg, pkg) }, 80L)
        }
    }

    private fun escapeUnwantedApp(cfg: AppConfig, unwantedPkg: String) {
        val now = SystemClock.uptimeMillis()
        if (now - desiredTimestampMs < WATCHDOG_ESCAPE_DESIRE_MS) {
            when (desiredDestination) {
                DesiredDestination.APP -> {
                    val pkg = desiredPackage
                    if (!pkg.isNullOrBlank() && pkg != unwantedPkg) {
                        ServiceBridge.launchTargetApp(pkg)
                        return
                    }
                }
                DesiredDestination.BROWSER -> {
                    ServiceBridge.openBrowser(desiredBrowserUrl)
                    return
                }
                DesiredDestination.KUMANDAN -> {
                    launchKumandanSettings()
                    return
                }
                DesiredDestination.HOME -> {
                    if (cfg.launcherTakeoverEnabled) launchKumandanLauncher()
                    else performGlobalAction(GLOBAL_ACTION_HOME)
                    return
                }
                DesiredDestination.BLOCK_ONLY, DesiredDestination.NONE -> Unit
            }
        }

        if (cfg.launcherTakeoverEnabled) {
            launchKumandanLauncher()
            return
        }
        if (ServiceBridge.isSettingsUiForeground.value) {
            launchKumandanSettings()
            return
        }
        val safeApp = lastSafeForegroundPackage
        if (!safeApp.isNullOrBlank() && safeApp != unwantedPkg) {
            ServiceBridge.launchTargetApp(safeApp)
            return
        }
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    override fun onInterrupt() {
        clearAllHolds()
        pressRouter.clear()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        clearAllHolds()
        pressRouter.clear()
        mainHandler.removeCallbacksAndMessages(null)
        if (ServiceBridge.isInitialized()) {
            ServiceBridge.setServiceConnected(false)
            ServiceBridge.logger.log("SYS", "Erişilebilirlik servisi durduruldu.")
        }
    }

    companion object {
        private const val LONG_PRESS_HOLD_MS = 500L
        private const val WATCHDOG_WINDOW_MS = 3500L
        private const val WATCHDOG_ESCAPE_DESIRE_MS = 4000L
        private const val WATCHDOG_DEBOUNCE_MS = 850L
        private const val LEARN_TIMEOUT_MS = 30_000L
    }
}
