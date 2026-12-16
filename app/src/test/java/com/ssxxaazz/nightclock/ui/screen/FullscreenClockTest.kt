package com.ssxxaazz.nightclock.ui.screen

import android.content.Intent
import android.content.Context
import android.os.BatteryManager
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.ssxxaazz.nightclock.FullscreenActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FullscreenClockTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<FullscreenActivity>()

    @Before
    fun setUp() {
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("night_clock_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("burn_in", false)
            .putString("text_color", "#2AB32F")
            .commit()
    }

    @Test
    fun unpluggedBattery_showsChargeNumberWithoutPercent() {
        setClockContent(batteryDisconnected = true, batteryPercent = 83)

        composeRule.onNodeWithTag("battery_charge").assertTextEquals("83")
        composeRule.onAllNodesWithText("83%").assertCountEquals(0)
        composeRule.onNodeWithContentDescription(
            "Not connected to external power, battery at 83 percent"
        ).assertIsDisplayed()
    }

    @Test
    fun pluggedBattery_hidesIndicator() {
        setClockContent(batteryDisconnected = false, batteryPercent = 83)

        composeRule.onAllNodesWithTag("battery_indicator").assertCountEquals(0)
        composeRule.onAllNodesWithTag("battery_charge").assertCountEquals(0)
    }

    @Test
    fun activityBatteryBroadcast_updatesIndicatorAndChargeText() {
        RuntimeEnvironment.getApplication().sendBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_USB)
                .putExtra(BatteryManager.EXTRA_LEVEL, 47)
                .putExtra(BatteryManager.EXTRA_SCALE, 100)
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("battery_indicator").assertCountEquals(0)

        RuntimeEnvironment.getApplication().sendBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_PLUGGED, 0)
                .putExtra(BatteryManager.EXTRA_LEVEL, 47)
                .putExtra(BatteryManager.EXTRA_SCALE, 100)
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("battery_charge").assertTextEquals("47")
    }

    @Test
    fun unknownBatteryPercentage_showsPlaceholder() {
        setClockContent(batteryDisconnected = true, batteryPercent = null)

        composeRule.onNodeWithTag("battery_charge").assertTextEquals("--")
        composeRule.onNodeWithContentDescription(
            "Not connected to external power, battery charge unknown"
        ).assertIsDisplayed()
    }

    @Test
    fun settingsIsTopLeft_batteryIsTopRight_andChargeIsCenteredInBody() {
        setClockContent(batteryDisconnected = true, batteryPercent = 83)

        val density = composeRule.density.density
        val rootBounds = composeRule.onNodeWithTag("clock_root")
            .fetchSemanticsNode().boundsInRoot
        val batteryBounds = composeRule.onNodeWithTag("battery_indicator")
            .fetchSemanticsNode().boundsInRoot
        val chargeBounds = composeRule.onNodeWithTag("battery_charge")
            .fetchSemanticsNode().boundsInRoot
        val settingsBounds = composeRule.onNodeWithContentDescription("Settings")
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            "Expected settings to be at the top left",
            settingsBounds.center.x < rootBounds.center.x
        )
        assertTrue(
            "Expected battery to be at the top right",
            batteryBounds.center.x > rootBounds.center.x
        )
        assertEquals(32f, batteryBounds.top / density, 1f)
        assertEquals(
            batteryBounds.left + 19.dp.value * density,
            chargeBounds.center.x,
            1.5f * density
        )
        assertEquals(
            batteryBounds.center.y - 1.dp.value * density,
            chargeBounds.center.y,
            1.5f * density
        )
    }

    @Test
    fun settingsButton_isHiddenWhenSystemControlsAreHidden() {
        setClockContent(
            batteryDisconnected = true,
            batteryPercent = 83,
            systemUiVisible = false
        )

        composeRule.onAllNodesWithContentDescription("Settings").assertCountEquals(0)
        composeRule.onNodeWithTag("battery_indicator").assertIsDisplayed()
    }

    private fun setClockContent(
        batteryDisconnected: Boolean,
        batteryPercent: Int?,
        systemUiVisible: Boolean = true
    ) {
        composeRule.runOnUiThread {
            composeRule.activity.setContent {
                FullscreenClock(
                    systemUiVisible = remember(systemUiVisible) {
                        mutableStateOf(systemUiVisible)
                    },
                    onSettingsClick = {},
                    batteryDisconnected = batteryDisconnected,
                    batteryPercent = batteryPercent
                )
            }
        }
        composeRule.waitForIdle()
    }

}
