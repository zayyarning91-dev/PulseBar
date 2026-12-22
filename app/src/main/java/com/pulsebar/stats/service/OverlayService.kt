package com.pulsebar.stats.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.pulsebar.stats.PulseBarApp
import com.pulsebar.stats.R
import com.pulsebar.stats.data.PrefsStore
import com.pulsebar.stats.metrics.BatteryHealthTracker
import com.pulsebar.stats.metrics.FullChargeAlertMonitor
import com.pulsebar.stats.metrics.MetricsCollector
import com.pulsebar.stats.model.AnchorPosition
import com.pulsebar.stats.model.AppSettings
import com.pulsebar.stats.model.OverlaySlot
import com.pulsebar.stats.overlay.ChargingPopupView
import com.pulsebar.stats.overlay.OverlayTextView
import com.pulsebar.stats.ui.MainActivity

class OverlayService : Service() {

    private lateinit var prefs: PrefsStore
    private lateinit var collector: MetricsCollector
    private lateinit var healthTracker: BatteryHealthTracker
    private val alertMonitor = FullChargeAlertMonitor()
    private val handler = Handler(Looper.getMainLooper())

    private var windowManager: WindowManager? = null
    private var overlayView: OverlayTextView? = null
    private var popupView: ChargingPopupView? = null
    private var fsProbeView: View? = null

