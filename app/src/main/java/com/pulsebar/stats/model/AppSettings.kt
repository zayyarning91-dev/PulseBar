package com.pulsebar.stats.model

data class AppSettings(
    val overlayEnabled: Boolean = false,
    val updateIntervalMs: Long = 1500L,
    /** REDMAGIC 10 Air (NX779J) rated battery capacity */
    val designCapacityMah: Int = 6000,
    val activeSlotId: String = DEFAULT_NORMAL_ID,
    val landscapeSlotId: String = DEFAULT_LANDSCAPE_ID,
    val chargingSlotId: String = DEFAULT_CHARGING_ID,
    val autoSwitchLandscape: Boolean = true,
    val fullscreenOnlyLandscape: Boolean = true,
    val askChargingSlotPopup: Boolean = true,
    val popupAutoDismissSec: Int = 10,
    val fullChargeAlertEnabled: Boolean = true,
    val fullChargeCutoffMa: Int = 80,
    val fullChargeCutoffSeconds: Int = 6,
    val customAlarmEnabled: Boolean = false,
    val customAlarmPercent: Int = 80,
    val overheatWarningTempC: Float = 42.0f,
    val currentMultiplier: Float = 1.0f,
    val invertCurrentSign: Boolean = false,
    val useShizuku: Boolean = true,
    val startOnBoot: Boolean = true
) {
    companion object {
        const val DEFAULT_NORMAL_ID = "slot_normal"
        const val DEFAULT_LANDSCAPE_ID = "slot_landscape"
        const val DEFAULT_CHARGING_ID = "slot_charging"
    }
}
