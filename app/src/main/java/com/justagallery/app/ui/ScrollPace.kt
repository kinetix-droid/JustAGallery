package com.justagallery.app.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** True while a grid is being flung too fast to read. New thumbnail decodes wait until it turns false. */
internal val LocalScrollPace = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(false) }

@Stable
class ScrollPace internal constructor(private val scope: CoroutineScope, private val fastPxPerMs: Float) {
    val fast = mutableStateOf(false)
    private var last = 0L
    private var calm: Job? = null

    val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            val now = SystemClock.uptimeMillis()
            val speed = abs(consumed.y) / (now - last).coerceIn(1L, 100L)
            last = now
            // Calm needs to be clearly slower than fast, so the switch never flickers
            if (speed > fastPxPerMs) fast.value = true else if (speed < fastPxPerMs * 0.5f) fast.value = false
            calm?.cancel()
            calm = scope.launch { delay(90); fast.value = false } // no scroll events: it has stopped
            return Offset.Zero
        }
    }
}

@Composable
fun rememberScrollPace(): ScrollPace {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    return remember { ScrollPace(scope, 1.6f * density) }
}
