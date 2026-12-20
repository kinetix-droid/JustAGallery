package com.justagallery.app.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf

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
