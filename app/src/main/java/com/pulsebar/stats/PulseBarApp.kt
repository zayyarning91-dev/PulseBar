package com.pulsebar.stats

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class PulseBarApp : Application() {

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val overlayChannel = NotificationChannel(
            CHANNEL_OVERLAY,
            "PulseBar Overlay",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Keeps the status bar stats overlay active with minimal overhead"
            setShowBadge(false)
        }
        val alertChannel = NotificationChannel(
            CHANNEL_ALERTS,
            "Battery Charge Alerts",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Full-charge cutoff and battery temperature alerts"
        }
        manager.createNotificationChannel(overlayChannel)
        manager.createNotificationChannel(alertChannel)
    }

    companion object {
        const val CHANNEL_OVERLAY = "pulsebar_overlay"
        const val CHANNEL_ALERTS = "pulsebar_alerts"
    }
}
