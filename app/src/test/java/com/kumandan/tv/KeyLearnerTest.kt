package com.kumandan.tv

import com.kumandan.tv.core.KeyLearner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyLearnerTest {

    @Test
    fun confirmsAfterThreeIdenticalDownPresses() {
        val learner = KeyLearner(3)
        assertTrue(learner.start(3) is KeyLearner.LearnState.Waiting)
        assertTrue(learner.isActive())

        val s1 = learner.onKey(170, 377, KeyLearner.ACTION_DOWN, 0, "KEYCODE_TV")
        assertTrue(s1 is KeyLearner.LearnState.Progress)
        assertEquals(1, (s1 as KeyLearner.LearnState.Progress).count)

        val s2 = learner.onKey(170, 377, KeyLearner.ACTION_DOWN, 0, "KEYCODE_TV")
        assertTrue(s2 is KeyLearner.LearnState.Progress)
        assertEquals(2, (s2 as KeyLearner.LearnState.Progress).count)

        val s3 = learner.onKey(170, 377, KeyLearner.ACTION_DOWN, 0, "KEYCODE_TV")
        assertTrue(s3 is KeyLearner.LearnState.Confirmed)
        assertEquals(170, (s3 as KeyLearner.LearnState.Confirmed).keyCode)
        assertEquals(377, s3.scanCode)
        assertFalse(learner.isActive())
    }

    @Test
    fun confirmsImmediatelyOnSinglePressInQuickLearnMode() {
        val learner = KeyLearner(3)
        val waiting = learner.start(1)
        assertTrue(waiting is KeyLearner.LearnState.Waiting)
        assertEquals(1, (waiting as KeyLearner.LearnState.Waiting).requiredCount)

        val confirmed = learner.onKey(195, 587, KeyLearner.ACTION_DOWN, 0, "KEYCODE_BUTTON_8")
        assertTrue(confirmed is KeyLearner.LearnState.Confirmed)
        assertEquals(195, (confirmed as KeyLearner.LearnState.Confirmed).keyCode)
        assertEquals(587, confirmed.scanCode)
        assertFalse(learner.isActive())
    }

    @Test
    fun resetsCounterWhenDifferentKeyPressed() {
        val learner = KeyLearner(3)
        learner.start(3)

        learner.onKey(170, 377, KeyLearner.ACTION_DOWN, 0, "KEYCODE_TV")
        learner.onKey(170, 377, KeyLearner.ACTION_DOWN, 0, "KEYCODE_TV")

        val changed = learner.onKey(0, 615, KeyLearner.ACTION_DOWN, 0, "KEYCODE_UNKNOWN")
        assertTrue(changed is KeyLearner.LearnState.Progress)
        val p = changed as KeyLearner.LearnState.Progress
        assertEquals(1, p.count)
        assertEquals(0, p.keyCode)
        assertEquals(615, p.scanCode)

        learner.onKey(0, 615, KeyLearner.ACTION_DOWN, 0, "KEYCODE_UNKNOWN")
        val done = learner.onKey(0, 615, KeyLearner.ACTION_DOWN, 0, "KEYCODE_UNKNOWN")
        assertTrue(done is KeyLearner.LearnState.Confirmed)
        assertEquals(615, (done as KeyLearner.LearnState.Confirmed).scanCode)
    }

    @Test
    fun ignoresRepeatsAndKeyUpAndProtectsVolumeAndTvPowerKeys() {
        assertTrue(KeyLearner.isProtectedNavigationKey(24))  // VOLUME_UP
        assertTrue(KeyLearner.isProtectedNavigationKey(25))  // VOLUME_DOWN
        assertTrue(KeyLearner.isProtectedNavigationKey(164)) // VOLUME_MUTE
        assertTrue(KeyLearner.isProtectedNavigationKey(177)) // TV_POWER

        val learner = KeyLearner(3)
        learner.start(3)

        val upIgnored = learner.onKey(170, 377, 1, 0, "KEYCODE_TV")
        assertTrue(upIgnored is KeyLearner.LearnState.Waiting)

        val dpadRejected = learner.onKey(KeyLearner.KEYCODE_DPAD_CENTER, 28, KeyLearner.ACTION_DOWN, 0, "DPAD_CENTER")
        assertTrue(dpadRejected is KeyLearner.LearnState.Waiting)
        assertNotNull((dpadRejected as KeyLearner.LearnState.Waiting).note)

        val homeRejected = learner.onKey(KeyLearner.KEYCODE_HOME, 102, KeyLearner.ACTION_DOWN, 0, "KEYCODE_HOME")
        assertTrue(homeRejected is KeyLearner.LearnState.Waiting)
        assertNotNull((homeRejected as KeyLearner.LearnState.Waiting).note)

        val volUpRejected = learner.onKey(24, 115, KeyLearner.ACTION_DOWN, 0, "KEYCODE_VOLUME_UP")
        assertTrue(volUpRejected is KeyLearner.LearnState.Waiting)
        assertNotNull((volUpRejected as KeyLearner.LearnState.Waiting).note)

        val tvPowerRejected = learner.onKey(177, 0, KeyLearner.ACTION_DOWN, 0, "KEYCODE_TV_POWER")
        assertTrue(tvPowerRejected is KeyLearner.LearnState.Waiting)
        assertNotNull((tvPowerRejected as KeyLearner.LearnState.Waiting).note)

        learner.onKey(170, 377, KeyLearner.ACTION_DOWN, 0, "KEYCODE_TV")
        val afterDpadDown = learner.onKey(KeyLearner.KEYCODE_DPAD_DOWN, 108, KeyLearner.ACTION_DOWN, 0, "KEYCODE_DPAD_DOWN")
        assertTrue(afterDpadDown is KeyLearner.LearnState.Progress)
        val p = afterDpadDown as KeyLearner.LearnState.Progress
        assertEquals("KEYCODE_TV", p.keyName)
        assertEquals(1, p.count)
        assertNotNull(p.note)

        val repeatIgnored = learner.onKey(170, 377, KeyLearner.ACTION_DOWN, 1, "KEYCODE_TV")
        assertEquals(1, (repeatIgnored as KeyLearner.LearnState.Progress).count)
    }

    @Test
    fun cancelsOnBackEscapeAndTvExitAndProtectsTvExit() {
        assertTrue(KeyLearner.isProtectedNavigationKey(KeyLearner.KEYCODE_TV_EXIT))

        val learner = KeyLearner(3)
        learner.start(3)
        learner.onKey(170, 377, KeyLearner.ACTION_DOWN, 0, "KEYCODE_TV")
        val cancelledBack = learner.onKey(KeyLearner.KEYCODE_BACK, 158, KeyLearner.ACTION_DOWN, 0, "KEYCODE_BACK")
        assertTrue(cancelledBack is KeyLearner.LearnState.Cancelled)
        assertFalse(learner.isActive())

        learner.start(3)
        learner.onKey(170, 377, KeyLearner.ACTION_DOWN, 0, "KEYCODE_TV")
        val cancelledEscape = learner.onKey(KeyLearner.KEYCODE_ESCAPE, 1, KeyLearner.ACTION_DOWN, 0, "KEYCODE_ESCAPE")
        assertTrue(cancelledEscape is KeyLearner.LearnState.Cancelled)
        assertFalse(learner.isActive())

        learner.start(3)
        learner.onKey(170, 377, KeyLearner.ACTION_DOWN, 0, "KEYCODE_TV")
        val cancelledTvExit = learner.onKey(KeyLearner.KEYCODE_TV_EXIT, 174, KeyLearner.ACTION_DOWN, 0, "KEYCODE_TV_EXIT")
        assertTrue(cancelledTvExit is KeyLearner.LearnState.Cancelled)
        assertFalse(learner.isActive())
    }
}
