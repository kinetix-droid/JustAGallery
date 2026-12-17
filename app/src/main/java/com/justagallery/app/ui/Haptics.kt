package com.justagallery.app.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.justagallery.app.data.Prefs

/**
 * A light native tick for the few crisp moments: PIN keys, the editor ruler, long-press selection and the
 * favorite heart. No sound. Switched by Settings > Haptics.
 */
@Composable
internal fun rememberHapticTick(): () -> Unit {
    val haptic = LocalHapticFeedback.current
    return remember(haptic) {
        var last = 0L
        val tick: () -> Unit = {
            val now = SystemClock.uptimeMillis()
            // A fast flick of the ruler never machine-guns
            if (Prefs.haptics && now - last >= 45L) {
                last = now
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
        tick
    }
}
