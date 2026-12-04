package com.kumandan.tv.core

class KeyLearner(private val defaultRequiredCount: Int = 3) {

    sealed class LearnState {
        data object Idle : LearnState()
        data class Waiting(
            val requiredCount: Int = 3,
            val note: String? = null
        ) : LearnState()

        data class Progress(
            val keyCode: Int,
            val scanCode: Int,
            val keyName: String,
            val count: Int,
            val requiredCount: Int = 3,
            val note: String? = null
        ) : LearnState()

        data class Confirmed(
            val keyCode: Int,
            val scanCode: Int,
            val keyName: String
        ) : LearnState()

        data class Cancelled(val reason: String) : LearnState()
    }

    companion object {
        const val ACTION_DOWN = 0
        const val KEYCODE_HOME = 3
        const val KEYCODE_BACK = 4
        const val KEYCODE_DPAD_UP = 19
        const val KEYCODE_DPAD_DOWN = 20
        const val KEYCODE_DPAD_LEFT = 21
        const val KEYCODE_DPAD_RIGHT = 22
        const val KEYCODE_DPAD_CENTER = 23
        const val KEYCODE_VOLUME_UP = 24
        const val KEYCODE_VOLUME_DOWN = 25
        const val KEYCODE_POWER = 26
        const val KEYCODE_ENTER = 66
        const val KEYCODE_ESCAPE = 111
        const val KEYCODE_VOLUME_MUTE = 164
        const val KEYCODE_TV_POWER = 177
        const val KEYCODE_TV_EXIT = 230

        private val PROTECTED_KEY_CODES = setOf(
            KEYCODE_HOME,
            KEYCODE_BACK,
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_LEFT,
            KEYCODE_DPAD_RIGHT,
            KEYCODE_DPAD_CENTER,
            KEYCODE_VOLUME_UP,
            KEYCODE_VOLUME_DOWN,
            KEYCODE_POWER,
            KEYCODE_ENTER,
            KEYCODE_ESCAPE,
            KEYCODE_VOLUME_MUTE,
            KEYCODE_TV_POWER,
            KEYCODE_TV_EXIT
        )

        fun isProtectedNavigationKey(keyCode: Int): Boolean = keyCode in PROTECTED_KEY_CODES

        fun friendlyKeyLabel(keyCode: Int, scanCode: Int, rawName: String): String {
            return when (keyCode) {
                170 -> "TV Tuşu"
                191 -> "Uygulama Tuşu 1 (BUTTON_4)"
                195 -> "Uygulama Tuşu 2 (BUTTON_8)"
                172 -> "GUIDE (Rehber)"
                183 -> "Kırmızı Tuş"
                184 -> "Yeşil Tuş"
                185 -> "Sarı Tuş"
                186 -> "Mavi Tuş"
                259 -> "HELP Tuşu"
                67, 112 -> "Sil Tuşu"
                220, 221 -> "Ekran / Parlaklık"
                else -> rawName.removePrefix("KEYCODE_")
                    .replace('_', ' ')
                    .trim()
                    .ifBlank { "Tuş ($scanCode)" }
            }
        }
    }

    private var state: LearnState = LearnState.Idle
    private var activeRequiredCount: Int = defaultRequiredCount
    private var candidateKeyCode: Int = -1
    private var candidateScanCode: Int = -1
    private var candidateKeyName: String = ""
    private var hitCount: Int = 0

    fun currentState(): LearnState = state

    fun isActive(): Boolean {
        return state is LearnState.Waiting || state is LearnState.Progress
    }

    fun start(requiredCount: Int = defaultRequiredCount): LearnState {
        activeRequiredCount = requiredCount.coerceIn(1, 5)
        candidateKeyCode = -1
        candidateScanCode = -1
        candidateKeyName = ""
        hitCount = 0
        state = LearnState.Waiting(activeRequiredCount)
        return state
    }

    fun cancel(reason: String = "Öğrenme iptal edildi"): LearnState {
        candidateKeyCode = -1
        candidateScanCode = -1
        candidateKeyName = ""
        hitCount = 0
        state = LearnState.Cancelled(reason)
        return state
    }

    fun reset(): LearnState {
        candidateKeyCode = -1
        candidateScanCode = -1
        candidateKeyName = ""
        hitCount = 0
        state = LearnState.Idle
        return state
    }

    fun onKey(
        keyCode: Int,
        scanCode: Int,
        action: Int,
        repeatCount: Int,
        keyName: String
    ): LearnState {
        if (!isActive()) return state

        // Ignore key-up and held-key repeats for step counting
        if (action != ACTION_DOWN || repeatCount > 0) {
            return state
        }

        if (keyCode == KEYCODE_BACK || keyCode == KEYCODE_ESCAPE || keyCode == KEYCODE_TV_EXIT) {
            return cancel("Geri / EXIT tuşu ile iptal edildi")
        }

        if (isProtectedNavigationKey(keyCode)) {
            val note = "Yön, OK, Ana Ekran, Ses, Çıkış ve Güç tuşları TV kontrolünü kaybetmemek için öğrenilemez."
            state = if (hitCount > 0) {
                LearnState.Progress(
                    keyCode = candidateKeyCode,
                    scanCode = candidateScanCode,
                    keyName = candidateKeyName,
                    count = hitCount,
                    requiredCount = activeRequiredCount,
                    note = note
                )
            } else {
                LearnState.Waiting(activeRequiredCount, note = note)
            }
            return state
        }

        val sameAsCandidate = hitCount > 0 && candidateKeyCode == keyCode &&
            (candidateScanCode == scanCode || keyCode > 0)

        val note: String?
        if (sameAsCandidate) {
            hitCount += 1
            note = null
        } else {
            note = if (hitCount > 0) {
                "Farklı tuşa basıldı, sayaç sıfırlandı (1/$activeRequiredCount)."
            } else {
                null
            }
            candidateKeyCode = keyCode
            candidateScanCode = scanCode
            candidateKeyName = keyName
            hitCount = 1
        }

        state = if (hitCount >= activeRequiredCount) {
            LearnState.Confirmed(
                keyCode = candidateKeyCode,
                scanCode = candidateScanCode,
                keyName = candidateKeyName
            )
        } else {
            LearnState.Progress(
                keyCode = candidateKeyCode,
                scanCode = candidateScanCode,
                keyName = candidateKeyName,
                count = hitCount,
                requiredCount = activeRequiredCount,
                note = note
            )
        }

        return state
    }
}
