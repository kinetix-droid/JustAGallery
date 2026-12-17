package com.justagallery.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = LightPrimary, onPrimary = Color.White,
    primaryContainer = LightPrimaryContainer, onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary, onSecondary = Color.White,
    secondaryContainer = LightSecondaryContainer, onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = Color(0xFFB3302F), onTertiary = Color.White,
    tertiaryContainer = LightTertiaryContainer, onTertiaryContainer = LightOnTertiaryContainer,
    error = Color(0xFFC62828), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = LightBackground, onBackground = LightOnBackground,
    surface = LightBackground, onSurface = LightOnBackground,
    surfaceVariant = LightSurfaceVariant, onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline, outlineVariant = LightOutlineVariant,
    surfaceContainerLowest = LightContainerLowest, surfaceContainerLow = LightContainerLow,
    surfaceContainer = LightContainer, surfaceContainerHigh = LightContainerHigh,
    surfaceContainerHighest = LightContainerHighest
)

private val DarkColors = darkColorScheme(
    primary = DarkPrimary, onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer, onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary, onSecondary = Color(0xFF003738),
    secondaryContainer = DarkSecondaryContainer, onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = Color(0xFFFFB3B0), onTertiary = Color(0xFF68000F),
    tertiaryContainer = DarkTertiaryContainer, onTertiaryContainer = DarkOnTertiaryContainer,
    error = Color(0xFFFF8A80), onError = Color(0xFF4A0004),
    errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFFFDAD6),
    background = DarkBackground, onBackground = DarkOnBackground,
    surface = DarkBackground, onSurface = DarkOnBackground,
    surfaceVariant = DarkSurfaceVariant, onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline, outlineVariant = DarkOutlineVariant,
    surfaceContainerLowest = DarkContainerLowest, surfaceContainerLow = DarkContainerLow,
    surfaceContainer = DarkContainer, surfaceContainerHigh = DarkContainerHigh,
    surfaceContainerHighest = DarkContainerHighest
)

@Composable
fun JustAGalleryTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    oled: Boolean = false,
    content: @Composable () -> Unit
) {
    val neutral = if (darkTheme) DarkColors else LightColors
    // Material You lends its accents only; canvas and cards stay Obsidian or Daylight
    val base = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        val d = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        neutral.copy(
            primary = d.primary, onPrimary = d.onPrimary,
            primaryContainer = d.primaryContainer, onPrimaryContainer = d.onPrimaryContainer,
            secondary = d.secondary, onSecondary = d.onSecondary,
            secondaryContainer = d.secondaryContainer, onSecondaryContainer = d.onSecondaryContainer,
            tertiary = d.tertiary, onTertiary = d.onTertiary, surfaceTint = d.primary)
    } else neutral
    val colorScheme = if (darkTheme && oled) base.pureBlack() else base
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        val window = (view.context as Activity).window
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
    }
    MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}

private fun ColorScheme.pureBlack() = copy(
    background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0A), surfaceContainer = Color(0xFF111111),
    surfaceContainerHigh = Color(0xFF1A1A1A), outlineVariant = Color(0xFF2A2A2A), surfaceContainerHighest = Color(0xFF242424)
)
