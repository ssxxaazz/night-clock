package com.ssxxaazz.nightclock

import android.content.Intent
import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BatteryReadoutTest {

    @Test
    fun readBatteryReadout_reportsUnpluggedStateAndChargePercentage() {
        val readout = readBatteryReadout(
            Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_PLUGGED, 0)
                .putExtra(BatteryManager.EXTRA_LEVEL, 83)
                .putExtra(BatteryManager.EXTRA_SCALE, 100)
        )

        assertTrue(readout.disconnected)
        assertEquals(83, readout.percent)
    }

    @Test
    fun readBatteryReadout_reportsExternalPowerAndScalesPercentage() {
        val readout = readBatteryReadout(
            Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_USB)
                .putExtra(BatteryManager.EXTRA_LEVEL, 150)
                .putExtra(BatteryManager.EXTRA_SCALE, 200)
        )

        assertFalse(readout.disconnected)
        assertEquals(75, readout.percent)
    }

    @Test
    fun readBatteryReadout_marksMissingOrInvalidPercentageUnknown() {
        val readout = readBatteryReadout(
            Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_PLUGGED, 0)
                .putExtra(BatteryManager.EXTRA_LEVEL, 30)
                .putExtra(BatteryManager.EXTRA_SCALE, 0)
        )

        assertTrue(readout.disconnected)
        assertEquals(null, readout.percent)
        assertEquals(BatteryReadout(disconnected = false, percent = null), readBatteryReadout(null))
    }
}
