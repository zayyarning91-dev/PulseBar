package com.pulsebar.stats.service

import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pulsebar.stats.data.PrefsStore

class PulseBarTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val prefs = PrefsStore(this)
        val settings = prefs.loadSettings()
        if (!settings.overlayEnabled && !Settings.canDrawOverlays(this)) {
            refreshTile()
            return
        }
        val nextEnabled = !settings.overlayEnabled
        prefs.saveSettings(settings.copy(overlayEnabled = nextEnabled))
        if (nextEnabled) {
            OverlayService.start(this)
        } else {
            OverlayService.stop(this)
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val enabled = PrefsStore(this).loadSettings().overlayEnabled
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (enabled) "PulseBar On" else "PulseBar Off"
        tile.updateTile()
    }
}
