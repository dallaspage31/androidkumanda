package com.kumandan.tv.adb

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import com.kumandan.tv.service.KumandanAccessibilityService
import com.kumandan.tv.service.ServiceBridge

object AccessibilitySelfHealer {

    fun hasSecureSettingsPermission(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun isServiceEnabledInSettings(context: Context): Boolean {
        val target = expectedComponentString(context)
        val current = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return current.split(':').any { it.trim().equals(target, ignoreCase = true) }
    }

    fun expectedComponentString(context: Context): String {
        return "${context.packageName}/${KumandanAccessibilityService::class.java.name}"
    }

    /**
     * If WRITE_SECURE_SETTINGS was granted via Local ADB, ensures KumandanAccessibilityService
     * stays enabled without requiring manual Settings toggles after reboots or updates.
     */
    fun ensureEnabledIfPermitted(context: Context): Boolean {
        if (!hasSecureSettingsPermission(context)) return false
        return try {
            val cr = context.contentResolver
            val target = expectedComponentString(context)
            val current = Settings.Secure.getString(
                cr,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()

            val parts = current.split(':')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableList()

            val alreadyPresent = parts.any { it.equals(target, ignoreCase = true) }
            if (!alreadyPresent) {
                parts.add(target)
                Settings.Secure.putString(
                    cr,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    parts.joinToString(":")
                )
            }

            val accEnabled = Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
            if (accEnabled != 1) {
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            }

            if ((!alreadyPresent || accEnabled != 1) && ServiceBridge.isInitialized()) {
                ServiceBridge.logger.log("SYS", "Erişilebilirlik izin onarıcı tarafından otomatik aktifleştirildi.")
            }
            true
        } catch (_: Throwable) {
            false
        }
    }
}
