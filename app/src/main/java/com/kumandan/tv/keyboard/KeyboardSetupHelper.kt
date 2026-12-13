package com.kumandan.tv.keyboard

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.kumandan.tv.adb.AccessibilitySelfHealer
import com.kumandan.tv.ui.TvSettingsNavigator

object KeyboardSetupHelper {

    fun fullImeId(context: Context): String {
        return "${context.packageName}/${KumandanKeyboardService::class.java.name}"
    }

    fun shortImeId(context: Context): String {
        return "${context.packageName}/.keyboard.KumandanKeyboardService"
    }

    private fun matchesOurIme(context: Context, id: String?): Boolean {
        if (id.isNullOrBlank()) return false
        val clean = id.trim()
        return clean.equals(fullImeId(context), ignoreCase = true) ||
            clean.equals(shortImeId(context), ignoreCase = true) ||
            clean.contains(KumandanKeyboardService::class.java.simpleName, ignoreCase = true)
    }

    fun isEnabled(context: Context): Boolean {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            if (imm?.enabledInputMethodList?.any {
                    it.packageName == context.packageName &&
                        it.serviceInfo?.name?.contains(KumandanKeyboardService::class.java.simpleName) == true
                } == true
            ) {
                return true
            }
        } catch (_: Throwable) {
        }
        val raw = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_INPUT_METHODS
        ).orEmpty()
        return raw.split(':').any { entry ->
            matchesOurIme(context, entry.substringBefore(';'))
        }
    }

    fun isSelectedAsDefault(context: Context): Boolean {
        val def = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        )
        return matchesOurIme(context, def)
    }

    /**
     * When WRITE_SECURE_SETTINGS was granted via Local ADB, enables KumandanKeyboardService
     * without removing any existing keyboards and sets it as the active TV IME.
     */
    fun enableAndSelectIfPermitted(context: Context): Boolean {
        if (!AccessibilitySelfHealer.hasSecureSettingsPermission(context)) return false
        return try {
            val cr = context.contentResolver
            val targetId = fullImeId(context)
            val currentEnabled = Settings.Secure.getString(
                cr,
                Settings.Secure.ENABLED_INPUT_METHODS
            ).orEmpty()

            val parts = currentEnabled.split(':')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableList()

            val alreadyEnabled = parts.any { matchesOurIme(context, it.substringBefore(';')) }
            if (!alreadyEnabled) {
                parts.add(targetId)
                Settings.Secure.putString(
                    cr,
                    Settings.Secure.ENABLED_INPUT_METHODS,
                    parts.joinToString(":")
                )
            }
            Settings.Secure.putString(cr, Settings.Secure.DEFAULT_INPUT_METHOD, targetId)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun activateOrOpenSettings(context: Context) {
        if (enableAndSelectIfPermitted(context)) {
            Toast.makeText(
                context,
                "Kumandan Hafif & Sesli Klavye varsayılan klavye olarak aktifleştirildi.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (isEnabled(context) && imm != null) {
            try {
                imm.showInputMethodPicker()
                Toast.makeText(
                    context,
                    "Listeden 'Kumandan Hafif & Sesli Klavye'yi seçin.",
                    Toast.LENGTH_LONG
                ).show()
                return
            } catch (_: Throwable) {
            }
        }
        TvSettingsNavigator.openKeyboardSettings(context)
    }
}
