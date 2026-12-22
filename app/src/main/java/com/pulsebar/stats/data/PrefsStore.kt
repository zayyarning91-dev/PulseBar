package com.pulsebar.stats.data

import android.content.Context
import android.content.SharedPreferences
import com.pulsebar.stats.model.AnchorPosition
import com.pulsebar.stats.model.AppSettings
import com.pulsebar.stats.model.ChargeSession
import com.pulsebar.stats.model.MetricType
import com.pulsebar.stats.model.OverlaySlot
import org.json.JSONArray
import org.json.JSONObject

class PrefsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching {
            val o = JSONObject(raw)
            AppSettings(
                overlayEnabled = o.optBoolean("overlayEnabled", false),
                updateIntervalMs = o.optLong("updateIntervalMs", 1500L).coerceIn(500L, 10000L),
                designCapacityMah = o.optInt("designCapacityMah", 6000).coerceIn(1500, 15000),
                activeSlotId = o.optString("activeSlotId", AppSettings.DEFAULT_NORMAL_ID),
                landscapeSlotId = o.optString("landscapeSlotId", AppSettings.DEFAULT_LANDSCAPE_ID),
                chargingSlotId = o.optString("chargingSlotId", AppSettings.DEFAULT_CHARGING_ID),
                autoSwitchLandscape = o.optBoolean("autoSwitchLandscape", true),
                fullscreenOnlyLandscape = o.optBoolean("fullscreenOnlyLandscape", true),
                askChargingSlotPopup = o.optBoolean("askChargingSlotPopup", true),
                popupAutoDismissSec = o.optInt("popupAutoDismissSec", 10).coerceIn(4, 30),
                fullChargeAlertEnabled = o.optBoolean("fullChargeAlertEnabled", true),
                fullChargeCutoffMa = o.optInt("fullChargeCutoffMa", 80).coerceIn(10, 400),
                fullChargeCutoffSeconds = o.optInt("fullChargeCutoffSeconds", 6).coerceIn(2, 30),
                customAlarmEnabled = o.optBoolean("customAlarmEnabled", false),
                customAlarmPercent = o.optInt("customAlarmPercent", 80).coerceIn(50, 99),
                overheatWarningTempC = o.optDouble("overheatWarningTempC", 42.0).toFloat(),
                currentMultiplier = o.optDouble("currentMultiplier", 1.0).toFloat().coerceIn(0.1f, 5.0f),
                invertCurrentSign = o.optBoolean("invertCurrentSign", false),
                useShizuku = o.optBoolean("useShizuku", true),
                startOnBoot = o.optBoolean("startOnBoot", true)
            )
        }.getOrDefault(AppSettings())
    }

    fun saveSettings(s: AppSettings) {
        val o = JSONObject().apply {
            put("overlayEnabled", s.overlayEnabled)
            put("updateIntervalMs", s.updateIntervalMs)
            put("designCapacityMah", s.designCapacityMah)
            put("activeSlotId", s.activeSlotId)
            put("landscapeSlotId", s.landscapeSlotId)
            put("chargingSlotId", s.chargingSlotId)
            put("autoSwitchLandscape", s.autoSwitchLandscape)
            put("fullscreenOnlyLandscape", s.fullscreenOnlyLandscape)
            put("askChargingSlotPopup", s.askChargingSlotPopup)
            put("popupAutoDismissSec", s.popupAutoDismissSec)
            put("fullChargeAlertEnabled", s.fullChargeAlertEnabled)
            put("fullChargeCutoffMa", s.fullChargeCutoffMa)
            put("fullChargeCutoffSeconds", s.fullChargeCutoffSeconds)
            put("customAlarmEnabled", s.customAlarmEnabled)
            put("customAlarmPercent", s.customAlarmPercent)
            put("overheatWarningTempC", s.overheatWarningTempC.toDouble())
            put("currentMultiplier", s.currentMultiplier.toDouble())
            put("invertCurrentSign", s.invertCurrentSign)
            put("useShizuku", s.useShizuku)
            put("startOnBoot", s.startOnBoot)
        }
        prefs.edit().putString(KEY_SETTINGS, o.toString()).apply()
    }

    fun loadSlots(): List<OverlaySlot> {
        val raw = prefs.getString(KEY_SLOTS, null) ?: return defaultSlots()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<OverlaySlot>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val metricArr = o.optJSONArray("metrics") ?: JSONArray()
                val metrics = ArrayList<MetricType>(metricArr.length())
                for (j in 0 until metricArr.length()) {
                    MetricType.fromId(metricArr.optString(j))?.let(metrics::add)
                }
                list.add(
                    OverlaySlot(
                        id = o.optString("id", "slot_$i"),
                        name = o.optString("name", "Slot ${i + 1}"),
                        metrics = metrics,
                        rows = o.optInt("rows", 1).coerceIn(1, 3),
                        anchor = AnchorPosition.fromId(o.optString("anchor", AnchorPosition.TOP_RIGHT.id)),
                        offsetXdp = o.optDouble("offsetXdp", 6.0).toFloat(),
                        offsetYdp = o.optDouble("offsetYdp", 4.0).toFloat(),
                        fontSizeSp = o.optDouble("fontSizeSp", 10.5).toFloat().coerceIn(7f, 20f),
                        itemGapDp = o.optDouble("itemGapDp", 4.0).toFloat().coerceIn(0f, 18f),
                        letterSpacingEm = o.optDouble("letterSpacingEm", -0.02).toFloat().coerceIn(-0.1f, 0.25f),
                        padHorizontalDp = o.optDouble("padHorizontalDp", 4.0).toFloat().coerceIn(0f, 14f),
                        padVerticalDp = o.optDouble("padVerticalDp", 1.0).toFloat().coerceIn(0f, 8f),
                        textColor = o.optInt("textColor", 0xFFFFFFFF.toInt()),
                        bgColor = o.optInt("bgColor", 0xFF000000.toInt()),
                        bgAlpha = o.optInt("bgAlpha", 0).coerceIn(0, 255),
                        boldText = o.optBoolean("boldText", true)
                    )
                )
            }
            if (list.isEmpty()) defaultSlots() else list
        }.getOrDefault(defaultSlots())
    }

    fun saveSlots(slots: List<OverlaySlot>) {
        val arr = JSONArray()
        for (slot in slots) {
            val metricsArr = JSONArray()
            slot.metrics.forEach { metricsArr.put(it.id) }
            arr.put(JSONObject().apply {
                put("id", slot.id)
                put("name", slot.name)
                put("metrics", metricsArr)
                put("rows", slot.rows)
                put("anchor", slot.anchor.id)
                put("offsetXdp", slot.offsetXdp.toDouble())
                put("offsetYdp", slot.offsetYdp.toDouble())
                put("fontSizeSp", slot.fontSizeSp.toDouble())
                put("itemGapDp", slot.itemGapDp.toDouble())
                put("letterSpacingEm", slot.letterSpacingEm.toDouble())
                put("padHorizontalDp", slot.padHorizontalDp.toDouble())
                put("padVerticalDp", slot.padVerticalDp.toDouble())
                put("textColor", slot.textColor)
                put("bgColor", slot.bgColor)
                put("bgAlpha", slot.bgAlpha)
                put("boldText", slot.boldText)
            })
        }
        prefs.edit().putString(KEY_SLOTS, arr.toString()).apply()
    }

    fun loadSessions(): List<ChargeSession> {
        val raw = prefs.getString(KEY_SESSIONS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<ChargeSession>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    ChargeSession(
                        startTimeMs = o.optLong("startTimeMs"),
                        endTimeMs = o.optLong("endTimeMs"),
                        startLevel = o.optInt("startLevel"),
                        endLevel = o.optInt("endLevel"),
                        measuredMah = o.optInt("measuredMah"),
                        estimatedFullMah = o.optInt("estimatedFullMah"),
                        healthPercent = o.optInt("healthPercent"),
                        confirmed = o.optBoolean("confirmed"),
                        maxPowerWatts = o.optDouble("maxPowerWatts", 0.0).toFloat(),
                        maxTempC = o.optDouble("maxTempC", 0.0).toFloat()
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    fun saveSessions(sessions: List<ChargeSession>) {
        val trimmed = sessions.takeLast(MAX_SESSIONS)
        val arr = JSONArray()
        for (s in trimmed) {
            arr.put(JSONObject().apply {
                put("startTimeMs", s.startTimeMs)
                put("endTimeMs", s.endTimeMs)
                put("startLevel", s.startLevel)
                put("endLevel", s.endLevel)
                put("measuredMah", s.measuredMah)
                put("estimatedFullMah", s.estimatedFullMah)
                put("healthPercent", s.healthPercent)
                put("confirmed", s.confirmed)
                put("maxPowerWatts", s.maxPowerWatts.toDouble())
                put("maxTempC", s.maxTempC.toDouble())
            })
        }
        prefs.edit().putString(KEY_SESSIONS, arr.toString()).apply()
    }

    fun exportJson(): String {
        val root = JSONObject().apply {
            put("version", 1)
            put("settings", JSONObject(prefs.getString(KEY_SETTINGS, "{}") ?: "{}"))
            put("slots", JSONArray(prefs.getString(KEY_SLOTS, "[]") ?: "[]"))
            put("sessions", JSONArray(prefs.getString(KEY_SESSIONS, "[]") ?: "[]"))
        }
        return root.toString(2)
    }

    fun importJson(json: String): Boolean {
        return runCatching {
            val root = JSONObject(json)
            val editor = prefs.edit()
            root.optJSONObject("settings")?.let { editor.putString(KEY_SETTINGS, it.toString()) }
            root.optJSONArray("slots")?.let { editor.putString(KEY_SLOTS, it.toString()) }
            root.optJSONArray("sessions")?.let { editor.putString(KEY_SESSIONS, it.toString()) }
            editor.apply()
            true
        }.getOrDefault(false)
    }

    fun getSlotById(id: String): OverlaySlot {
        val slots = loadSlots()
        return slots.firstOrNull { it.id == id } ?: slots.first()
    }

    fun defaultSlots(): List<OverlaySlot> = listOf(
        OverlaySlot(
            id = AppSettings.DEFAULT_NORMAL_ID,
            name = "Normal",
            metrics = listOf(
                MetricType.NET_SPEED,
                MetricType.BATTERY_TEMP,
                MetricType.BATTERY_CURRENT,
                MetricType.DATE_TIME
            ),
            rows = 1,
            anchor = AnchorPosition.TOP_RIGHT,
            offsetXdp = 4f,
            offsetYdp = 3f,
            fontSizeSp = 10f,
            itemGapDp = 3.5f,
            letterSpacingEm = -0.02f,
            padHorizontalDp = 3f,
            padVerticalDp = 1f,
            bgAlpha = 0,
            boldText = true
        ),
        OverlaySlot(
            id = AppSettings.DEFAULT_LANDSCAPE_ID,
            name = "Landscape",
            metrics = listOf(
                MetricType.BATTERY_TEMP,
                MetricType.BATTERY_CURRENT,
                MetricType.POWER_WATTS,
                MetricType.BATTERY_LEVEL
            ),
            rows = 1,
            anchor = AnchorPosition.TOP_RIGHT,
            offsetXdp = 6f,
            offsetYdp = 3f,
            fontSizeSp = 10f,
            itemGapDp = 4f,
            letterSpacingEm = -0.02f,
            padHorizontalDp = 4f,
            padVerticalDp = 1f,
            bgAlpha = 90,
            boldText = true
        ),
        OverlaySlot(
            id = AppSettings.DEFAULT_CHARGING_ID,
            name = "Charging",
            metrics = listOf(
                MetricType.CHARGER_VOLTAGE,
                MetricType.CHARGER_CURRENT,
                MetricType.BATTERY_TEMP,
                MetricType.EST_CHARGE_TIME,
                MetricType.BATTERY_HEALTH
            ),
            rows = 1,
            anchor = AnchorPosition.TOP_CENTER,
            offsetXdp = 0f,
            offsetYdp = 3f,
            fontSizeSp = 9.5f,
            itemGapDp = 3.5f,
            letterSpacingEm = -0.03f,
            padHorizontalDp = 4f,
            padVerticalDp = 1f,
            bgAlpha = 110,
            boldText = true
        )
    )

    companion object {
        private const val PREFS_NAME = "pulsebar_prefs"
        private const val KEY_SETTINGS = "settings_json"
        private const val KEY_SLOTS = "slots_json"
        private const val KEY_SESSIONS = "sessions_json"
        private const val MAX_SESSIONS = 15
    }
}
