package com.kumandan.tv

import android.app.Application
import com.kumandan.tv.adb.AccessibilitySelfHealer
import com.kumandan.tv.core.ConfigRepository
import com.kumandan.tv.core.EventLogger
import com.kumandan.tv.service.ServiceBridge

class KumandanApp : Application() {
    lateinit var logger: EventLogger
        private set
    lateinit var configRepository: ConfigRepository
        private set

    override fun onCreate() {
        super.onCreate()
        logger = EventLogger(capacity = 300)
        configRepository = ConfigRepository(this)

        ServiceBridge.init(
            appContext = this,
            configRepository = configRepository,
            logger = logger
        )
        AccessibilitySelfHealer.ensureEnabledIfPermitted(this)
        logger.log("SYS", "Kumandan v${BuildConfig.VERSION_NAME} başlatıldı.")
    }
}
