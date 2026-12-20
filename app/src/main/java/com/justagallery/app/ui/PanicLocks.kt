package com.justagallery.app.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Locks the Vault at once when the phone is put face down or shaken hard, using the accelerometer. It listens only while
 * the Vault is open and unlocked, and stops the moment it locks.
 */
@Composable
internal fun PanicLocks(flip: Boolean, shake: Boolean, onLock: () -> Unit) {
    val context = LocalContext.current
    val lock by rememberUpdatedState(onLock)
    DisposableEffect(flip, shake) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if ((!flip && !shake) || sensor == null) return@DisposableEffect onDispose { }
        var downSince = 0L
        var fired = false
        val spikes = ArrayDeque<Long>()
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
            override fun onSensorChanged(e: SensorEvent) {
                val now = SystemClock.elapsedRealtime()
                val x = e.values[0]
                val y = e.values[1]
                val z = e.values[2]
                if (flip) {
                    // Gravity pulls along -z when the screen faces the table, and the phone lies flat
                    if (z < -8.0f && abs(x) < 3f && abs(y) < 3f) {
                        if (downSince == 0L) downSince = now
                        else if (now - downSince > 450L && !fired) { fired = true; lock() }
                    } else {
                        downSince = 0L
                        if (z > -5f) fired = false
                    }
                }
                if (shake) {
                    val g = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
                    if (g > 2.6f && (spikes.isEmpty() || now - spikes.last() > 150L)) {
                        spikes.addLast(now)
                        while (spikes.isNotEmpty() && now - spikes.first() > 1200L) spikes.removeFirst()
                        if (spikes.size >= 3) { spikes.clear(); lock() }
                    }
                }
            }
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager.unregisterListener(listener) }
    }
}
