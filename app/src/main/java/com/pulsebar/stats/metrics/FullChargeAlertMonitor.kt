package com.pulsebar.stats.metrics

import kotlin.math.abs

/**
 * State machine for 100% full-charge cutoff detection.
 * Safe for REDMAGIC Charge Separation (Bypass Charging): never triggers below 100%
 * even if current drops to 0 mA while plugged in.
 */
class FullChargeAlertMonitor {

    private var lowCurrentSinceMs: Long? = null
    private var fullAlertFiredForCycle = false
    private var customAlertFiredForCycle = false

    fun update(
        timestampMs: Long,
        level: Int,
        isPluggedIn: Boolean,
        currentMa: Int,
        fullAlertEnabled: Boolean,
        cutoffMa: Int,
        cutoffDurationSeconds: Int,
        customAlarmEnabled: Boolean,
        customAlarmPercent: Int
    ): AlertEvent {
        if (!isPluggedIn) {
            reset()
            return AlertEvent.NONE
        }

        if (level < 98) {
            fullAlertFiredForCycle = false
            lowCurrentSinceMs = null
        }

        if (customAlarmEnabled && !customAlertFiredForCycle && level >= customAlarmPercent && level < 100) {
            customAlertFiredForCycle = true
            return AlertEvent.CUSTOM_PERCENT_REACHED
        }

        if (!fullAlertEnabled || fullAlertFiredForCycle || level < 100) {
            lowCurrentSinceMs = null
            return AlertEvent.NONE
        }

        // At 100% and plugged in: wait until current stays below cutoffMa continuously
        val isBelowCutoff = abs(currentMa) <= cutoffMa
        if (!isBelowCutoff) {
            lowCurrentSinceMs = null
            return AlertEvent.NONE
        }

        val since = lowCurrentSinceMs
        if (since == null) {
            lowCurrentSinceMs = timestampMs
            return AlertEvent.NONE
        }

        val elapsedMs = timestampMs - since
        if (elapsedMs >= cutoffDurationSeconds * 1000L) {
            fullAlertFiredForCycle = true
            return AlertEvent.FULL_CHARGE_CUTOFF
        }
        return AlertEvent.NONE
    }

    fun reset() {
        lowCurrentSinceMs = null
        fullAlertFiredForCycle = false
        customAlertFiredForCycle = false
    }

    enum class AlertEvent {
        NONE,
        CUSTOM_PERCENT_REACHED,
        FULL_CHARGE_CUTOFF
    }
}
