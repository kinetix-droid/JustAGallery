package com.justagallery.app.ui.theme

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/** Layer one of the theme: how the whole app is coloured. */
enum class ThemeMode { Light, Dark, Oled }

/** Layer two: how floating chrome (pills, nav capsules, editor docks, sheets) is drawn. Never thumbnails or settings. */
enum class SurfaceStyle { Solid, Frosted, Liquid;
    companion object {
        fun of(key: String) = when (key) { "solid" -> Solid; "liquid" -> Liquid; else -> Frosted }
    }
}

/** The two layers together. Provided once by the theme and read by [com.justagallery.app.ui.glass]. */
class GlassConfig(val style: SurfaceStyle, val mode: ThemeMode)

val LocalGlassConfig = staticCompositionLocalOf { GlassConfig(SurfaceStyle.Frosted, ThemeMode.Dark) }

/**
 * True when the person turned system animations off (Settings > Accessibility > Remove animations, or the developer
 * option "Animator duration scale: off"). Our own entrance, page and slide animations then jump straight to the end.
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

private fun animationsOff(context: Context) =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/** Reads the system animation scale and follows it live while the app is open. */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    var reduced by remember { mutableStateOf(animationsOff(context)) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = animationsOff(context) }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return reduced
}
