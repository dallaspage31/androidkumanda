package com.kumandan.tv.keyboard

import android.os.SystemClock

/**
 * Delivers recognized speech results from VoiceCaptureActivity back to KumandanKeyboardService
 * reliably even when the IME window rebinds shortly after dialog dismissal.
 */
object VoiceResultBus {
    data class PendingVoiceResult(
        val text: String,
        val submit: Boolean,
        val timestampMs: Long
    )

    private const val RESULT_TTL_MS = 8_000L
    private val lock = Any()
    private var pending: PendingVoiceResult? = null
    private var listener: ((PendingVoiceResult) -> Unit)? = null

    fun setListener(cb: ((PendingVoiceResult) -> Unit)?) {
        val immediate: PendingVoiceResult?
        synchronized(lock) {
            listener = cb
            immediate = if (cb != null) consumeFreshLocked() else null
        }
        if (cb != null && immediate != null) {
            cb.invoke(immediate)
        }
    }

    fun publish(text: String, submit: Boolean) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val item = PendingVoiceResult(
            text = clean,
            submit = submit,
            timestampMs = SystemClock.uptimeMillis()
        )
        val activeListener: ((PendingVoiceResult) -> Unit)?
        synchronized(lock) {
            activeListener = listener
            pending = if (activeListener == null) item else null
        }
        activeListener?.invoke(item)
    }

    fun consumePending(): PendingVoiceResult? {
        synchronized(lock) {
            return consumeFreshLocked()
        }
    }

    private fun consumeFreshLocked(): PendingVoiceResult? {
        val cur = pending ?: return null
        pending = null
        val age = SystemClock.uptimeMillis() - cur.timestampMs
        return if (age in 0L..RESULT_TTL_MS) cur else null
    }
}
