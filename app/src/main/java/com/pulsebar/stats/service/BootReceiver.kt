package com.pulsebar.stats.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.pulsebar.stats.data.PrefsStore

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val settings = PrefsStore(context).loadSettings()
        if (settings.startOnBoot && settings.overlayEnabled && Settings.canDrawOverlays(context)) {
            OverlayService.start(context)
        }
    }
}
