package com.pulsebar.stats.model

data class ChargeSession(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val startLevel: Int,
    val endLevel: Int,
    val measuredMah: Int,
    val estimatedFullMah: Int,
    val healthPercent: Int,
    val confirmed: Boolean,
    val maxPowerWatts: Float,
    val maxTempC: Float
)
