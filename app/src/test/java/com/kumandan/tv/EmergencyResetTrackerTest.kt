package com.kumandan.tv

import com.kumandan.tv.core.EmergencyResetTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyResetTrackerTest {

    @Test
    fun triggersOnFourConsecutiveEscapeOrTvExitPresses() {
        val tracker = EmergencyResetTracker(requiredCount = 4, windowMs = 2500L)

        val p1 = tracker.onKey(EmergencyResetTracker.KEYCODE_ESCAPE, EmergencyResetTracker.ACTION_DOWN, 0, 1000L, allowBackKey = false)
        assertEquals(1, p1.count)
        assertFalse(p1.triggered)

        val p2 = tracker.onKey(EmergencyResetTracker.KEYCODE_ESCAPE, EmergencyResetTracker.ACTION_DOWN, 0, 1400L, allowBackKey = false)
        assertEquals(2, p2.count)
        assertFalse(p2.triggered)

        val p3 = tracker.onKey(EmergencyResetTracker.KEYCODE_ESCAPE, EmergencyResetTracker.ACTION_DOWN, 0, 1800L, allowBackKey = false)
        assertEquals(3, p3.count)
        assertFalse(p3.triggered)

        val p4 = tracker.onKey(EmergencyResetTracker.KEYCODE_ESCAPE, EmergencyResetTracker.ACTION_DOWN, 0, 2200L, allowBackKey = false)
        assertEquals(4, p4.count)
        assertTrue(p4.triggered)

        // Also triggers on KEYCODE_TV_EXIT (230) when allowBackKey = false
        tracker.onKey(EmergencyResetTracker.KEYCODE_TV_EXIT, EmergencyResetTracker.ACTION_DOWN, 0, 4000L, allowBackKey = false)
        tracker.onKey(EmergencyResetTracker.KEYCODE_TV_EXIT, EmergencyResetTracker.ACTION_DOWN, 0, 4300L, allowBackKey = false)
        tracker.onKey(EmergencyResetTracker.KEYCODE_TV_EXIT, EmergencyResetTracker.ACTION_DOWN, 0, 4600L, allowBackKey = false)
        val tvExitDone = tracker.onKey(EmergencyResetTracker.KEYCODE_TV_EXIT, EmergencyResetTracker.ACTION_DOWN, 0, 4900L, allowBackKey = false)
        assertTrue(tvExitDone.triggered)
    }

    @Test
    fun triggersOnFourBackPressesOnlyWhenAllowed() {
        val tracker = EmergencyResetTracker(requiredCount = 4, windowMs = 2500L)

        // When allowBackKey = false (e.g. Browser or Launcher), repeated BACK presses never reset
        for (i in 1..4) {
            val blocked = tracker.onKey(
                EmergencyResetTracker.KEYCODE_BACK,
                EmergencyResetTracker.ACTION_DOWN,
                0,
                1000L + i * 200L,
                allowBackKey = false
            )
            assertEquals(0, blocked.count)
            assertFalse(blocked.triggered)
        }

        // When allowBackKey = true (Settings UI), 4x BACK triggers
        tracker.onKey(EmergencyResetTracker.KEYCODE_BACK, EmergencyResetTracker.ACTION_DOWN, 0, 3000L, allowBackKey = true)
        tracker.onKey(EmergencyResetTracker.KEYCODE_BACK, EmergencyResetTracker.ACTION_DOWN, 0, 3300L, allowBackKey = true)
        tracker.onKey(EmergencyResetTracker.KEYCODE_BACK, EmergencyResetTracker.ACTION_DOWN, 0, 3600L, allowBackKey = true)
        val done = tracker.onKey(EmergencyResetTracker.KEYCODE_BACK, EmergencyResetTracker.ACTION_DOWN, 0, 3900L, allowBackKey = true)
        assertTrue(done.triggered)
    }

    @Test
    fun resetsOnTimeoutUnrelatedKeyAndIgnoresRepeats() {
        val tracker = EmergencyResetTracker(requiredCount = 4, windowMs = 2500L)

        tracker.onKey(EmergencyResetTracker.KEYCODE_ESCAPE, EmergencyResetTracker.ACTION_DOWN, 0, 1000L, allowBackKey = false)
        tracker.onKey(EmergencyResetTracker.KEYCODE_ESCAPE, EmergencyResetTracker.ACTION_DOWN, 0, 1300L, allowBackKey = false)

        // Held repeat does not increment
        val rep = tracker.onKey(EmergencyResetTracker.KEYCODE_ESCAPE, EmergencyResetTracker.ACTION_DOWN, 1, 1400L, allowBackKey = false)
        assertEquals(2, rep.count)
        assertFalse(rep.triggered)

        // Unrelated key resets count
        val other = tracker.onKey(19, EmergencyResetTracker.ACTION_DOWN, 0, 1500L, allowBackKey = false)
        assertEquals(0, other.count)

        // Timeout > 2500ms restarts at 1
        tracker.onKey(EmergencyResetTracker.KEYCODE_ESCAPE, EmergencyResetTracker.ACTION_DOWN, 0, 2000L, allowBackKey = false)
        val afterTimeout = tracker.onKey(EmergencyResetTracker.KEYCODE_ESCAPE, EmergencyResetTracker.ACTION_DOWN, 0, 5000L, allowBackKey = false)
        assertEquals(1, afterTimeout.count)
        assertFalse(afterTimeout.triggered)
    }
}
