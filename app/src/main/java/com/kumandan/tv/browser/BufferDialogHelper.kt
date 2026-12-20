package com.kumandan.tv.browser

import android.app.ActivityManager
import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.kumandan.tv.core.BufferAdvisor
import com.kumandan.tv.service.ServiceBridge
import java.io.File

/**
 * Measures real Android TV RAM headroom (/proc/meminfo MemAvailable + ActivityManager.MemoryInfo)
 * and lets the user test and pick the safest ExoPlayer RAM buffer profile.
 */
object BufferDialogHelper {

    fun measure(context: Context): BufferAdvisor.BufferRecommendation {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        if (am != null) {
            try {
                am.getMemoryInfo(info)
            } catch (_: Throwable) {
            }
        }
        val procText = try {
            File("/proc/meminfo").takeIf { it.canRead() }?.readText()
        } catch (_: Throwable) {
            null
        }
        val procAvailMb = BufferAdvisor.parseMemAvailableKb(procText)?.div(1024L)
        val amAvailMb = (info.availMem / (1024L * 1024L)).coerceAtLeast(0L)
        val freeMb = procAvailMb ?: amAvailMb
        val totalMb = (info.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
        val heapMaxMb = (Runtime.getRuntime().maxMemory() / (1024L * 1024L)).coerceAtLeast(0L)

        return BufferAdvisor.recommend(
            totalRamMb = totalMb,
            freeRamMb = freeMb,
            heapMaxMb = heapMaxMb,
            lowMemory = info.lowMemory
        )
    }

    fun showTestAndPickerDialog(
        context: Context,
        onChanged: ((Int) -> Unit)? = null
    ) {
        val rec = measure(context)
        val currentMb = BufferAdvisor.normalizeMb(ServiceBridge.configRepository.currentConfig().playerBufferMb)

        val items = BufferAdvisor.PROFILES.map { p ->
            val verdict = BufferAdvisor.verdictFor(p, rec.freeRamMb, rec.heapMaxMb, rec.lowMemory)
            val tags = buildList {
                if (p.sizeMb == rec.recommended.sizeMb) add("Önerilen")
                if (p.sizeMb == currentMb) add("Seçili")
            }.joinToString(" · ")
            val suffix = if (tags.isNotEmpty()) " [$tags]" else ""
            "${p.sizeMb} MB (${p.label}, ${p.approxWindowLabel}) — $verdict$suffix"
        }.toTypedArray()

        val message = "${rec.summaryTr}\n\nBir tampon profili seçin:"
        AlertDialog.Builder(context)
            .setTitle("TV Tampon Testi & Seçimi")
            .setMessage(message)
            .setItems(items) { _, which ->
                val selected = BufferAdvisor.PROFILES[which]
                ServiceBridge.configRepository.updateConfig { cfg ->
                    cfg.copy(playerBufferMb = selected.sizeMb)
                }
                Toast.makeText(
                    context,
                    "Tampon: ${selected.sizeMb} MB (${selected.label}) olarak kaydedildi.",
                    Toast.LENGTH_SHORT
                ).show()
                onChanged?.invoke(selected.sizeMb)
            }
            .setNegativeButton("Kapat", null)
            .show()
    }
}
