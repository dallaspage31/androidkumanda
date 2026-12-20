package com.kumandan.tv

import com.kumandan.tv.core.BufferAdvisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferAdvisorTest {

    @Test
    fun parsesMemAvailableFromProcMemInfo() {
        val sample = """
            MemTotal:        1920456 kB
            MemFree:          142320 kB
            MemAvailable:     564224 kB
            Buffers:           18200 kB
        """.trimIndent()
        assertEquals(564224L, BufferAdvisor.parseMemAvailableKb(sample))
        assertNull(BufferAdvisor.parseMemAvailableKb("MemTotal: 1000 kB"))
    }

    @Test
    fun recommendsSafeProfilesForDifferentTvMemoryConditions() {
        val low = BufferAdvisor.recommend(totalRamMb = 1900, freeRamMb = 250, heapMaxMb = 192, lowMemory = true)
        assertEquals(24, low.recommended.sizeMb)
        assertEquals("Riskli", BufferAdvisor.verdictFor(BufferAdvisor.profileFor(48), 250, 192, lowMemory = true))

        // Typical Sony KD-55XF9005 state: ~540 MB free, 192 MB Java heap
        val typical = BufferAdvisor.recommend(totalRamMb = 1900, freeRamMb = 540, heapMaxMb = 192)
        assertEquals(48, typical.recommended.sizeMb)
        assertEquals("Rahat", BufferAdvisor.verdictFor(BufferAdvisor.profileFor(48), 540, 192, false))
        assertEquals("Sınırda", BufferAdvisor.verdictFor(BufferAdvisor.profileFor(64), 540, 192, false))

        // Spacious headroom allows 64 MB
        val roomy = BufferAdvisor.recommend(totalRamMb = 1900, freeRamMb = 720, heapMaxMb = 256)
        assertEquals(64, roomy.recommended.sizeMb)
        assertTrue(roomy.summaryTr.contains("64 MB"))

        // Very high headroom allows 96 MB
        val huge = BufferAdvisor.recommend(totalRamMb = 3072, freeRamMb = 1100, heapMaxMb = 256)
        assertEquals(96, huge.recommended.sizeMb)
    }

    @Test
    fun normalizesUnsupportedValuesBackToDefault24Mb() {
        assertEquals(24, BufferAdvisor.normalizeMb(0))
        assertEquals(24, BufferAdvisor.normalizeMb(32))
        assertEquals(24, BufferAdvisor.normalizeMb(512))
        assertEquals(48, BufferAdvisor.normalizeMb(48))
        assertEquals(64, BufferAdvisor.normalizeMb(64))
        assertEquals(96, BufferAdvisor.normalizeMb(96))
    }
}
