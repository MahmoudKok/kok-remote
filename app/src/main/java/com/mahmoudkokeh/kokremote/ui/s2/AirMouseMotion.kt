package com.mahmoudkokeh.kokremote.ui.s2

import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.View
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.mahmoudkokeh.kokremote.hid.HidLabController
import kotlin.math.sqrt

internal enum class AirMouseSmoothing(val slowHz: Float, val fastHz: Float) {
    Low(9f, 24f), Balanced(5.5f, 19f), High(3.5f, 13f),
}

internal enum class AirMouseDeadZone(val radiansPerSecond: Float) {
    Small(.012f), Medium(.025f), Large(.055f),
}

internal data class AirMousePreferences(
    val sensitivity: Float = 1f,
    val smoothing: AirMouseSmoothing = AirMouseSmoothing.Balanced,
    val deadZone: AirMouseDeadZone = AirMouseDeadZone.Medium,
    val invertHorizontal: Boolean = false,
    val invertVertical: Boolean = false,
) {
    fun save(store: SharedPreferences) {
        store.edit()
            .putFloat("air_mouse_sensitivity", sensitivity)
            .putString("air_mouse_smoothing", smoothing.name)
            .putString("air_mouse_dead_zone", deadZone.name)
            .putBoolean("air_mouse_invert_horizontal", invertHorizontal)
            .putBoolean("air_mouse_invert_vertical", invertVertical)
            .apply()
    }

    companion object {
        val sensitivityRange = .5f..2.5f

        fun load(store: SharedPreferences): AirMousePreferences {
            val defaults = AirMousePreferences()
            val smoothing = store.getString("air_mouse_smoothing", null)
            val deadZone = store.getString("air_mouse_dead_zone", null)
            return AirMousePreferences(
                sensitivity = store.getFloat("air_mouse_sensitivity", defaults.sensitivity)
                    .takeIf { it.isFinite() }?.coerceIn(sensitivityRange) ?: defaults.sensitivity,
                smoothing = AirMouseSmoothing.entries.firstOrNull { it.name == smoothing } ?: defaults.smoothing,
                deadZone = AirMouseDeadZone.entries.firstOrNull { it.name == deadZone } ?: defaults.deadZone,
                invertHorizontal = store.getBoolean("air_mouse_invert_horizontal", defaults.invertHorizontal),
                invertVertical = store.getBoolean("air_mouse_invert_vertical", defaults.invertVertical),
            )
        }
    }
}

internal enum class AirMouseTrackingState { Paused, Starting, Tracking, SensorError }

private const val SamplePeriodMicros = 10_000
private const val MaxSampleGapNanos = 80_000_000L
private const val MaxSampleAgeNanos = 120_000_000L
private const val IllustrationPeriodNanos = 33_000_000L
private const val SensorTimeoutMillis = 1_000L
private const val CursorUnitsPerRadian = 850f
private const val TwoPi = 6.2831855f

