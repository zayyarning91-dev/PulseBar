package com.pulsebar.stats.metrics

import com.pulsebar.stats.model.BatterySnapshot
import com.pulsebar.stats.model.MetricType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object MetricFormatter {

    private val dateFormat = SimpleDateFormat("EEE d MMM", Locale.ENGLISH)

    fun format(type: MetricType, s: BatterySnapshot, overheatTempC: Float = 42f): FormattedValue {
        return when (type) {
            MetricType.NET_SPEED -> FormattedValue(formatSpeed(s.netSpeedBytesPerSec))
            MetricType.BATTERY_LEVEL -> FormattedValue("${s.level}%")
            MetricType.BATTERY_TEMP -> {
                val hot = s.tempC >= overheatTempC
                FormattedValue(String.format(Locale.US, "%.0f°C", s.tempC), isAlert = hot)
            }
            MetricType.BATTERY_CURRENT -> {
                val sign = if (s.batteryCurrentMa > 0) "+" else ""
                FormattedValue("${sign}${s.batteryCurrentMa}mA")
            }
            MetricType.BATTERY_VOLTAGE -> FormattedValue(String.format(Locale.US, "%.2fV", s.batteryVoltageV))
            MetricType.CHARGER_VOLTAGE -> {
                val v = s.chargerVoltageV ?: s.batteryVoltageV
                FormattedValue(String.format(Locale.US, "%.1fV", v))
            }
            MetricType.CHARGER_CURRENT -> {
                val a = s.chargerCurrentA ?: (kotlin.math.abs(s.batteryCurrentMa) / 1000f)
                FormattedValue(String.format(Locale.US, "%.2fA", a))
            }
            MetricType.POWER_WATTS -> FormattedValue(String.format(Locale.US, "%.1fW", s.powerWatts))
            MetricType.BATTERY_HEALTH -> {
                val h = s.healthPercent
                val mah = s.actualMah
                if (h != null && mah != null) {
                    val mark = if (s.isHealthConfirmed) "" else "~"
                    FormattedValue("${mark}${h}%/${mah}mAh")
                } else {
                    FormattedValue("Calibrating")
                }
            }
            MetricType.EST_CHARGE_TIME -> {
                val m = s.estFullChargeMin
                val text = when {
                    !s.isPluggedIn -> "--"
                    s.level >= 100 -> "Full"
                    m == null -> "Est.."
                    m >= 60 -> "~${m / 60}h${m % 60}m"
                    else -> "~${m}m"
                }
                FormattedValue(text)
            }
            MetricType.DISPLAY_HZ -> FormattedValue(if (s.displayHz > 0) "${s.displayHz}Hz" else "--")
            MetricType.CPU_FREQ -> FormattedValue(String.format(Locale.US, "%.1fGHz", s.cpuFreqGhz))
            MetricType.RAM_FREE -> FormattedValue(String.format(Locale.US, "%.1fG", s.ramFreeGb))
            MetricType.DATE_TIME -> FormattedValue(dateFormat.format(Date(s.timestampMs.takeIf { it > 0 } ?: System.currentTimeMillis())))
        }
    }

    private fun formatSpeed(bytesPerSec: Long): String {
        return when {
            bytesPerSec >= 1_048_576L -> String.format(Locale.US, "%.1fM/s", bytesPerSec / 1_048_576f)
            bytesPerSec >= 1024L -> "${bytesPerSec / 1024L}K/s"
            else -> "${bytesPerSec}B/s"
        }
    }

    data class FormattedValue(
        val text: String,
        val isAlert: Boolean = false
    )
}
