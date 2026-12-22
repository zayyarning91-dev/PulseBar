package com.pulsebar.stats

import com.pulsebar.stats.metrics.BatteryHealthTracker
import com.pulsebar.stats.metrics.FullChargeAlertMonitor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PulseBarCoreTest {

    @Test
    fun bypassChargingBelow100NeverTriggersFullAlert() {
        val monitor = FullChargeAlertMonitor()
        for (sec in 0..20) {
            val evt = monitor.update(
                timestampMs = sec * 1000L,
                level = 55,
                isPluggedIn = true,
                currentMa = 0, // REDMAGIC Charge Separation bypass charging
                fullAlertEnabled = true,
                cutoffMa = 80,
                cutoffDurationSeconds = 6,
                customAlarmEnabled = false,
                customAlarmPercent = 80
            )
            assertEquals(FullChargeAlertMonitor.AlertEvent.NONE, evt)
        }
    }

    @Test
    fun fullChargeCutoffFiresOnceAfterSustainedLowCurrent() {
        val monitor = FullChargeAlertMonitor()
        var firedCount = 0
        // Still charging at 100% with 500 mA -> no alert
        assertEquals(
            FullChargeAlertMonitor.AlertEvent.NONE,
            monitor.update(0L, 100, true, 500, true, 80, 6, false, 80)
        )
        // Current drops to 20 mA -> fires only at >= 6s, then never again
        for (sec in 1..15) {
            val evt = monitor.update(
                timestampMs = sec * 1000L,
                level = 100,
                isPluggedIn = true,
                currentMa = 20,
                fullAlertEnabled = true,
                cutoffMa = 80,
                cutoffDurationSeconds = 6,
                customAlarmEnabled = false,
                customAlarmPercent = 80
            )
            if (evt == FullChargeAlertMonitor.AlertEvent.FULL_CHARGE_CUTOFF) firedCount++
        }
        assertEquals(1, firedCount)
    }

    @Test
    fun coulombIntegrationComputesConfirmedHealthFromLowToFull() {
        val tracker = BatteryHealthTracker(designCapacityMah = 6000)
        var t = 0L
        // Simulate 1.0 hour charging at 5400 mA -> 5400 mAh = 90% health of 6000 mAh
        tracker.onSample(t, level = 5, isPluggedIn = true, chargeCurrentMa = 5400, powerWatts = 24f, tempC = 35f)
        for (i in 1..60) {
            t += 60_000L // +1 minute
            val lvl = 5 + ((i * 95) / 60)
            tracker.onSample(t, level = lvl, isPluggedIn = true, chargeCurrentMa = 5400, powerWatts = 24f, tempC = 36f)
        }
        val session = tracker.finalizeFullChargeCutoff(t)
        assertNotNull(session)
        assertTrue(session!!.confirmed)
        assertEquals(5400, session.measuredMah)
        // 5400 mAh over 95% delta (5% -> 100%) extrapolates to ~5684 mAh = 95% of 6000 mAh
        assertEquals(95, session.healthPercent)
    }

    @Test
    fun partialChargeSessionIsMarkedEstimated() {
        val tracker = BatteryHealthTracker(designCapacityMah = 6000)
        var t = 0L
        tracker.onSample(t, level = 40, isPluggedIn = true, chargeCurrentMa = 3000, powerWatts = 15f, tempC = 32f)
        // 30 minutes (1-min polling steps) at 3000 mA = 1500 mAh for 30% -> extrapolated 5000 mAh (83%)
        for (i in 1..30) {
            t += 60_000L
            tracker.onSample(t, level = 40 + i, isPluggedIn = true, chargeCurrentMa = 3000, powerWatts = 15f, tempC = 33f)
        }
        val session = tracker.onSample(t, level = 70, isPluggedIn = false, chargeCurrentMa = 0, powerWatts = 0f, tempC = 33f)
        assertNotNull(session)
        assertFalse(session!!.confirmed)
        assertEquals(5000, session.estimatedFullMah)
    }
}
