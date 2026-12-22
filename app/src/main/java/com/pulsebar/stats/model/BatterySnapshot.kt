package com.pulsebar.stats.model

data class BatterySnapshot(
    val timestampMs: Long = 0L,
    val level: Int = 0,
    val isCharging: Boolean = false,
    val isPluggedIn: Boolean = false,
    val tempC: Float = 0f,
    val batteryVoltageV: Float = 0f,
    val batteryCurrentMa: Int = 0,
    val chargerVoltageV: Float? = null,
    val chargerCurrentA: Float? = null,
    val powerWatts: Float = 0f,
    val estFullChargeMin: Int? = null,
    val netSpeedBytesPerSec: Long = 0L,
    val displayHz: Int = 0,
    val cpuFreqGhz: Float = 0f,
    val ramFreeGb: Float = 0f,
    val actualMah: Int? = null,
    val healthPercent: Int? = null,
    val isHealthConfirmed: Boolean = false,
    val usedShizuku: Boolean = false
)
