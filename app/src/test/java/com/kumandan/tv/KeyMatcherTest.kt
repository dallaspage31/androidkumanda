package com.kumandan.tv

import com.kumandan.tv.core.ButtonActionType
import com.kumandan.tv.core.ButtonRule
import com.kumandan.tv.core.KeyMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyMatcherTest {

    @Test
    fun prioritizesExactKeyAndScanCode() {
        val rules = listOf(
            ButtonRule("1", "Generic", keyCode = 170, scanCode = 0, matchKeyCodeOnly = true, actionType = ButtonActionType.BLOCK_NONE),
            ButtonRule("2", "Exact", keyCode = 170, scanCode = 377, matchKeyCodeOnly = false, actionType = ButtonActionType.LAUNCH_APP, targetPackage = "com.example")
        )
        val matched = KeyMatcher.findMatchingRule(rules, keyCode = 170, scanCode = 377)
        assertEquals("2", matched?.id)
    }

    @Test
    fun matchesUnknownKeyCodeByDistinctScanCode() {
        val rules = listOf(
            ButtonRule("amz", "Amazon", keyCode = 0, scanCode = 615, actionType = ButtonActionType.BLOCK_NONE),
            ButtonRule("nf", "Netflix", keyCode = 0, scanCode = 616, actionType = ButtonActionType.OPEN_KUMANDAN)
        )
        assertEquals("amz", KeyMatcher.findMatchingRule(rules, keyCode = 0, scanCode = 615)?.id)
        assertEquals("nf", KeyMatcher.findMatchingRule(rules, keyCode = 0, scanCode = 616)?.id)
        assertNull(KeyMatcher.findMatchingRule(rules, keyCode = 0, scanCode = 999))
    }

    @Test
    fun skipsDisabledRulesAndSupportsFallback() {
        val rules = listOf(
            ButtonRule("disabled", "Disabled", keyCode = 170, scanCode = 377, actionType = ButtonActionType.BLOCK_NONE, enabled = false),
            ButtonRule("fallback", "Fallback", keyCode = 170, scanCode = 0, matchKeyCodeOnly = true, actionType = ButtonActionType.SYSTEM_HOME)
        )
        val matched = KeyMatcher.findMatchingRule(rules, keyCode = 170, scanCode = 377)
        assertEquals("fallback", matched?.id)
    }

    @Test
    fun defaultMatchKeyCodeOnlyMatchesAcrossDifferentScanCodesForIrAndBtResilience() {
        val rule = ButtonRule(
            id = "tv_ir_bt",
            label = "TV Tuşu",
            keyCode = 170,
            scanCode = 377,
            actionType = ButtonActionType.BLOCK_NONE
        )
        assertTrue(rule.matchKeyCodeOnly)

        // Exact IR scanCode matches
        assertEquals("tv_ir_bt", KeyMatcher.findMatchingRule(listOf(rule), keyCode = 170, scanCode = 377)?.id)
        // Different BT scanCode (or 0) still matches by keyCode
        assertEquals("tv_ir_bt", KeyMatcher.findMatchingRule(listOf(rule), keyCode = 170, scanCode = 999)?.id)
        assertEquals("tv_ir_bt", KeyMatcher.findMatchingRule(listOf(rule), keyCode = 170, scanCode = 0)?.id)
    }
}
