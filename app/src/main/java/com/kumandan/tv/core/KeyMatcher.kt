package com.kumandan.tv.core

object KeyMatcher {
    /**
     * Matches an incoming hardware key press against enabled user rules.
     * Priority:
     * 1. Exact (keyCode, scanCode) match when scanCode > 0.
     * 2. ScanCode-only match when keyCode == 0 (KEYCODE_UNKNOWN) and scanCode > 0.
     * 3. KeyCode-only fallback when rule.matchKeyCodeOnly or rule.scanCode == 0.
     */
    fun findMatchingRule(rules: List<ButtonRule>, keyCode: Int, scanCode: Int): ButtonRule? {
        val enabledRules = rules.filter { it.enabled }
        if (enabledRules.isEmpty()) return null

        // Priority 1: Exact (keyCode, scanCode) match
        if (scanCode > 0) {
            enabledRules.firstOrNull {
                it.keyCode == keyCode && it.scanCode == scanCode
            }?.let { return it }
        }

        // Priority 2: KEYCODE_UNKNOWN (0) matched by scanCode
        if (keyCode == 0 && scanCode > 0) {
            enabledRules.firstOrNull {
                it.scanCode == scanCode
            }?.let { return it }
        }

        // Priority 3: KeyCode fallback for rules without strict scanCode binding
        if (keyCode > 0) {
            enabledRules.firstOrNull {
                (it.matchKeyCodeOnly || it.scanCode == 0) && it.keyCode == keyCode
            }?.let { return it }
        }

        return null
    }
}
