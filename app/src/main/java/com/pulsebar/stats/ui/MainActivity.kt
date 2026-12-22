package com.pulsebar.stats.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.chip.Chip
import com.pulsebar.stats.data.PrefsStore
import com.pulsebar.stats.databinding.ActivityMainBinding
import com.pulsebar.stats.metrics.BatteryHealthTracker
import com.pulsebar.stats.metrics.ShizukuPowerReader
import com.pulsebar.stats.model.AnchorPosition
import com.pulsebar.stats.model.AppSettings
import com.pulsebar.stats.model.BatterySnapshot
import com.pulsebar.stats.model.MetricType
import com.pulsebar.stats.model.OverlaySlot
import com.pulsebar.stats.overlay.OverlayTextView
import com.pulsebar.stats.service.OverlayService
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsStore
    private lateinit var previewView: OverlayTextView

    private var settings = AppSettings()
    private var slots: MutableList<OverlaySlot> = mutableListOf()
    private var editingSlotId: String = AppSettings.DEFAULT_NORMAL_ID
    private var bindingControls = false

    private val sampleSnapshot = BatterySnapshot(
        timestampMs = System.currentTimeMillis(),
        level = 78,
        isCharging = true,
        isPluggedIn = true,
        tempC = 32f,
        batteryVoltageV = 4.18f,
        batteryCurrentMa = 2450,
        chargerVoltageV = 9.0f,
        chargerCurrentA = 3.2f,
        powerWatts = 28.8f,
        estFullChargeMin = 38,
        netSpeedBytesPerSec = 42_000L,
        displayHz = 90,
        cpuFreqGhz = 2.3f,
        ramFreeGb = 6.2f,
        actualMah = 5760,
        healthPercent = 96,
        isHealthConfirmed = true
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsStore(this)
        settings = prefs.loadSettings()
        slots = prefs.loadSlots().toMutableList()
        editingSlotId = settings.activeSlotId

        previewView = OverlayTextView(this)
        binding.previewContainer.addView(
            previewView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.END or Gravity.CENTER_VERTICAL
            )
        )

        setupSpinners()
        setupListeners()
        refreshAll()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionsUi()
        refreshHealthSummary()
    }

    private fun currentEditingSlot(): OverlaySlot {
        return slots.firstOrNull { it.id == editingSlotId } ?: slots.first()
    }

    private fun updateEditingSlot(transform: (OverlaySlot) -> OverlaySlot) {
        val idx = slots.indexOfFirst { it.id == editingSlotId }
        if (idx < 0) return
        slots[idx] = transform(slots[idx])
        prefs.saveSlots(slots)
        updatePreview()
        reloadServiceIfRunning()
    }

    private fun saveSettingsAndReload(newSettings: AppSettings) {
        settings = newSettings
        prefs.saveSettings(settings)
        reloadServiceIfRunning()
    }

    private fun reloadServiceIfRunning() {
        if (settings.overlayEnabled && Settings.canDrawOverlays(this)) {
            OverlayService.reload(this)
        }
    }

    private fun setupSpinners() {
        binding.spinnerAnchor.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            AnchorPosition.entries.map { it.label }
        )
        binding.spinnerRows.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("1", "2", "3")
        )
    }

    private fun setupListeners() {
        binding.switchMasterOverlay.setOnCheckedChangeListener { _, checked ->
            if (bindingControls) return@setOnCheckedChangeListener
            if (checked) {
                if (!Settings.canDrawOverlays(this)) {
                    bindingControls = true
                    binding.switchMasterOverlay.isChecked = false
                    bindingControls = false
                    requestOverlayPermission()
                    return@setOnCheckedChangeListener
                }
                requestNotificationPermissionIfNeeded()
                saveSettingsAndReload(settings.copy(overlayEnabled = true))
                OverlayService.start(this)
            } else {
                saveSettingsAndReload(settings.copy(overlayEnabled = false))
                OverlayService.stop(this)
            }
        }

        binding.btnPermOverlay.setOnClickListener { requestOverlayPermission() }
        binding.btnPermBattery.setOnClickListener { requestIgnoreBatteryOpt() }
        binding.btnPermShizuku.setOnClickListener {
            if (!ShizukuPowerReader.isAvailable()) {
                Toast.makeText(this, "Shizuku is not running. Optional feature.", Toast.LENGTH_SHORT).show()
            } else {
                ShizukuPowerReader.requestPermission()
                Toast.makeText(this, "Requesting Shizuku permission…", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnRenameSlot.setOnClickListener { showRenameDialog() }
        binding.btnAddSlot.setOnClickListener { addNewSlot() }

        binding.btnSetActiveSlot.setOnClickListener {
            saveSettingsAndReload(settings.copy(activeSlotId = editingSlotId))
            refreshSlotRoles()
            Toast.makeText(this, "Set as Normal active slot", Toast.LENGTH_SHORT).show()
        }
        binding.btnSetLandscapeSlot.setOnClickListener {
            saveSettingsAndReload(settings.copy(landscapeSlotId = editingSlotId))
            refreshSlotRoles()
            Toast.makeText(this, "Set as Landscape auto-switch slot", Toast.LENGTH_SHORT).show()
        }
        binding.btnSetChargingSlot.setOnClickListener {
            saveSettingsAndReload(settings.copy(chargingSlotId = editingSlotId))
            refreshSlotRoles()
            Toast.makeText(this, "Set as Charging slot", Toast.LENGTH_SHORT).show()
        }

        val seekListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser || bindingControls) return
                when (sb?.id) {
                    binding.seekFontSize.id -> {
                        val sp = 7f + (progress / 10f)
                        updateEditingSlot { it.copy(fontSizeSp = sp) }
                        binding.lblFontSize.text = String.format("Font size: %.1f sp", sp)
                    }
                    binding.seekItemGap.id -> {
                        val gap = progress / 10f
                        updateEditingSlot { it.copy(itemGapDp = gap) }
                        binding.lblItemGap.text = String.format("Item gap: %.1f dp", gap)
                    }
                    binding.seekLetterSpacing.id -> {
                        val em = -0.10f + (progress / 100f)
                        updateEditingSlot { it.copy(letterSpacingEm = em) }
                        binding.lblLetterSpacing.text = String.format("Letter spacing: %.2f em", em)
                    }
                    binding.seekOffsetY.id -> {
                        val y = progress / 2f
                        updateEditingSlot { it.copy(offsetYdp = y) }
                        binding.lblOffsetY.text = String.format("Top offset Y: %.1f dp", y)
                    }
                    binding.seekBgAlpha.id -> {
                        updateEditingSlot { it.copy(bgAlpha = progress) }
                        binding.lblBgAlpha.text = "Background opacity: ${(progress * 100 / 255)}%"
                    }
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        }
        binding.seekFontSize.setOnSeekBarChangeListener(seekListener)
        binding.seekItemGap.setOnSeekBarChangeListener(seekListener)
        binding.seekLetterSpacing.setOnSeekBarChangeListener(seekListener)
        binding.seekOffsetY.setOnSeekBarChangeListener(seekListener)
        binding.seekBgAlpha.setOnSeekBarChangeListener(seekListener)

        binding.spinnerAnchor.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (bindingControls) return
                val anchor = AnchorPosition.entries[pos]
                updateEditingSlot { it.copy(anchor = anchor) }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        binding.spinnerRows.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (bindingControls) return
                updateEditingSlot { it.copy(rows = pos + 1) }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        binding.switchAutoLandscape.setOnCheckedChangeListener { _, checked ->
            if (!bindingControls) saveSettingsAndReload(settings.copy(autoSwitchLandscape = checked))
        }
        binding.switchFullscreenOnly.setOnCheckedChangeListener { _, checked ->
            if (!bindingControls) saveSettingsAndReload(settings.copy(fullscreenOnlyLandscape = checked))
        }
        binding.switchChargingPopup.setOnCheckedChangeListener { _, checked ->
            if (!bindingControls) saveSettingsAndReload(settings.copy(askChargingSlotPopup = checked))
        }
        binding.switchFullChargeAlert.setOnCheckedChangeListener { _, checked ->
            if (!bindingControls) saveSettingsAndReload(settings.copy(fullChargeAlertEnabled = checked))
        }
        binding.switchCustomAlarm.setOnCheckedChangeListener { _, checked ->
            if (!bindingControls) saveSettingsAndReload(settings.copy(customAlarmEnabled = checked))
        }
        binding.switchUseShizuku.setOnCheckedChangeListener { _, checked ->
            if (!bindingControls) saveSettingsAndReload(settings.copy(useShizuku = checked))
        }

        binding.btnSaveCalibration.setOnClickListener {
            val cap = binding.edtDesignCapacity.text.toString().toIntOrNull()?.coerceIn(1500, 15000)
                ?: settings.designCapacityMah
            val mul = binding.edtMultiplier.text.toString().toFloatOrNull()?.coerceIn(0.1f, 5.0f)
                ?: settings.currentMultiplier
            saveSettingsAndReload(
                settings.copy(
                    designCapacityMah = cap,
                    currentMultiplier = mul,
                    invertCurrentSign = binding.switchInvertCurrent.isChecked
                )
            )
            binding.txtSubtitle.text = "REDMAGIC 10 Air · $cap mAh"
            refreshHealthSummary()
            Toast.makeText(this, "Calibration saved", Toast.LENGTH_SHORT).show()
        }

        binding.btnExportJson.setOnClickListener {
            val json = prefs.exportJson()
            val cm = getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("PulseBar Config", json))
            Toast.makeText(this, "Config JSON copied to clipboard", Toast.LENGTH_SHORT).show()
        }

        binding.btnImportJson.setOnClickListener {
            val input = EditText(this).apply {
                hint = "Paste PulseBar JSON config"
                minLines = 4
            }
            AlertDialog.Builder(this)
                .setTitle("Import JSON Config")
                .setView(input)
                .setPositiveButton("Import") { _, _ ->
                    if (prefs.importJson(input.text.toString())) {
                        settings = prefs.loadSettings()
                        slots = prefs.loadSlots().toMutableList()
                        editingSlotId = settings.activeSlotId
                        refreshAll()
                        reloadServiceIfRunning()
                        Toast.makeText(this, "Config imported", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "Invalid JSON", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun refreshAll() {
        bindingControls = true
        binding.txtSubtitle.text = "REDMAGIC 10 Air · ${settings.designCapacityMah} mAh"
        binding.switchMasterOverlay.isChecked = settings.overlayEnabled && Settings.canDrawOverlays(this)
        binding.switchAutoLandscape.isChecked = settings.autoSwitchLandscape
        binding.switchFullscreenOnly.isChecked = settings.fullscreenOnlyLandscape
        binding.switchChargingPopup.isChecked = settings.askChargingSlotPopup
        binding.switchFullChargeAlert.isChecked = settings.fullChargeAlertEnabled
        binding.switchCustomAlarm.isChecked = settings.customAlarmEnabled
        binding.switchUseShizuku.isChecked = settings.useShizuku
        binding.edtDesignCapacity.setText(settings.designCapacityMah.toString())
        binding.edtMultiplier.setText(settings.currentMultiplier.toString())
        binding.switchInvertCurrent.isChecked = settings.invertCurrentSign
        bindingControls = false

        rebuildSlotChips()
        loadEditingSlotIntoUi()
        refreshSlotRoles()
        refreshPermissionsUi()
        refreshHealthSummary()
    }

    private fun rebuildSlotChips() {
        binding.chipGroupSlots.removeAllViews()
        for (slot in slots) {
            val chip = Chip(this).apply {
                text = slot.name
                isCheckable = true
                isChecked = slot.id == editingSlotId
                setOnClickListener {
                    editingSlotId = slot.id
                    loadEditingSlotIntoUi()
                }
            }
            binding.chipGroupSlots.addView(chip)
        }
    }

    private fun loadEditingSlotIntoUi() {
        val slot = currentEditingSlot()
        bindingControls = true
        binding.seekFontSize.progress = ((slot.fontSizeSp - 7f) * 10f).toInt().coerceIn(0, 120)
        binding.lblFontSize.text = String.format("Font size: %.1f sp", slot.fontSizeSp)

        binding.seekItemGap.progress = (slot.itemGapDp * 10f).toInt().coerceIn(0, 140)
        binding.lblItemGap.text = String.format("Item gap: %.1f dp", slot.itemGapDp)

        binding.seekLetterSpacing.progress = ((slot.letterSpacingEm + 0.10f) * 100f).toInt().coerceIn(0, 30)
        binding.lblLetterSpacing.text = String.format("Letter spacing: %.2f em", slot.letterSpacingEm)

        binding.seekOffsetY.progress = (slot.offsetYdp * 2f).toInt().coerceIn(0, 80)
        binding.lblOffsetY.text = String.format("Top offset Y: %.1f dp", slot.offsetYdp)

        binding.seekBgAlpha.progress = slot.bgAlpha.coerceIn(0, 255)
        binding.lblBgAlpha.text = "Background opacity: ${(slot.bgAlpha * 100 / 255)}%"

        binding.spinnerAnchor.setSelection(AnchorPosition.entries.indexOf(slot.anchor).coerceAtLeast(0))
        binding.spinnerRows.setSelection((slot.rows - 1).coerceIn(0, 2))
        bindingControls = false

        // Rebuild metric toggle chips for this slot
        binding.chipGroupMetrics.removeAllViews()
        for (metric in MetricType.entries) {
            val chip = Chip(this).apply {
                text = metric.displayName
                isCheckable = true
                isChecked = metric in slot.metrics
                setOnCheckedChangeListener { _, checked ->
                    if (bindingControls) return@setOnCheckedChangeListener
                    updateEditingSlot { cur ->
                        val next = cur.metrics.toMutableList()
                        if (checked && metric !in next) next.add(metric)
                        if (!checked) next.remove(metric)
                        cur.copy(metrics = next)
                    }
                }
            }
            binding.chipGroupMetrics.addView(chip)
        }

        updatePreview()
    }

    private fun updatePreview() {
        val slot = currentEditingSlot()
        val lp = previewView.layoutParams as FrameLayout.LayoutParams
        lp.gravity = when (slot.anchor) {
            AnchorPosition.TOP_LEFT -> Gravity.START or Gravity.CENTER_VERTICAL
            AnchorPosition.TOP_CENTER -> Gravity.CENTER
            AnchorPosition.TOP_RIGHT -> Gravity.END or Gravity.CENTER_VERTICAL
        }
        previewView.layoutParams = lp
        previewView.update(slot, sampleSnapshot, settings.overheatWarningTempC)
    }

    private fun refreshSlotRoles() {
        val normalName = slots.firstOrNull { it.id == settings.activeSlotId }?.name ?: "-"
        val landName = slots.firstOrNull { it.id == settings.landscapeSlotId }?.name ?: "-"
        val chgName = slots.firstOrNull { it.id == settings.chargingSlotId }?.name ?: "-"
        binding.txtSlotRoles.text = "Normal: $normalName  ·  Landscape: $landName  ·  Charging: $chgName"
    }

    private fun showRenameDialog() {
        val slot = currentEditingSlot()
        val input = EditText(this).apply { setText(slot.name) }
        AlertDialog.Builder(this)
            .setTitle("Rename Slot")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty()) {
                    updateEditingSlot { it.copy(name = newName) }
                    rebuildSlotChips()
                    refreshSlotRoles()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addNewSlot() {
        val id = "slot_${UUID.randomUUID().toString().take(8)}"
        val newSlot = OverlaySlot(
            id = id,
            name = "Slot ${slots.size + 1}",
            metrics = listOf(MetricType.BATTERY_TEMP, MetricType.BATTERY_CURRENT, MetricType.POWER_WATTS)
        )
        slots.add(newSlot)
        prefs.saveSlots(slots)
        editingSlotId = id
        rebuildSlotChips()
        loadEditingSlotIntoUi()
    }

    private fun refreshPermissionsUi() {
        binding.btnPermOverlay.text = if (Settings.canDrawOverlays(this)) "Overlay ✓" else "Overlay"
        val pm = getSystemService(PowerManager::class.java)
        val ignoring = pm?.isIgnoringBatteryOptimizations(packageName) ?: false
        binding.btnPermBattery.text = if (ignoring) "Battery ✓" else "Battery Opt"
        binding.btnPermShizuku.text = when {
            ShizukuPowerReader.hasPermission() -> "Shizuku ✓"
            ShizukuPowerReader.isAvailable() -> "Shizuku!"
            else -> "Shizuku"
        }
    }

    private fun refreshHealthSummary() {
        val sessions = prefs.loadSessions()
        val tracker = BatteryHealthTracker(settings.designCapacityMah)
        val summary = tracker.summarize(sessions)
        binding.txtHealthSummary.text = if (summary == null) {
            "No charge cycles recorded yet. Plug in from ≤15% to 100% cutoff for confirmed actual mAh & health %."
        } else {
            val tag = if (summary.confirmed) "Confirmed" else "Estimated"
            val last = sessions.last()
            "$tag health: ${summary.healthPercent}% (${summary.actualMah} / ${settings.designCapacityMah} mAh)\n" +
                "Last session: ${last.startLevel}%→${last.endLevel}% · ${last.measuredMah}mAh · peak ${"%.1f".format(last.maxPowerWatts)}W · max ${"%.0f".format(last.maxTempC)}°C\n" +
                "Saved cycles: ${sessions.size}"
        }
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOpt() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm?.isIgnoringBatteryOptimizations(packageName) == false) {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } else {
            Toast.makeText(this, "Battery optimization already disabled", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 200)
            }
        }
    }
}
