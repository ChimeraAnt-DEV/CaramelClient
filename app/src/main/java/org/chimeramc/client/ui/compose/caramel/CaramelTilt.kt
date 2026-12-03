package org.chimeramc.client.ui.compose.caramel

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext

/**
 * The device tilt, normalised to -1..1 on each axis, for the background parallax.
 *
 * <p>A game rotation vector is preferred because it is already gravity-corrected and stable at
 * rest; the accelerometer is the fallback for devices without one. The value is smoothed towards
 * the raw reading, since a sensor that reports at 50 Hz with no filtering makes the pools jitter
 * rather than drift. Reduce motion returns zero and registers nothing, so the sensor is not held
 * open for a user who asked for calm.
 *
 * <p>It returns the state rather than its value so a draw lambda can read it: a value captured by
 * `drawWithCache` would be frozen at cache-build time, and the parallax would never move.
 */
@Composable
fun rememberTilt(): State<Offset> {
    val context = LocalContext.current
    val enabled = caramelPrefs.motionScale > 0f
    val tilt = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(context, enabled) {
        if (!enabled) {
            tilt.value = Offset.Zero
            return@DisposableEffect onDispose { }
        }
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (manager == null || sensor == null) return@DisposableEffect onDispose { }
        val rotation = sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val raw = if (rotation) {
                    Offset(event.values.getOrElse(0) { 0f } * 3f, event.values.getOrElse(1) { 0f } * 3f)
                } else {
                    Offset(event.values.getOrElse(0) { 0f } / 9.81f, event.values.getOrElse(1) { 0f } / 9.81f)
                }
                val target = Offset(raw.x.coerceIn(-1f, 1f), raw.y.coerceIn(-1f, 1f))
                tilt.value += (target - tilt.value) * 0.15f
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager.unregisterListener(listener) }
    }
    return tilt
}
