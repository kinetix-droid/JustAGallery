package com.justagallery.app.ui

import android.content.Context
import android.media.AudioManager
import android.view.WindowManager
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Brightness and media volume for the viewer's swipe gestures, plus the short on-screen label. */
class Levels(context: Context) {
    var label by mutableStateOf<String?>(null)
    private val activity = context.findActivity()
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var carry = 0f

    fun brightness(fraction: Float) {
        val window = activity?.window ?: return
        val a = window.attributes
        a.screenBrightness = ((if (a.screenBrightness < 0f) 0.5f else a.screenBrightness) + fraction).coerceIn(0.02f, 1f)
        window.attributes = a
        label = "Brightness ${(a.screenBrightness * 100).toInt()}%"
    }

    fun volume(fraction: Float) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        carry += fraction * max * 1.5f
        val steps = carry.toInt()
        if (steps != 0) {
            carry -= steps
            audio.setStreamVolume(AudioManager.STREAM_MUSIC,
                (audio.getStreamVolume(AudioManager.STREAM_MUSIC) + steps).coerceIn(0, max), 0)
        }
        label = "Volume ${audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max}%"
    }

    /** Brightness is temporary: it goes back to the system setting. */
    fun restore() {
        val window = activity?.window ?: return
        window.attributes = window.attributes.also { it.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }
}

@Composable
fun rememberLevels(): Levels {
    val context = LocalContext.current
    val levels = remember(context) { Levels(context) }
    LaunchedEffect(levels.label) { if (levels.label != null) { delay(900); levels.label = null } }
    DisposableEffect(levels) { onDispose { levels.restore() } }
    return levels
}

@Composable
fun LevelLabel(levels: Levels, modifier: Modifier) {
    levels.label?.let {
        Text(it, modifier.glass(CircleShape, forceDark = true).padding(horizontal = 16.dp, vertical = 8.dp), color = Color.White)
    }
}
