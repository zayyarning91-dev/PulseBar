package com.pulsebar.stats.metrics

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader
import java.lang.reflect.Method

/**
 * Optional Shizuku power supply reader for exact charger-side voltage/amp on Android 16 / RedMagicOS 11.
 * Gracefully degrades to null when Shizuku is unavailable or denied.
 */
object ShizukuPowerReader {

    data class RawPowerReading(
        val chargerVoltageV: Float? = null,
        val chargerCurrentA: Float? = null,
        val batteryVoltageV: Float? = null,
        val batteryCurrentMa: Int? = null
    )

    private var cachedNewProcess: Method? = null
    private var triedLookup = false

    fun isAvailable(): Boolean {
        return runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    }

    fun hasPermission(): Boolean {
        return runCatching {
            isAvailable() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun requestPermission(requestCode: Int = 1001) {
        runCatching {
            if (isAvailable() && !hasPermission() && !Shizuku.shouldShowRequestPermissionRationale()) {
                Shizuku.requestPermission(requestCode)
            } else if (isAvailable() && !hasPermission()) {
                Shizuku.requestPermission(requestCode)
            }
        }
    }

    fun readPowerSupply(): RawPowerReading? {
        if (!hasPermission()) return null
        val cmd = "cat /sys/class/power_supply/usb/voltage_now " +
            "/sys/class/power_supply/usb/current_now " +
            "/sys/class/power_supply/battery/voltage_now " +
            "/sys/class/power_supply/battery/current_now 2>/dev/null || true"
        val out = execShell(cmd) ?: return null
        val lines = out.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return null

        val vals = lines.mapNotNull { it.toLongOrNull() }
        // Even better: parse with labeled script so missing nodes never shift positions
        val labeled = execShell(
            "echo \"UV=$(cat /sys/class/power_supply/usb/voltage_now 2>/dev/null)\"; " +
                "echo \"UA=$(cat /sys/class/power_supply/usb/current_now 2>/dev/null)\"; " +
                "echo \"BV=$(cat /sys/class/power_supply/battery/voltage_now 2>/dev/null)\"; " +
                "echo \"BA=$(cat /sys/class/power_supply/battery/current_now 2>/dev/null)\""
        ) ?: return if (vals.isEmpty()) null else RawPowerReading()

        var uv: Long? = null
        var ua: Long? = null
        var bv: Long? = null
        var ba: Long? = null
        for (line in labeled.lineSequence()) {
            val parts = line.split('=', limit = 2)
            if (parts.size != 2) continue
            val v = parts[1].trim().toLongOrNull() ?: continue
            when (parts[0].trim()) {
                "UV" -> uv = v
                "UA" -> ua = v
                "BV" -> bv = v
                "BA" -> ba = v
            }
        }

        return RawPowerReading(
            chargerVoltageV = uv?.let { normalizeVolts(it) },
            chargerCurrentA = ua?.let { normalizeAmps(it) },
            batteryVoltageV = bv?.let { normalizeVolts(it) },
            batteryCurrentMa = ba?.let { normalizeMilliAmps(it) }
        )
    }

    private fun normalizeVolts(raw: Long): Float {
        val absVal = kotlin.math.abs(raw)
        return when {
            absVal > 100_000 -> raw / 1_000_000f // microvolts -> V
            absVal > 100 -> raw / 1_000f         // millivolts -> V
            else -> raw.toFloat()
        }
    }

    private fun normalizeAmps(raw: Long): Float {
        val absVal = kotlin.math.abs(raw)
        return when {
            absVal > 50_000 -> absVal / 1_000_000f // microamps -> A
            absVal > 50 -> absVal / 1_000f         // milliamps -> A
            else -> absVal.toFloat()
        }
    }

    private fun normalizeMilliAmps(raw: Long): Int {
        val absVal = kotlin.math.abs(raw)
        return if (absVal > 50_000) (raw / 1_000L).toInt() else raw.toInt()
    }

    private fun execShell(command: String): String? {
        return runCatching {
            val method = getNewProcessMethod() ?: return null
            val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as? Process
                ?: return null
            val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
            process.waitFor()
            output
        }.getOrNull()
    }

    private fun getNewProcessMethod(): Method? {
        if (!triedLookup) {
            triedLookup = true
            cachedNewProcess = runCatching {
                Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java
                ).apply { isAccessible = true }
            }.getOrNull()
        }
        return cachedNewProcess
    }
}