    private var settings = AppSettings()
    private var slots: List<OverlaySlot> = emptyList()
    private var screenOn = true
    private var isLandscape = false
    private var isFullscreen = false
    private var switchedToChargingSlot = false
    private var previousSlotBeforeCharging: String? = null
    private var wasPluggedIn = false
    private var toneGenerator: ToneGenerator? = null

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!screenOn) return
            sampleAndRender()
            handler.postDelayed(this, settings.updateIntervalMs)
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    handler.removeCallbacks(tickRunnable)
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    handler.removeCallbacks(tickRunnable)
                    handler.post(tickRunnable)
                }
                Intent.ACTION_POWER_CONNECTED -> handlePowerConnected()
                Intent.ACTION_POWER_DISCONNECTED -> handlePowerDisconnected()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsStore(this)
        settings = prefs.loadSettings()
        slots = prefs.loadSlots()
        collector = MetricsCollector(this)
        healthTracker = BatteryHealthTracker(settings.designCapacityMah)
        windowManager = getSystemService(WindowManager::class.java)
        isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        startForeground(NOTIFICATION_ID, buildNotification())
        registerReceivers()
        attachOverlay()
        attachFullscreenProbe()

        // Initialize plugged state without popping up unnecessarily on start
        val batIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        wasPluggedIn = (batIntent?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

        handler.post(tickRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> {
                settings = prefs.loadSettings()
                slots = prefs.loadSlots()
                healthTracker.setDesignCapacity(settings.designCapacityMah)
                updateOverlayLayoutParams()
                handler.removeCallbacks(tickRunnable)
                if (screenOn) handler.post(tickRunnable)
            }
            ACTION_SWITCH_SLOT -> {
                val targetId = intent.getStringExtra(EXTRA_SLOT_ID)
                if (!targetId.isNullOrEmpty()) {
                    settings = settings.copy(activeSlotId = targetId)
                    prefs.saveSettings(settings)
                    switchedToChargingSlot = (targetId == settings.chargingSlotId)
                    updateOverlayLayoutParams()
                    sampleAndRender()
                }
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        isLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        updateOverlayLayoutParams()
        if (screenOn) sampleAndRender()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(tickRunnable)
        runCatching { unregisterReceiver(systemReceiver) }
        dismissChargingPopup()
        detachOverlay()
        detachFullscreenProbe()
        toneGenerator?.release()
        toneGenerator = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerReceivers() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(systemReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(systemReceiver, filter)
        }
    }

    private fun handlePowerConnected() {
        if (wasPluggedIn) return
        wasPluggedIn = true
        if (settings.askChargingSlotPopup && settings.activeSlotId != settings.chargingSlotId && !switchedToChargingSlot) {
            showChargingPopup()
        }
        sampleAndRender()
    }

    private fun handlePowerDisconnected() {
        wasPluggedIn = false
        dismissChargingPopup()

        // Finalize any active charging session
        val completed = healthTracker.onSample(
            timestampMs = System.currentTimeMillis(),
            level = 0,
            isPluggedIn = false,
            chargeCurrentMa = 0,
            powerWatts = 0f,
            tempC = 0f
        )
        if (completed != null) {
            val sessions = prefs.loadSessions() + completed
            prefs.saveSessions(sessions)
        }

        alertMonitor.reset()

        // Auto-revert to Normal slot if user switched to Charging slot on plug-in
        if (switchedToChargingSlot) {
            val restoreId = previousSlotBeforeCharging ?: AppSettings.DEFAULT_NORMAL_ID
            switchedToChargingSlot = false
            previousSlotBeforeCharging = null
            settings = settings.copy(activeSlotId = restoreId)
            prefs.saveSettings(settings)
            updateOverlayLayoutParams()
        }
        sampleAndRender()
    }

    private fun resolveEffectiveSlot(): OverlaySlot {
        val targetId = when {
            switchedToChargingSlot -> settings.chargingSlotId
            settings.autoSwitchLandscape && isLandscape && (!settings.fullscreenOnlyLandscape || isFullscreen) ->
                settings.landscapeSlotId
            else -> settings.activeSlotId
        }
        return slots.firstOrNull { it.id == targetId }
            ?: slots.firstOrNull { it.id == settings.activeSlotId }
            ?: slots.firstOrNull()
            ?: prefs.defaultSlots().first()
    }

    private fun sampleAndRender() {
        if (!Settings.canDrawOverlays(this)) return
        val slot = resolveEffectiveSlot()
        val needed = slot.metrics.toSet()
        val sessions = prefs.loadSessions()
        val healthSummary = healthTracker.summarize(sessions)

        val snap = collector.collect(
            needed = needed,
            settings = settings,
            healthSummary = healthSummary,
            healthTracker = healthTracker,
            forceFullBatteryRead = wasPluggedIn || settings.fullChargeAlertEnabled
        )

        // Update coulomb tracker whenever plugged in
        if (snap.isPluggedIn) {
            val chargeMa = if (snap.batteryCurrentMa > 0) snap.batteryCurrentMa else kotlin.math.abs(snap.batteryCurrentMa)
            healthTracker.onSample(
                timestampMs = snap.timestampMs,
                level = snap.level,
                isPluggedIn = true,
                chargeCurrentMa = if (snap.level < 100 || chargeMa > settings.fullChargeCutoffMa) chargeMa else 0,
                powerWatts = snap.powerWatts,
                tempC = snap.tempC
            )
        }

        // Check full-charge cutoff alert (safe for Charge Separation bypass charging)
        val alertEvent = alertMonitor.update(
            timestampMs = snap.timestampMs,
            level = snap.level,
            isPluggedIn = snap.isPluggedIn,
            currentMa = snap.batteryCurrentMa,
            fullAlertEnabled = settings.fullChargeAlertEnabled,
            cutoffMa = settings.fullChargeCutoffMa,
            cutoffDurationSeconds = settings.fullChargeCutoffSeconds,
            customAlarmEnabled = settings.customAlarmEnabled,
            customAlarmPercent = settings.customAlarmPercent
        )

        when (alertEvent) {
            FullChargeAlertMonitor.AlertEvent.FULL_CHARGE_CUTOFF -> {
                triggerVibrateAndBeep(
                    title = "Battery Fully Charged (100%)",
                    body = "Charging current stopped. You can unplug the charger."
                )
                healthTracker.finalizeFullChargeCutoff(snap.timestampMs)?.let { session ->
                    prefs.saveSessions(prefs.loadSessions() + session)
                }
            }
            FullChargeAlertMonitor.AlertEvent.CUSTOM_PERCENT_REACHED -> {
                triggerVibrateAndBeep(
                    title = "Charge Limit Reached (${snap.level}%)",
                    body = "Battery reached your custom alarm level."
                )
            }
            FullChargeAlertMonitor.AlertEvent.NONE -> Unit
        }

        overlayView?.update(slot, snap, settings.overheatWarningTempC)
    }

    private fun triggerVibrateAndBeep(title: String, body: String) {
        // 1 crisp vibration pulse
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            }
            vibrator?.vibrate(VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE))
        }

        // 1 short beep
        runCatching {
            if (toneGenerator == null) {
                toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
            }
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 180)
        }

        // Lightweight alert notification
        runCatching {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val n = NotificationCompat.Builder(this, PulseBarApp.CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_tile_pulsebar)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .build()
            nm.notify(ALERT_NOTIFICATION_ID, n)
        }
    }

    private fun attachOverlay() {
        if (overlayView != null || !Settings.canDrawOverlays(this)) return
        val view = OverlayTextView(this)
        overlayView = view
        runCatching {
            windowManager?.addView(view, buildOverlayParams(resolveEffectiveSlot()))
        }
    }

    private fun updateOverlayLayoutParams() {
        val view = overlayView ?: return
        runCatching {
            windowManager?.updateViewLayout(view, buildOverlayParams(resolveEffectiveSlot()))
        }
    }

    private fun buildOverlayParams(slot: OverlaySlot): WindowManager.LayoutParams {
        val d = resources.displayMetrics.density
        val gravity = when (slot.anchor) {
            AnchorPosition.TOP_LEFT -> Gravity.TOP or Gravity.START
            AnchorPosition.TOP_CENTER -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
            AnchorPosition.TOP_RIGHT -> Gravity.TOP or Gravity.END
        }
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
            x = (slot.offsetXdp * d).toInt()
            y = (slot.offsetYdp * d).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun detachOverlay() {
        overlayView?.let { runCatching { windowManager?.removeView(it) } }
        overlayView = null
    }

    /**
     * Tiny 1px transparent probe view to detect fullscreen apps (like games/videos) in landscape
     * with near-zero memory or CPU cost.
     */
    private fun attachFullscreenProbe() {
        if (fsProbeView != null || !Settings.canDrawOverlays(this)) return
        val probe = View(this)
        probe.viewTreeObserver.addOnGlobalLayoutListener {
            val h = probe.height
            val screenH = resources.displayMetrics.heightPixels
            val newFs = h > 0 && h >= (screenH * 0.98f).toInt()
            if (newFs != isFullscreen) {
                isFullscreen = newFs
                if (settings.autoSwitchLandscape && isLandscape) {
                    updateOverlayLayoutParams()
                    if (screenOn) sampleAndRender()
                }
            }
        }
        fsProbeView = probe
        val lp = WindowManager.LayoutParams(
            1,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 0f
        }
        runCatching { windowManager?.addView(probe, lp) }
    }

    private fun detachFullscreenProbe() {
        fsProbeView?.let { runCatching { windowManager?.removeView(it) } }
        fsProbeView = null
    }

    private fun showChargingPopup() {
        if (!Settings.canDrawOverlays(this)) return
        dismissChargingPopup()
        val chgSlot = slots.firstOrNull { it.id == settings.chargingSlotId } ?: return
        val view = ChargingPopupView(
            context = this,
            chargingSlotName = chgSlot.name,
            autoDismissSec = settings.popupAutoDismissSec
        ) { switchToCharging ->
            dismissChargingPopup()
            if (switchToCharging) {
                previousSlotBeforeCharging = settings.activeSlotId
                switchedToChargingSlot = true
                updateOverlayLayoutParams()
                sampleAndRender()
            }
        }
        popupView = view

        val d = resources.displayMetrics.density
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (56 * d).toInt()
        }
        runCatching { windowManager?.addView(view, lp) }
    }

    private fun dismissChargingPopup() {
        popupView?.let {
            it.cancel()
            runCatching { windowManager?.removeView(it) }
        }
        popupView = null
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, PulseBarApp.CHANNEL_OVERLAY)
            .setSmallIcon(R.drawable.ic_tile_pulsebar)
            .setContentTitle("PulseBar active")
            .setContentText("Monitoring system stats in status bar")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    companion object {
        const val NOTIFICATION_ID = 101
        const val ALERT_NOTIFICATION_ID = 102
        const val ACTION_STOP = "com.pulsebar.stats.ACTION_STOP"
        const val ACTION_RELOAD = "com.pulsebar.stats.ACTION_RELOAD"
        const val ACTION_SWITCH_SLOT = "com.pulsebar.stats.ACTION_SWITCH_SLOT"
        const val EXTRA_SLOT_ID = "extra_slot_id"

        fun start(context: Context) {
            val intent = Intent(context, OverlayService::class.java)
            context.startForegroundService(intent)
        }

        fun reload(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply { action = ACTION_RELOAD }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }
}
