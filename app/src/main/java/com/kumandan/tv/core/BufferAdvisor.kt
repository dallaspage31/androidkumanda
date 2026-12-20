package com.kumandan.tv.core

/**
 * Pure (Android-free) RAM headroom & ExoPlayer buffer profile advisor.
 * Tuned for constrained Android TV devices such as Sony KD-55XF9005 (2 GB RAM / MT5891).
 */
object BufferAdvisor {

    data class BufferProfile(
        val sizeMb: Int,
        val label: String,
        val minBufferMs: Int,
        val maxBufferMs: Int,
        val backBufferMs: Int,
        val bufferForPlaybackMs: Int,
        val bufferForPlaybackAfterRebufferMs: Int,
        val minRecommendedFreeMb: Int,
        val minRecommendedHeapMb: Int
    ) {
        val targetBufferBytes: Int get() = sizeMb * 1024 * 1024
        val approxWindowLabel: String get() = "${minBufferMs / 1000}–${maxBufferMs / 1000} sn"
    }

    data class BufferRecommendation(
        val totalRamMb: Long,
        val freeRamMb: Long,
        val heapMaxMb: Long,
        val lowMemory: Boolean,
        val recommended: BufferProfile,
        val summaryTr: String
    )

    val PROFILES: List<BufferProfile> = listOf(
        BufferProfile(
            sizeMb = 24,
            label = "Dengeli",
            minBufferMs = 15_000,
            maxBufferMs = 45_000,
            backBufferMs = 15_000,
            bufferForPlaybackMs = 2_500,
            bufferForPlaybackAfterRebufferMs = 5_000,
            minRecommendedFreeMb = 0,
            minRecommendedHeapMb = 64
        ),
        BufferProfile(
            sizeMb = 48,
            label = "Geniş",
            minBufferMs = 20_000,
            maxBufferMs = 75_000,
            backBufferMs = 20_000,
            bufferForPlaybackMs = 2_500,
            bufferForPlaybackAfterRebufferMs = 5_000,
            minRecommendedFreeMb = 420,
            minRecommendedHeapMb = 128
        ),
        BufferProfile(
            sizeMb = 64,
            label = "Maksimum",
            minBufferMs = 30_000,
            maxBufferMs = 105_000,
            backBufferMs = 20_000,
            bufferForPlaybackMs = 3_000,
            bufferForPlaybackAfterRebufferMs = 6_000,
            minRecommendedFreeMb = 600,
            minRecommendedHeapMb = 192
        ),
        BufferProfile(
            sizeMb = 96,
            label = "Deneysel",
            minBufferMs = 35_000,
            maxBufferMs = 140_000,
            backBufferMs = 20_000,
            bufferForPlaybackMs = 3_000,
            bufferForPlaybackAfterRebufferMs = 6_000,
            minRecommendedFreeMb = 850,
            minRecommendedHeapMb = 256
        )
    )

    const val DEFAULT_BUFFER_MB = 24

    fun normalizeMb(rawMb: Int): Int {
        return PROFILES.firstOrNull { it.sizeMb == rawMb }?.sizeMb ?: DEFAULT_BUFFER_MB
    }

    fun profileFor(sizeMb: Int): BufferProfile {
        return PROFILES.firstOrNull { it.sizeMb == sizeMb } ?: PROFILES.first()
    }

    fun verdictFor(profile: BufferProfile, freeRamMb: Long, heapMaxMb: Long, lowMemory: Boolean): String {
        if (lowMemory && profile.sizeMb > 24) return "Riskli"
        val effectiveHeapLimit = if (heapMaxMb > 0) (profile.sizeMb * 2) <= heapMaxMb else true
        return when {
            freeRamMb >= profile.minRecommendedFreeMb && effectiveHeapLimit -> "Rahat"
            freeRamMb >= (profile.minRecommendedFreeMb * 0.78).toLong() && effectiveHeapLimit -> "Sınırda"
            else -> "Riskli"
        }
    }

    fun parseMemAvailableKb(procMemInfo: String?): Long? {
        if (procMemInfo.isNullOrBlank()) return null
        val match = Regex("""^MemAvailable:\s+(\d+)\s+kB""", RegexOption.MULTILINE).find(procMemInfo)
        return match?.groupValues?.get(1)?.toLongOrNull()
    }

    fun recommend(
        totalRamMb: Long,
        freeRamMb: Long,
        heapMaxMb: Long,
        lowMemory: Boolean = false
    ): BufferRecommendation {
        val chosen = if (lowMemory) {
            PROFILES.first()
        } else {
            PROFILES.lastOrNull { profile ->
                freeRamMb >= profile.minRecommendedFreeMb &&
                    (heapMaxMb <= 0 || profile.sizeMb * 2 <= heapMaxMb)
            } ?: PROFILES.first()
        }
        val summary = buildString {
            append("Toplam RAM: ${totalRamMb} MB · Boş RAM: ${freeRamMb} MB")
            if (heapMaxMb > 0) append(" · Uygulama limiti: ${heapMaxMb} MB")
            append("\n")
            if (lowMemory) {
                append("TV şu an düşük bellek uyarısı veriyor; 24 MB (Dengeli) en güvenli seçimdir.")
            } else {
                append("Bu TV şu an ${chosen.sizeMb} MB (${chosen.label}, ${chosen.approxWindowLabel}) tamponla rahat çalışabilir.")
                if (chosen.sizeMb < 96) {
                    append("\nNot: Daha büyük tampon Wi-Fi dalgalanmalarını emer ancak aşırı yüksek değer uygulamanın arka planda kapatılma riskini artırır.")
                }
            }
        }
        return BufferRecommendation(
            totalRamMb = totalRamMb,
            freeRamMb = freeRamMb,
            heapMaxMb = heapMaxMb,
            lowMemory = lowMemory,
            recommended = chosen,
            summaryTr = summary
        )
    }
}
