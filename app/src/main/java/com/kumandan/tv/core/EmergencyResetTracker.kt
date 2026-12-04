package com.kumandan.tv.core

class EmergencyResetTracker(
    private val requiredCount: Int = 4,
    private val windowMs: Long = 2500L
) {
    data class ResetProgress(
        val count: Int,
        val required: Int,
        val triggered: Boolean
    )

    private var count: Int = 0
    private var lastPressMs: Long = 0L

    companion object {
        const val ACTION_DOWN = 0
        const val KEYCODE_BACK = 4
        const val KEYCODE_ESCAPE = 111
        const val KEYCODE_TV_EXIT = 230

        fun isResetKey(keyCode: Int, allowBackKey: Boolean): Boolean {
            return keyCode == KEYCODE_ESCAPE ||
                keyCode == KEYCODE_TV_EXIT ||
                (allowBackKey && keyCode == KEYCODE_BACK)
        }
    }

    @Synchronized
    fun reset() {
        count = 0
        lastPressMs = 0L
    }

    @Synchronized
    fun onKey(
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        nowMs: Long,
        allowBackKey: Boolean
    ): ResetProgress {
        if (action != ACTION_DOWN || repeatCount > 0) {
            return ResetProgress(count, requiredCount, triggered = false)
        }

        if (!isResetKey(keyCode, allowBackKey)) {
            count = 0
            lastPressMs = 0L
            return ResetProgress(0, requiredCount, triggered = false)
        }

        if (count == 0 || (nowMs - lastPressMs) > windowMs) {
            count = 1
        } else {
            count += 1
        }
        lastPressMs = nowMs

        return if (count >= requiredCount) {
            count = 0
            lastPressMs = 0L
            ResetProgress(requiredCount, requiredCount, triggered = true)
        } else {
            ResetProgress(count, requiredCount, triggered = false)
        }
    }
}
