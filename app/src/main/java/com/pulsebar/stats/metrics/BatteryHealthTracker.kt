package com.pulsebar.stats.metrics

import com.pulsebar.stats.model.ChargeSession
import kotlin.math.roundToInt

/**
 * Pure Kotlin coulomb integration engine for tracking actual battery mAh & health %.
 * - Sessions starting at <= 15% and completing at >= 100% are marked CONFIRMED.
 * - Partial sessions gaining >= 20% are saved as ESTIMATED.
 */
class BatteryHealthTracker(
    private var designCapacityMah: Int = 6000
) {
    private var sessionActive = false
    private var startTimeMs = 0L
    private var lastSampleTimeMs = 0L
    private var startLevel = 0
    private var maxLevel = 0
    private var accumulatedMah = 0.0
    private var maxPowerWatts = 0f
    private var maxTempC = 0f

    private val avgCurrentSamplesMa = ArrayDeque<Int>(20)

    fun setDesignCapacity(mah: Int) {
        designCapacityMah = mah.coerceIn(1500, 15000)
    }

    fun onSample(
        timestampMs: Long,
        level: Int,
        isPluggedIn: Boolean,
        chargeCurrentMa: Int,
        powerWatts: Float,
        tempC: Float
    ): ChargeSession? {
        if (!isPluggedIn) {
            return finishIfActive(timestampMs)
        }

        if (!sessionActive) {
            sessionActive = true
            startTimeMs = timestampMs
            lastSampleTimeMs = timestampMs
            startLevel = level
            maxLevel = level
            accumulatedMah = 0.0
            maxPowerWatts = powerWatts.coerceAtLeast(0f)
            maxTempC = tempC
            avgCurrentSamplesMa.clear()
            if (chargeCurrentMa > 0) avgCurrentSamplesMa.addLast(chargeCurrentMa)
            return null
        }

        val dtMs = (timestampMs - lastSampleTimeMs).coerceIn(0L, 60_000L)
        lastSampleTimeMs = timestampMs

        if (chargeCurrentMa > 0) {
            accumulatedMah += chargeCurrentMa.toDouble() * (dtMs.toDouble() / 3_600_000.0)
            if (avgCurrentSamplesMa.size >= 20) avgCurrentSamplesMa.removeFirst()
            avgCurrentSamplesMa.addLast(chargeCurrentMa)
        }
        if (level > maxLevel) maxLevel = level
        if (powerWatts > maxPowerWatts) maxPowerWatts = powerWatts
        if (tempC > maxTempC) maxTempC = tempC

        return null
    }

    fun finalizeFullChargeCutoff(timestampMs: Long): ChargeSession? {
        if (!sessionActive) return null
        maxLevel = maxOf(maxLevel, 100)
        return finishIfActive(timestampMs)
    }

    private fun finishIfActive(endTimeMs: Long): ChargeSession? {
        if (!sessionActive) return null
        sessionActive = false
        val deltaLevel = maxLevel - startLevel
        if (deltaLevel < 20 || accumulatedMah < 100.0) {
            avgCurrentSamplesMa.clear()
            return null
        }

        val confirmed = startLevel <= 15 && maxLevel >= 100
        val estimatedFullMah = (accumulatedMah * (100.0 / deltaLevel.toDouble())).roundToInt()
            .coerceIn(1000, designCapacityMah + 1500)
        val healthPct = ((estimatedFullMah.toDouble() / designCapacityMah.toDouble()) * 100.0)
            .roundToInt()
            .coerceIn(10, 120)

        avgCurrentSamplesMa.clear()
        return ChargeSession(
            startTimeMs = startTimeMs,
            endTimeMs = endTimeMs,
            startLevel = startLevel,
            endLevel = maxLevel,
            measuredMah = accumulatedMah.roundToInt(),
            estimatedFullMah = estimatedFullMah,
            healthPercent = healthPct,
            confirmed = confirmed,
            maxPowerWatts = maxPowerWatts,
            maxTempC = maxTempC
        )
    }

    /** Returns live estimated full charge time in minutes when charging */
    fun estimateMinutesToFull(level: Int): Int? {
        if (level >= 100) return 0
        if (avgCurrentSamplesMa.isEmpty()) return null
        val avgMa = avgCurrentSamplesMa.average()
        if (avgMa < 100.0) return null
        val remainingMah = designCapacityMah * ((100 - level) / 100.0)
        // Slight taper factor (+12%) for CV phase near 85-100%
        val taper = if (level < 80) 1.12 else 1.25
        val minutes = (remainingMah / avgMa) * 60.0 * taper
        return minutes.roundToInt().coerceIn(1, 600)
    }

    /** Computes current best health summary from saved sessions */
    fun summarize(sessions: List<ChargeSession>): HealthSummary? {
        if (sessions.isEmpty()) return null
        val confirmed = sessions.filter { it.confirmed }
        val pool = if (confirmed.isNotEmpty()) confirmed.takeLast(5) else sessions.takeLast(5)
        val avgMah = pool.map { it.estimatedFullMah }.average().roundToInt()
        val avgHealth = ((avgMah.toDouble() / designCapacityMah.toDouble()) * 100.0)
            .roundToInt()
            .coerceIn(10, 120)
        return HealthSummary(
            actualMah = avgMah,
            healthPercent = avgHealth,
            confirmed = confirmed.isNotEmpty()
        )
    }

    data class HealthSummary(
        val actualMah: Int,
        val healthPercent: Int,
        val confirmed: Boolean
    )
}
