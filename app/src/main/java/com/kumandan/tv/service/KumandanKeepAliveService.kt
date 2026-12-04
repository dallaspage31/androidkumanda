package com.kumandan.tv.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.kumandan.tv.R
import com.kumandan.tv.network.LanWebServer
import com.kumandan.tv.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class KumandanKeepAliveService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var configJob: Job? = null
    private var webServer: LanWebServer? = null
    private var currentWebPort: Int = -1

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        if (ServiceBridge.isInitialized()) {
            configJob = serviceScope.launch {
                ServiceBridge.configRepository.config.collectLatest { cfg ->
                    syncWebServer(cfg.webServerEnabled, cfg.webServerPort)
                }
            }
            ServiceBridge.logger.log("SYS", "Arka plan servisi (KeepAlive) aktif.")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun syncWebServer(enabled: Boolean, port: Int) {
        if (!enabled) {
            stopWebServer()
            return
        }
        if (webServer != null && currentWebPort == port) return

        stopWebServer()
        val server = LanWebServer(
            context = applicationContext,
            port = port,
            configRepository = ServiceBridge.configRepository,
            logger = ServiceBridge.logger
        )
        if (server.start()) {
            webServer = server
            currentWebPort = port
            val ip = LanWebServer.getLocalIpAddress() ?: "TV_IP"
            val url = "http://$ip:$port"
            ServiceBridge.setLocalServerUrl(url)
            ServiceBridge.logger.log("WEB", "Yerel web paneli başlatıldı -> $url")
        } else {
            ServiceBridge.setLocalServerUrl(null)
            ServiceBridge.logger.log("WEB", "Web paneli port $port üzerinde başlatılamadı.")
        }
    }

    private fun stopWebServer() {
        webServer?.stop()
        webServer = null
        currentWebPort = -1
        if (ServiceBridge.isInitialized()) {
            ServiceBridge.setLocalServerUrl(null)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                setShowBadge(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Kumandan Aktif")
            .setContentText("Tuş koruması ve yerel web konsolu hazır")
            .setSmallIcon(R.drawable.ic_launcher_tv)
            .setContentIntent(pi)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    override fun onDestroy() {
        configJob?.cancel()
        stopWebServer()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "kumandan_keepalive"
        private const val NOTIFICATION_ID = 1001
    }
}
