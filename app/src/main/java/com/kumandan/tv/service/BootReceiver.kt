package com.kumandan.tv.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.kumandan.tv.adb.AccessibilitySelfHealer
import com.kumandan.tv.network.OtaUpdater

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            try {
                OtaUpdater.targetApkFile(context).delete()
            } catch (_: Throwable) {
            }
        }
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            AccessibilitySelfHealer.ensureEnabledIfPermitted(context)
            if (ServiceBridge.isInitialized()) {
                ServiceBridge.logger.log("SYS", "Sistem olayı algılandı ($action), servis başlatılıyor.")
            }
            try {
                val svcIntent = Intent(context, KumandanKeepAliveService::class.java)
                ContextCompat.startForegroundService(context, svcIntent)
            } catch (_: Throwable) {
            }
        }
    }
}
