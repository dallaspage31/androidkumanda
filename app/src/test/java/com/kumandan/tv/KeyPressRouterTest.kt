package com.kumandan.tv

import com.kumandan.tv.core.ButtonActionType
import com.kumandan.tv.core.ButtonRule
import com.kumandan.tv.core.KeyPressRouter
import com.kumandan.tv.core.RouteDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyPressRouterTest {

    @Test
    fun shortOnlyRuleFiresImmediatelyAndSwallowsRepeatsAndUp() {
        val router = KeyPressRouter()
        val rule = ButtonRule(
            id = "r_short",
            label = "TV Tuşu",
            keyCode = 170,
            scanCode = 377,
            actionType = ButtonActionType.OPEN_BROWSER
        )
        val rules = listOf(rule)

        val dDown = router.onKeyEvent(
            rules = rules,
            keyCode = 170,
            scanCode = 377,
            action = KeyPressRouter.ACTION_DOWN,
            repeatCount = 0,
            deviceId = 5,
            downTimeMs = 1000L,
            foregroundPackage = "com.example.app"
        )
        assertTrue(dDown is RouteDecision.FireShort)
        assertEquals("r_short", (dDown as RouteDecision.FireShort).rule.id)

        val dRepeat = router.onKeyEvent(
            rules = rules,
            keyCode = 170,
            scanCode = 377,
            action = KeyPressRouter.ACTION_DOWN,
            repeatCount = 1,
            deviceId = 5,
            downTimeMs = 1000L,
            foregroundPackage = "com.example.app"
        )
        assertEquals(RouteDecision.ConsumeOnly, dRepeat)

        val dUp = router.onKeyEvent(
            rules = rules,
            keyCode = 170,
            scanCode = 377,
            action = KeyPressRouter.ACTION_UP,
            repeatCount = 0,
            deviceId = 5,
            downTimeMs = 1000L,
            foregroundPackage = "com.example.app"
        )
        assertEquals(RouteDecision.ConsumeOnly, dUp)
    }

    @Test
    fun ruleWithLongPressWaitsHoldAndHandlesQuickReleaseAndTimeout() {
        val router = KeyPressRouter()
        val rule = ButtonRule(
            id = "r_hold",
            label = "Guide",
            keyCode = 172,
            scanCode = 365,
            actionType = ButtonActionType.OPEN_BROWSER,
            longPressActionType = ButtonActionType.OPEN_KUMANDAN
        )
        val rules = listOf(rule)

        // Quick tap: ACTION_DOWN -> WaitHold, then ACTION_UP before timeout -> FireShort
        val quickDown = router.onKeyEvent(
            rules = rules,
            keyCode = 172,
            scanCode = 365,
            action = KeyPressRouter.ACTION_DOWN,
            repeatCount = 0,
            deviceId = 3,
            downTimeMs = 2000L,
            foregroundPackage = null
        )
        assertTrue(quickDown is RouteDecision.WaitHold)

        val quickUp = router.onKeyEvent(
            rules = rules,
            keyCode = 172,
            scanCode = 365,
            action = KeyPressRouter.ACTION_UP,
            repeatCount = 0,
            deviceId = 3,
            downTimeMs = 2000L,
            foregroundPackage = null
        )
        assertTrue(quickUp is RouteDecision.FireShort)
        assertEquals("r_hold", (quickUp as RouteDecision.FireShort).rule.id)

        // Long hold: ACTION_DOWN -> WaitHold, timeout fires once -> Rule, subsequent ACTION_UP -> ConsumeOnly
        val holdDown = router.onKeyEvent(
            rules = rules,
            keyCode = 172,
            scanCode = 365,
            action = KeyPressRouter.ACTION_DOWN,
            repeatCount = 0,
            deviceId = 3,
            downTimeMs = 3000L,
            foregroundPackage = null
        )
        assertTrue(holdDown is RouteDecision.WaitHold)
        val pressId = (holdDown as RouteDecision.WaitHold).pressId

        val firedLong = router.onHoldTimeout(pressId)
        assertEquals("r_hold", firedLong?.id)
        // Second timeout call for same press returns null
        assertNull(router.onHoldTimeout(pressId))

        val holdUp = router.onKeyEvent(
            rules = rules,
            keyCode = 172,
            scanCode = 365,
            action = KeyPressRouter.ACTION_UP,
            repeatCount = 0,
            deviceId = 3,
            downTimeMs = 3000L,
            foregroundPackage = null
        )
        assertEquals(RouteDecision.ConsumeOnly, holdUp)
    }

    @Test
    fun excludedPackageCausesPassThrough() {
        val router = KeyPressRouter()
        val rule = ButtonRule(
            id = "r_excl",
            label = "Red",
            keyCode = 183,
            scanCode = 398,
            actionType = ButtonActionType.BLOCK_NONE,
            excludedPackages = setOf("com.sony.dtv.tvx")
        )
        val rules = listOf(rule)

        val excludedDecision = router.onKeyEvent(
            rules = rules,
            keyCode = 183,
            scanCode = 398,
            action = KeyPressRouter.ACTION_DOWN,
            repeatCount = 0,
            deviceId = 1,
            downTimeMs = 5000L,
            foregroundPackage = "com.sony.dtv.tvx"
        )
        assertEquals(RouteDecision.PassThrough, excludedDecision)

        val normalDecision = router.onKeyEvent(
            rules = rules,
            keyCode = 183,
            scanCode = 398,
            action = KeyPressRouter.ACTION_DOWN,
            repeatCount = 0,
            deviceId = 1,
            downTimeMs = 6000L,
            foregroundPackage = "com.netflix.ninja"
        )
        assertTrue(normalDecision is RouteDecision.FireShort)
    }
}
