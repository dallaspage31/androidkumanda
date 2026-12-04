package com.kumandan.tv.core

data class KeyPressId(
    val deviceId: Int,
    val keyCode: Int,
    val scanCode: Int,
    val downTimeMs: Long
)

sealed class RouteDecision {
    data object PassThrough : RouteDecision()
    data object ConsumeOnly : RouteDecision()
    data class FireShort(val rule: ButtonRule) : RouteDecision()
    data class WaitHold(val rule: ButtonRule, val pressId: KeyPressId) : RouteDecision()
}

class KeyPressRouter {
    private data class TrackedPress(
        val id: KeyPressId,
        val rule: ButtonRule,
        var longFired: Boolean = false
    )

    private val active = linkedMapOf<KeyPressId, TrackedPress>()

    fun onKeyEvent(
        rules: List<ButtonRule>,
        keyCode: Int,
        scanCode: Int,
        action: Int,
        repeatCount: Int,
        deviceId: Int,
        downTimeMs: Long,
        foregroundPackage: String?
    ): RouteDecision {
        val pressId = KeyPressId(deviceId, keyCode, scanCode, downTimeMs)

        if (action == ACTION_UP) {
            val tracked = active.remove(pressId)
                ?: active.values.firstOrNull {
                    it.id.deviceId == deviceId &&
                        it.id.keyCode == keyCode &&
                        it.id.scanCode == scanCode
                }?.also { active.remove(it.id) }
                ?: return RouteDecision.PassThrough

            return if (tracked.rule.longPressActionType != null && !tracked.longFired) {
                RouteDecision.FireShort(tracked.rule)
            } else {
                RouteDecision.ConsumeOnly
            }
        }

        if (action != ACTION_DOWN) {
            return if (active.containsKey(pressId)) RouteDecision.ConsumeOnly else RouteDecision.PassThrough
        }

        val existing = active[pressId]
        if (existing != null) {
            return RouteDecision.ConsumeOnly
        }
        if (repeatCount > 0) {
            val matchRepeat = active.values.any {
                it.id.deviceId == deviceId &&
                    it.id.keyCode == keyCode &&
                    it.id.scanCode == scanCode
            }
            return if (matchRepeat) RouteDecision.ConsumeOnly else RouteDecision.PassThrough
        }

        val rule = KeyMatcher.findMatchingRule(rules, keyCode, scanCode)
            ?: return RouteDecision.PassThrough

        if (rule.excludedPackages.isNotEmpty() && foregroundPackage != null && foregroundPackage in rule.excludedPackages) {
            return RouteDecision.PassThrough
        }

        if (active.size >= MAX_TRACKED_PRESSES) {
            active.remove(active.keys.first())
        }
        val tracked = TrackedPress(pressId, rule, longFired = false)
        active[pressId] = tracked

        return if (rule.longPressActionType != null) {
            RouteDecision.WaitHold(rule, pressId)
        } else {
            RouteDecision.FireShort(rule)
        }
    }

    fun onHoldTimeout(pressId: KeyPressId): ButtonRule? {
        val tracked = active[pressId] ?: return null
        if (tracked.longFired || tracked.rule.longPressActionType == null) return null
        tracked.longFired = true
        return tracked.rule
    }

    fun clear() {
        active.clear()
    }

    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        private const val MAX_TRACKED_PRESSES = 32
    }
}