/** Sensor callbacks, configuration changes and disposal are confined to the main looper. */
internal class AirMouseMotion(
    private val view: View,
    private val controller: HidLabController,
    private val connection: Long,
    private val onSensorFailure: () -> Unit,
) : SensorEventListener, DisplayManager.DisplayListener {
    private val manager = view.context.getSystemService(SensorManager::class.java)
    private val gyro = manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val displayManager = view.context.getSystemService(DisplayManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var displayListenerRegistered = false
    val supported get() = gyro != null
    var state by mutableStateOf(AirMouseTrackingState.Paused)
        private set
    private val visualOffset = mutableStateOf(Offset.Zero)
    val illustration: State<Offset> get() = visualOffset
    private var stream: HidLabController.AirMouseStream? = null
    private var rotation = Surface.ROTATION_0
    private var minTimestamp = 0L
    private var timestamp = 0L
    private var lastIllustration = 0L
    private var lastUsableAt = 0L
    private var filteredX = 0f
    private var filteredY = 0f
    private var preferences = AirMousePreferences()

    private val watchdog = object : Runnable {
        override fun run() {
            if (stream == null) return
            val remaining = SensorTimeoutMillis - (SystemClock.uptimeMillis() - lastUsableAt)
            if (remaining <= 0L) failSensor() else handler.postDelayed(this, remaining)
        }
    }

    fun updatePreferences(value: AirMousePreferences) {
        if (preferences == value) return
        val previous = preferences
        preferences = value
        if (previous.copy(sensitivity = value.sensitivity) != value) recalibrate()
    }

    fun start() {
        if (stream != null) return
        val sensorManager = manager ?: return
        val sensor = gyro ?: return
        val nextStream = controller.startAirMouseMotion(connection) ?: return
        stream = nextStream
        rotation = view.display?.rotation ?: Surface.ROTATION_0
        resetTracking()
        state = AirMouseTrackingState.Starting
        try {
            if (!sensorManager.registerListener(this, sensor, SamplePeriodMicros, handler)) {
                failSensor()
                return
            }
            displayManager?.let {
                it.registerDisplayListener(this, handler)
                displayListenerRegistered = true
            }
            handler.postDelayed(watchdog, SensorTimeoutMillis)
        } catch (_: RuntimeException) {
            failSensor()
        }
    }

    fun pause() {
        val current = stream
        stream = null
        if (current != null) {
            controller.stopAirMouseMotion(current)
            handler.removeCallbacks(watchdog)
            manager?.unregisterListener(this)
            if (displayListenerRegistered) displayManager?.unregisterDisplayListener(this)
            displayListenerRegistered = false
        }
        resetTracking()
        state = AirMouseTrackingState.Paused
    }

    fun recalibrate() {
        stream?.let(controller::resetAirMouseMotion)
        resetTracking()
    }

    private fun resetTracking() {
        minTimestamp = SystemClock.elapsedRealtimeNanos()
        lastUsableAt = SystemClock.uptimeMillis()
        timestamp = 0L
        lastIllustration = 0L
        resetFilter()
    }

    private fun resetFilter() {
        filteredX = 0f
        filteredY = 0f
        visualOffset.value = Offset.Zero
    }

    private fun failSensor() {
        pause()
        state = AirMouseTrackingState.SensorError
        onSensorFailure()
    }

    override fun onSensorChanged(event: SensorEvent) {
        val current = stream ?: return
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val sampleTime = event.timestamp
        val age = nowNanos - sampleTime
        if (sampleTime < minTimestamp || sampleTime <= timestamp || age !in 0L..MaxSampleAgeNanos) return
        val values = event.values
        if (values.size < 3 || !values[0].isFinite() || !values[1].isFinite() || !values[2].isFinite()) return
        val previous = timestamp
        timestamp = sampleTime
        if (previous == 0L || sampleTime - previous > MaxSampleGapNanos) {
            if (!controller.queueAirMouseMotion(current, 0f, 0f)) pause() else if (previous != 0L) {
                controller.resetAirMouseMotion(current)
                resetFilter()
            }
            return
        }
        val elapsed = (sampleTime - previous) * 1e-9f
        // Android axes: X right, Y up, Z toward the screen viewer. Point with the back
        // of the phone (-Z). Positive yaw about display Y points left; positive pitch
        // about display X points up. HID X/Y increase right/down, respectively.
        val x = values[0]
        val y = values[1]
        val horizontal = when (rotation) {
            Surface.ROTATION_90 -> -x
            Surface.ROTATION_180 -> y
            Surface.ROTATION_270 -> x
            else -> -y
        }
        val vertical = when (rotation) {
            Surface.ROTATION_90 -> y
            Surface.ROTATION_180 -> x
            Surface.ROTATION_270 -> -y
            else -> -x
        }
        val speed = sqrt(horizontal * horizontal + vertical * vertical)
        if (!speed.isFinite()) return

        val threshold = preferences.deadZone.radiansPerSecond
        if (speed <= threshold) {
            filteredX = 0f
            filteredY = 0f
        } else {
            // Subtract the radial threshold continuously. Open the filter at higher
            // speed, and clear old direction immediately on stop or reversal.
            val taper = 1f - threshold / speed
            val smoothing = preferences.smoothing
            val cutoff = smoothing.slowHz + (smoothing.fastHz - smoothing.slowHz) * (speed / 1.5f).coerceAtMost(1f)
            val step = TwoPi * cutoff * elapsed
            val alpha = step / (1f + step)
            filteredX = filterAxis(filteredX, horizontal * taper, alpha)
            filteredY = filterAxis(filteredY, vertical * taper, alpha)
        }
        val gain = CursorUnitsPerRadian * preferences.sensitivity * elapsed
        val dx = filteredX * if (preferences.invertHorizontal) -gain else gain
        val dy = filteredY * if (preferences.invertVertical) -gain else gain
        if (!controller.queueAirMouseMotion(current, dx, dy)) {
            pause()
            return
        }
        lastUsableAt = SystemClock.uptimeMillis()
        if (state != AirMouseTrackingState.Tracking) state = AirMouseTrackingState.Tracking
        if (sampleTime - lastIllustration >= IllustrationPeriodNanos) {
            lastIllustration = sampleTime
            visualOffset.value = Offset((filteredX / 1.5f).coerceIn(-1f, 1f), (filteredY / 1.5f).coerceIn(-1f, 1f))
        }
    }

    private fun filterAxis(previous: Float, sample: Float, alpha: Float): Float = when {
        sample == 0f -> 0f
        previous * sample < 0f -> alpha * sample
        else -> previous + alpha * (sample - previous)
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayRemoved(displayId: Int) = Unit
    override fun onDisplayChanged(displayId: Int) {
        val display = view.display ?: return
        if (display.displayId == displayId && display.rotation != rotation) {
            rotation = display.rotation
            recalibrate()
        }
    }
}
