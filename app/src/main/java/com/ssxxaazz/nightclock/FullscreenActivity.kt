package com.ssxxaazz.nightclock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.ssxxaazz.nightclock.ui.screen.FullscreenClock
import com.ssxxaazz.nightclock.ui.theme.NightClockTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal data class BatteryReadout(
    val disconnected: Boolean,
    val percent: Int?
)

internal fun readBatteryReadout(intent: Intent?): BatteryReadout {
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val percent = if (level >= 0 && scale > 0) {
        (level * 100 / scale).coerceIn(0, 100)
    } else {
        null
    }
    return BatteryReadout(
        disconnected = intent != null && intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == 0,
        percent = percent
    )
}

class FullscreenActivity : ComponentActivity() {

    var lowBrightness = false
        private set
    private var dndWasEnabledBeforeSleepMode = false
    private var wasInSleepMode = false
    @Suppress("VisibilityProperty")
    internal var isCoveredByOtherActivity = false

    private val sensorManager: SensorManager by lazy {
        getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }
    private val displayManager: DisplayManager by lazy {
        getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    }
    private var lightSensorListener: SensorEventListener? = null

    private val onBattery = mutableStateOf(false)
    private val batteryPercent = mutableStateOf<Int?>(null)
    private val batterySleep = mutableStateOf(false)
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val batteryReadout = readBatteryReadout(intent)
            batteryPercent.value = batteryReadout.percent
            val newOnBattery = batteryReadout.disconnected
            if (onBattery.value != newOnBattery) {
                onBattery.value = newOnBattery
                updatePowerPolicy()
            }
        }
    }

    private fun updatePowerPolicy() {
        batterySleep.value = lowBrightness && onBattery.value
        val attributes = window.attributes
        attributes.preferredRefreshRate = if (batterySleep.value) {
            displayManager.getDisplay(Display.DEFAULT_DISPLAY)
                ?.supportedModes
                ?.minOfOrNull { it.refreshRate }
                ?: 0f
        } else 0f
        window.attributes = attributes
        if (lowBrightness) {
            stopLightSensor()
            val prefs = getSharedPreferences("night_clock_prefs", Context.MODE_PRIVATE)
            val legacy = prefs.getInt("sleep_mode_brightness", 0)
            val fixed = prefs.getInt("sleep_mode_brightness_min", legacy) == prefs.getInt("sleep_mode_brightness_max", legacy)
            if (!batterySleep.value || !fixed) startLightSensor()
        }
    }

    private val systemUiVisibleForClock = mutableStateOf(false)

    fun toggleSleepMode() {
        lowBrightness = !lowBrightness
        applyCustomBrightness()
        updatePowerPolicy()
    }

    override fun onResume() {
        super.onResume()
        setupWindowFlags()
        val batteryIntent = registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val batteryReadout = readBatteryReadout(batteryIntent)
        batteryPercent.value = batteryReadout.percent
        onBattery.value = batteryReadout.disconnected
        applyCustomBrightness()
        updatePowerPolicy()
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(batteryReceiver)
        stopLightSensor()
        if (lowBrightness) {
            lowBrightness = false
            val layout = window.attributes
            layout.screenBrightness = -1f
            window.attributes = layout

            if (wasInSleepMode && !dndWasEnabledBeforeSleepMode) {
                val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
                if (notificationManager.isNotificationPolicyAccessGranted) {
                    notificationManager.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
                }
            }
            wasInSleepMode = false
        }
        updatePowerPolicy()
    }

    override fun onStop() {
        super.onStop()
        if (!isCoveredByOtherActivity) {
            finish()
        }
        isCoveredByOtherActivity = false
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        setupWindowFlags()
    }

    private fun applyCustomBrightness() {
        val sharedPreferences = getSharedPreferences("night_clock_prefs", Context.MODE_PRIVATE)
        val layout = window.attributes
        if (lowBrightness) {
            if (hasLightSensor()) {
                layout.screenBrightness = computeAutoBrightness(
                    prefs = sharedPreferences,
                    autoFactor = DEFAULT_AUTO_FACTOR
                )
                startLightSensor()
            } else {
                stopLightSensor()
                layout.screenBrightness = computeSleepModeBrightness(sharedPreferences)
            }

            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (!notificationManager.isNotificationPolicyAccessGranted) {
                android.widget.Toast.makeText(this, "Enable Do Not Disturb permission in Settings", android.widget.Toast.LENGTH_LONG).show()
                startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            } else {
                dndWasEnabledBeforeSleepMode = notificationManager.currentInterruptionFilter != android.app.NotificationManager.INTERRUPTION_FILTER_ALL
                if (!dndWasEnabledBeforeSleepMode) {
                    notificationManager.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALARMS)
                }
            }

            wasInSleepMode = true
            android.widget.Toast.makeText(applicationContext, "Sleep Mode", android.widget.Toast.LENGTH_SHORT).show()
        } else {
            stopLightSensor()
            layout.screenBrightness = -1f

            if (wasInSleepMode) {
                if (!dndWasEnabledBeforeSleepMode) {
                    val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
                    if (notificationManager.isNotificationPolicyAccessGranted) {
                        notificationManager.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
                    }
                }
                android.widget.Toast.makeText(applicationContext, "Awake Mode", android.widget.Toast.LENGTH_SHORT).show()
                wasInSleepMode = false
            }
        }
        window.attributes = layout
    }

    private fun computeBaseBrightness(prefs: android.content.SharedPreferences): Float {
        return computeAutoBrightness(
            prefs = prefs,
            autoFactor = DEFAULT_AUTO_FACTOR
        )
    }

    private fun computeSleepModeBrightness(prefs: android.content.SharedPreferences): Float {
        return computeBaseBrightness(prefs)
    }

    private fun hasLightSensor(): Boolean {
        return sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) != null
    }

    private fun startLightSensor() {
        val lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) ?: return
        if (lightSensorListener != null) return

        lightSensorListener = object : SensorEventListener {
            private var lastUpdateMillis = 0L

            override fun onSensorChanged(event: SensorEvent?) {
                event ?: return
                val now = android.os.SystemClock.elapsedRealtime()
                if (batterySleep.value && lastUpdateMillis != 0L && now - lastUpdateMillis < 60_000L) return
                lastUpdateMillis = now
                val lux = event.values[0]
                val autoFactor = computeAutoFactor(lux)
                runOnUiThread {
                    val sharedPreferences = getSharedPreferences("night_clock_prefs", Context.MODE_PRIVATE)
                    val layout = window.attributes
                    layout.screenBrightness = computeAutoBrightness(
                        prefs = sharedPreferences,
                        autoFactor = autoFactor
                    )
                    window.attributes = layout
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        sensorManager.registerListener(
            lightSensorListener,
            lightSensor,
            if (batterySleep.value) 60_000_000 else SensorManager.SENSOR_DELAY_NORMAL
        )
    }

    private fun stopLightSensor() {
        lightSensorListener?.let { listener ->
            sensorManager.unregisterListener(listener)
        }
        lightSensorListener = null
    }

    companion object {
        /** Initial auto factor applied before the first sensor reading arrives (mid-range). */
        private const val DEFAULT_AUTO_FACTOR = 0.5f

        /** Map ambient lux to a brightness scale factor in [0.0, 1.0].
         *  0 lux → 0% equivalent, 200 lux → 100% equivalent.
         *  Uses a natural-log mapping clamped at 200 lux.
         *  Negative lux values are treated as 0 to prevent NaN. */
        fun computeAutoFactor(lux: Float): Float {
            val safeLux = lux.coerceAtLeast(0f)
            return (kotlin.math.ln((safeLux + 1f).toDouble()) / kotlin.math.ln(201.0))
                .toFloat()
                .coerceIn(0f, 1f)
        }

        private fun computeAutoBrightness(
            prefs: android.content.SharedPreferences,
            autoFactor: Float
        ): Float {
            val legacyBrightness = prefs.getInt("sleep_mode_brightness", 0)
            val minBrightness = prefs.getInt("sleep_mode_brightness_min", legacyBrightness)
            val maxBrightness = prefs.getInt("sleep_mode_brightness_max", legacyBrightness)
            return interpolateBrightness(
                minBrightness = minBrightness,
                maxBrightness = maxBrightness,
                autoFactor = autoFactor
            )
        }

        private fun interpolateBrightness(
            minBrightness: Int,
            maxBrightness: Int,
            autoFactor: Float
        ): Float {
            val lowerBrightness = minOf(minBrightness, maxBrightness).coerceIn(0, 100)
            val upperBrightness = maxOf(minBrightness, maxBrightness).coerceIn(0, 100)
            val minBrightnessFraction = lowerBrightness / 200f
            val maxBrightnessFraction = upperBrightness / 200f
            val normalizedFactor = autoFactor.coerceIn(0f, 1f)
            val brightnessRange = maxBrightnessFraction - minBrightnessFraction
            return minBrightnessFraction + (brightnessRange * normalizedFactor)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setupWindowFlags()

        setContent {
            NightClockTheme {
                FullscreenClock(
                    systemUiVisible = systemUiVisibleForClock,
                    batterySleep = batterySleep.value,
                    batteryDisconnected = onBattery.value,
                    batteryPercent = batteryPercent.value,
                    onSettingsClick = {
                        isCoveredByOtherActivity = true
                        val myIntent = Intent(this, SettingsActivity::class.java)
                        startActivity(myIntent)
                    },
                    onSystemUiShow = {
                        showSystemUI()
                    },
                    onSystemUiAutoHide = {
                        systemUiVisibleForClock.value = false
                        hideSystemUI()
                    },
                    onLongPress = {
                        toggleSleepMode()
                    }
                )
            }
        }

        setupSystemUiVisibilityListener {
            systemUiVisibleForClock.value = false
            hideSystemUI()
        }
    }

    private fun showSystemUI() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.show(WindowInsetsCompat.Type.systemBars())
        controller.setAppearanceLightNavigationBars(false)
    }

    private fun hideSystemUI() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE)
    }

    private fun setupSystemUiVisibilityListener(onAutoHide: () -> Unit) {
        val decorView = window.decorView

        decorView.setOnApplyWindowInsetsListener { v, insets ->
            val isVisible = insets.isVisible(android.view.WindowInsets.Type.statusBars()) ||
                    insets.isVisible(android.view.WindowInsets.Type.navigationBars())

            if (isVisible) {
                lifecycleScope.launch {
                    delay(2000)
                    onAutoHide()
                }
            }

            v.onApplyWindowInsets(insets)
        }
    }

    private fun setupWindowFlags() {
        val window = window
        WindowCompat.setDecorFitsSystemWindows(window, false)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setShowWhenLocked(true)
        setTurnScreenOn(true)

        window.attributes.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        setupWindowFlags()
        hideSystemUI()
    }
}
