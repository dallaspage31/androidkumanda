package com.kumandan.tv.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import com.kumandan.tv.service.ServiceBridge

object TvSettingsNavigator {

    fun openAccessibilitySettings(context: Context): Boolean {
        val directCandidates = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.android.tv.settings",
                    "com.android.tv.settings.system.AccessibilityActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.android.tv.settings",
                    "com.android.tv.settings.device.accessibility.AccessibilityActivity"
                )
            ),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        )
        if (openFirstResolvable(context, directCandidates)) {
            return true
        }

        val fallbackCandidates = listOf(
            Intent().setComponent(
                ComponentName("com.android.tv.settings", "com.android.tv.settings.MainSettings")
            ),
            Intent(Settings.ACTION_SETTINGS)
        )
        openFirstResolvable(context, fallbackCandidates)
        Toast.makeText(
            context,
            "Sony Menü Yolu: Ayarlar → Cihaz Tercihleri → Erişilebilirlik → Kumandan",
            Toast.LENGTH_LONG
        ).show()
        return false
    }

    fun openUnknownSourcesSettings(context: Context): Boolean {
        val directCandidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            }
            add(
                Intent().setComponent(
                    ComponentName(
                        "com.android.tv.settings",
                        "com.android.tv.settings.device.apps.specialaccess.SpecialAppAccessActivity"
                    )
                )
            )
            add(Intent(Settings.ACTION_SECURITY_SETTINGS))
        }
        if (openFirstResolvable(context, directCandidates)) {
            return true
        }

        val fallbackCandidates = listOf(
            Intent().setComponent(
                ComponentName("com.android.tv.settings", "com.android.tv.settings.MainSettings")
            ),
            Intent(Settings.ACTION_SETTINGS)
        )
        openFirstResolvable(context, fallbackCandidates)
        Toast.makeText(
            context,
            "Sony Menü Yolu: Ayarlar → Cihaz Tercihleri → Güvenlik ve Kısıtlamalar → Bilinmeyen kaynaklar → Kumandan",
            Toast.LENGTH_LONG
        ).show()
        return false
    }

    fun openSystemSettings(context: Context): Boolean {
        val candidates = listOf(
            Intent().setComponent(
                ComponentName("com.android.tv.settings", "com.android.tv.settings.MainSettings")
            ),
            Intent(Settings.ACTION_SETTINGS)
        )
        return openFirstResolvable(context, candidates)
    }

    fun openDeveloperOptions(context: Context): Boolean {
        val candidates = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.android.tv.settings",
                    "com.android.tv.settings.system.development.DevelopmentActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.android.tv.settings",
                    "com.android.tv.settings.device.development.DevelopmentActivity"
                )
            ),
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        )
        if (openFirstResolvable(context, candidates)) {
            Toast.makeText(
                context,
                "ADB Hata Ayıklama seçeneğini AÇIK yapıp Kumandan'a dönün.",
                Toast.LENGTH_LONG
            ).show()
            return true
        }
        openSystemSettings(context)
        Toast.makeText(
            context,
            "Sony Yolu: Ayarlar → Cihaz Tercihleri → Geliştirici Seçenekleri → ADB Hata Ayıklama: AÇIK",
            Toast.LENGTH_LONG
        ).show()
        return false
    }

    fun openKeyboardSettings(context: Context): Boolean {
        val candidates = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.android.tv.settings",
                    "com.android.tv.settings.inputmethod.KeyboardActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.android.tv.settings",
                    "com.android.tv.settings.device.inputmethod.KeyboardActivity"
                )
            ),
            Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
        )
        if (openFirstResolvable(context, candidates)) {
            Toast.makeText(
                context,
                "Klavyeleri Yönet kısmından 'Kumandan Hafif & Sesli Klavye'yi seçin.",
                Toast.LENGTH_LONG
            ).show()
            return true
        }
        openSystemSettings(context)
        Toast.makeText(
            context,
            "Sony Yolu: Ayarlar → Cihaz Tercihleri → Klavye → Klavyeleri Yönet → Kumandan Klavye",
            Toast.LENGTH_LONG
        ).show()
        return false
    }

    fun openTvInputs(context: Context): Boolean {
        ServiceBridge.allowTvInputPass(30_000L)
        val candidates = listOf(
            Intent("com.android.tv.action.VIEW_INPUTS"),
            Intent().setComponent(
                ComponentName(
                    "com.google.android.tvlauncher",
                    "com.google.android.tvlauncher.inputs.InputsPanelActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.android.tv.settings",
                    "com.android.tv.settings.input.InputsActivity"
                )
            )
        )
        if (openFirstResolvable(context, candidates)) {
            return true
        }
        Toast.makeText(
            context,
            "Giriş seçici doğrudan açılamadı; kumandadaki INPUT tuşunu da kullanabilirsiniz.",
            Toast.LENGTH_SHORT
        ).show()
        return false
    }

    fun getExternalTvInputs(context: Context): List<Pair<String, String>> {
        return try {
            val mgr = context.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
            mgr.tvInputList.mapNotNull { info ->
                if (info.isHidden(context)) return@mapNotNull null
                if (!info.isPassthroughInput && info.type == TvInputInfo.TYPE_TUNER) return@mapNotNull null
                val label = info.loadCustomLabel(context)?.toString()?.trim()
                    .takeUnless { it.isNullOrBlank() }
                    ?: info.loadLabel(context)?.toString()?.trim()
                    .takeUnless { it.isNullOrBlank() }
                    ?: info.id
                label to info.id
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun launchTvInput(context: Context, inputId: String): Boolean {
        ServiceBridge.allowTvInputPass(30_000L)
        return try {
            val uri = TvContract.buildChannelUriForPassthroughInput(inputId)
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun openFirstResolvable(context: Context, candidates: List<Intent>): Boolean {
        val pm = context.packageManager
        for (intent in candidates) {
            try {
                val resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                if (resolved != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    return true
                }
            } catch (_: Throwable) {
            }
        }
        return false
    }
}
