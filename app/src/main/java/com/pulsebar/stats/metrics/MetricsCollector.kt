package com.pulsebar.stats.metrics

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import com.pulsebar.stats.model.AppSettings
import com.pulsebar.stats.model.BatterySnapshot
import com.pulsebar.stats.model.ChargeSession
import com.pulsebar.stats.model.MetricType
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

class MetricsCollector(private val context: Context) {

    private val batteryManager = context.getSystemService(BatteryManager::class.java)
    private val activityManager = context.getSystemService(ActivityManager::class.java)
    private val windowManager = context.getSystemService(WindowManager::class.java)

    private var lastTotalBytes: Long = -1L
    private var lastNetTimeMs: Long = 0L

    fun collect(
        needed: Set<MetricType>,
        settings: AppSettings,
        healthSummary: BatteryHealthTracker.HealthSummary?,
        healthTracker: BatteryHealthTracker,
        forceFullBatteryRead: Boolean = false
    ): BatterySnapshot {
        val nowMs = System.currentTimeMillis()
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100f / scale).roundToInt() else 0

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isPlugged = plugged != 0
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val rawTemp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = rawTemp / 10f

        val rawVoltMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        var batVoltageV = rawVoltMv / 1000f

        // Read battery current from BatteryManager
        var currentMa = readBatteryCurrentMa(settings, isCharging, isPlugged)
        var chgVoltageV: Float? = null
        var chgCurrentA: Float? = null
        var usedShizuku = false

        val needShizuku = settings.useShizuku && (
            forceFullBatteryRead ||
                MetricType.CHARGER_VOLTAGE in needed ||
                MetricType.CHARGER_CURRENT in needed ||
                MetricType.BATTERY_CURRENT in needed ||
                MetricType.POWER_WATTS in needed
            )
        if (needShizuku && ShizukuPowerReader.hasPermission()) {
            val raw = ShizukuPowerReader.readPowerSupply()
            if (raw != null) {
                usedShizuku = true
                chgVoltageV = raw.chargerVoltageV
                chgCurrentA = raw.chargerCurrentA
                raw.batteryVoltageV?.let { if (it > 2.5f && it < 12f) batVoltageV = it }
                raw.batteryCurrentMa?.let {
                    if (it != 0) {
                        var scaled = (it * settings.currentMultiplier).roundToInt()
                        if (settings.invertCurrentSign) scaled = -scaled
                        currentMa = scaled
                    }
                }
            }
        }

        // Fallback charger voltage/amp estimate if USB sysfs isn't accessible
        if (isPlugged && chgVoltageV == null) chgVoltageV = batVoltageV
        if (isPlugged && chgCurrentA == null) chgCurrentA = abs(currentMa) / 1000f

        val powerWatts = if (isPlugged && chgVoltageV != null && chgCurrentA != null && chgCurrentA > 0f) {
            chgVoltageV * chgCurrentA
        } else {
            (batVoltageV * abs(currentMa)) / 1000f
        }

        var estMin: Int? = null
        if (isPlugged && (MetricType.EST_CHARGE_TIME in needed || forceFullBatteryRead)) {
            val sysMs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { batteryManager?.computeChargeTimeRemaining() ?: -1L }.getOrDefault(-1L)
            } else -1L
            estMin = if (sysMs > 0L && sysMs < 24 * 60 * 60 * 1000L) {
                (sysMs / 60_000L).toInt().coerceAtLeast(1)
            } else {
                healthTracker.estimateMinutesToFull(pct)
            }
        }

        val netSpeed = if (MetricType.NET_SPEED in needed) readNetSpeedBytesPerSec() else 0L
        val displayHz = if (MetricType.DISPLAY_HZ in needed) readDisplayHz() else 0
        val cpuFreqGhz = if (MetricType.CPU_FREQ in needed) readPeakCpuFreqGhz() else 0f
        val ramFreeGb = if (MetricType.RAM_FREE in needed) readRamFreeGb() else 0f

        return BatterySnapshot(
            timestampMs = nowMs,
            level = pct,
            isCharging = isCharging,
            isPluggedIn = isPlugged,
            tempC = tempC,
            batteryVoltageV = batVoltageV,
            batteryCurrentMa = currentMa,
            chargerVoltageV = chgVoltageV,
            chargerCurrentA = chgCurrentA,
            powerWatts = powerWatts,
            estFullChargeMin = estMin,
            netSpeedBytesPerSec = netSpeed,
            displayHz = displayHz,
            cpuFreqGhz = cpuFreqGhz,
            ramFreeGb = ramFreeGb,
            actualMah = healthSummary?.actualMah,
            healthPercent = healthSummary?.healthPercent,
            isHealthConfirmed = healthSummary?.confirmed ?: false,
            usedShizuku = usedShizuku
        )
    }

    private fun readBatteryCurrentMa(settings: AppSettings, isCharging: Boolean, isPlugged: Boolean): Int {
        val raw = runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        }.getOrDefault(0)
        // Android devices report either µA (abs > 50_000) or mA
        var ma = if (abs(raw) > 50_000) raw / 1000 else raw
        ma = (ma * settings.currentMultiplier).roundToInt()
        if (settings.invertCurrentSign) ma = -ma
        // Normalize typical polarity when unplugged (drain = negative) unless user manually inverted
        if (!settings.invertCurrentSign && !isPlugged && !isCharging && ma > 0) {
            ma = -ma
        }
        return ma
    }

    private fun readNetSpeedBytesPerSec(): Long {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (rx == TrafficStats.UNSUPPORTED.toLong() || tx == TrafficStats.UNSUPPORTED.toLong()) return 0L
        val total = rx + tx
        val now = SystemClock.elapsedRealtime()
        if (lastTotalBytes < 0L || lastNetTimeMs == 0L) {
            lastTotalBytes = total
            lastNetTimeMs = now
            return 0L
        }
        val dt = now - lastNetTimeMs
        val delta = (total - lastTotalBytes).coerceAtLeast(0L)
        lastTotalBytes = total
        lastNetTimeMs = now
        return if (dt > 0L) (delta * 1000L) / dt else 0L
    }

    @Suppress("DEPRECATION")
    private fun readDisplayHz(): Int {
        return runCatching {
            val rate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                windowManager?.defaultDisplay?.refreshRate ?: 0f
            } else {
                windowManager?.defaultDisplay?.refreshRate ?: 0f
            }
            rate.roundToInt()
        }.getOrDefault(0)
    }

    private fun readPeakCpuFreqGhz(): Float {
        var maxKhz = 0L
        for (i in 0 until 8) {
            val f = File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
            if (!f.canRead()) continue
            val khz = runCatching { f.readText().trim().toLong() }.getOrDefault(0L)
            if (khz > maxKhz) maxKhz = khz
        }
        return maxKhz / 1_000_000f
    }

    private fun readRamFreeGb(): Float {
        val info = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(info)
        return info.availMem / (1024f * 1024f * 1024f)
    }
}
