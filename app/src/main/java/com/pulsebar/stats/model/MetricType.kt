package com.pulsebar.stats.model

enum class MetricType(
    val id: String,
    val displayName: String,
    val sampleText: String,
    val description: String
) {
    NET_SPEED("net_speed", "Net Speed", "42KB/s", "Combined mobile + Wi-Fi RX/TX speed"),
    BATTERY_LEVEL("bat_level", "Battery %", "85%", "Current battery percentage"),
    BATTERY_TEMP("bat_temp", "Battery Temp", "31°C", "Battery temperature (red when overheating)"),
    BATTERY_CURRENT("bat_current", "Battery mA", "-457mA", "Real-time battery current (+ charging / - drain)"),
    BATTERY_VOLTAGE("bat_voltage", "Battery V", "4.18V", "Battery terminal voltage"),
    CHARGER_VOLTAGE("chg_voltage", "Charger V", "9.0V", "Charger input voltage (Shizuku for exact USB node)"),
    CHARGER_CURRENT("chg_current", "Charger A", "3.2A", "Charger input current (Shizuku for exact USB node)"),
    POWER_WATTS("power_w", "Power (W)", "28.8W", "Real-time wattage (V × A)"),
    BATTERY_HEALTH("bat_health", "Health / mAh", "96%/5760mAh", "Estimated/confirmed battery health & actual mAh"),
    EST_CHARGE_TIME("est_time", "Est. Full Time", "~42m", "Estimated time remaining to reach 100%"),
    DISPLAY_HZ("display_hz", "Refresh Rate", "90Hz", "Current screen refresh rate"),
    CPU_FREQ("cpu_freq", "CPU Freq", "2.3GHz", "Peak active CPU core frequency"),
    RAM_FREE("ram_free", "RAM Free", "6.2G", "Available system RAM"),
    DATE_TIME("date_time", "Date", "Tue 22 Dec", "Compact day and date");

    companion object {
        fun fromId(id: String): MetricType? = entries.firstOrNull { it.id == id }
    }
}
