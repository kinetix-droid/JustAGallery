@file:android.annotation.SuppressLint("NewApi")

package com.justagallery.app.ui

import android.os.Build
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.justagallery.app.ui.theme.LocalGlassConfig
import com.justagallery.app.ui.theme.SurfaceStyle
import com.justagallery.app.ui.theme.ThemeMode
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------------------------
// v2.2 surfaces. Two independent layers: Theme Mode (Light / Dark / OLED) and Surface Style (Solid / Frosted /
// Liquid). The style touches ONLY floating chrome: pills, bottom nav capsules, editor docks and sheets. Thumbnails
// and settings screens always use plain cards.
//
// The glass is plain Compose: a tint, a hairline or specular border, nothing else. It never captures, mirrors,
// scales or refracts what is behind or inside it, so text and icons can never render upside down or zoomed.
// Everything is computed once per (style, theme) and remembered, so scrolling lists allocate nothing.
// ---------------------------------------------------------------------------------------------------------------

@Immutable
private class GlassLook(val fill: Color, val sheen: Brush?, val border: Brush, val elevationDp: Int, val blurDp: Int)

private val LiquidSheen = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.10f), 0.5f to Color.Transparent)
private val LiquidBorderLight = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.90f), Color.Black.copy(alpha = 0.10f)))
private val LiquidBorderDark = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.32f), Color.White.copy(alpha = 0.05f)))

/**
 * [strong] is for surfaces that carry a lot of text (dialogs, PIN pad): they stay more opaque. No tint is ever
 * below 0.68, so an icon never sits on a see-through background.
 */
private fun lookOf(style: SurfaceStyle, dark: Boolean, oled: Boolean, forced: Boolean, strong: Boolean): GlassLook = when (style) {
    SurfaceStyle.Solid -> GlassLook(
        fill = if (!dark) Color(0xFFF1F4F9) else if (oled) Color(0xFF101216) else Color(0xFF1C2028), sheen = null,
        border = SolidColor(if (!dark) Color(0xFFDDE3EA) else if (oled) Color(0xFF262A34) else Color(0xFF2E3440)),
        elevationDp = 6, blurDp = 0)
    SurfaceStyle.Frosted -> GlassLook(
        fill = (if (!dark) Color.White else Color(0xFF14171D)).copy(alpha = if (strong) 0.92f else if (!dark) 0.78f else 0.74f),
        sheen = null,
        border = SolidColor(if (!dark) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = if (forced) 0.18f else 0.14f)),
        elevationDp = 0, blurDp = 22)
    SurfaceStyle.Liquid -> GlassLook(
        fill = (if (!dark) Color.White else Color(0xFF12151B)).copy(alpha = if (strong) 0.86f else 0.68f),
        sheen = LiquidSheen, border = if (!dark) LiquidBorderLight else LiquidBorderDark,
        elevationDp = 0, blurDp = 16)
}

private fun Modifier.drawGlass(shape: Shape, look: GlassLook): Modifier =
    shadow(look.elevationDp.dp, shape, clip = false).clip(shape).background(look.fill)
        .then(if (look.sheen != null) Modifier.background(look.sheen) else Modifier)
        .border(1.dp, look.border, shape)

@Composable
private fun rememberLook(forceDark: Boolean, strong: Boolean): GlassLook {
    val config = LocalGlassConfig.current
    val dark = forceDark || MaterialTheme.colorScheme.background.luminance() <= 0.5f
    val oled = dark && config.mode == ThemeMode.Oled
    return remember(config.style, dark, oled, forceDark, strong) { lookOf(config.style, dark, oled, forceDark, strong) }
}

/** A floating surface in the chosen Surface Style; [forceDark] for chrome drawn over photos, video and the editors. */
@Composable
fun Modifier.glass(shape: Shape, forceDark: Boolean = false, strong: Boolean = false): Modifier =
    drawGlass(shape, rememberLook(forceDark, strong))

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier, shape: Shape, forceDark: Boolean = false, content: @Composable BoxScope.() -> Unit
) {
    val ink = if (forceDark) Color.White else MaterialTheme.colorScheme.onSurface
    Box(modifier.glass(shape, forceDark)) {
        CompositionLocalProvider(LocalContentColor provides ink) { content() }
    }
}

/** Viewer and editor chrome sits on a black canvas in every theme, so it always wears the dark variant. */
@Composable
fun Modifier.liquidGlassSurface(shape: Shape): Modifier = glass(shape, forceDark = true)

@Composable
fun Modifier.liquidGlassPill(): Modifier = glass(androidx.compose.foundation.shape.CircleShape, forceDark = true)

@Composable
fun LiquidGlassPanel(shape: Shape, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.glass(shape, forceDark = true)) {
        CompositionLocalProvider(LocalContentColor provides Color.White) { content() }
    }

/** A plain card: the theme's card colour with a 1.dp border. Settings, albums and every list surface use this. */
@Composable
fun Modifier.cardSurface(shape: Shape): Modifier =
    clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)

/**
 * The one overflow menu. It opens flush under the trailing button (no sideways offset), with 16.dp corners and a
 * 1.dp border in the theme's hairline colour (#272B36 Dark, #1F222A OLED, #E5E7EB Light).
 */
@Composable
fun AppDropdownMenu(
    expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 4.dp), content: @Composable ColumnScope.() -> Unit
) = DropdownMenu(expanded, onDismissRequest, modifier, offset,
    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    tonalElevation = 0.dp, shadowElevation = 8.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), content = content)

/** Clickable that dips to 98% while held. */
@Composable
fun Modifier.pressable(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) 0.98f else 1f,
        tween(120, easing = FastOutSlowInEasing), label = "press")
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable(source, LocalIndication.current, enabled = enabled, onClick = onClick)
}

/** How fast a strip is moving, 0 (still) to 1 (hard flick). It springs back to 0 when movement stops. */
@Stable
class MotionBlurState(
    private val scope: CoroutineScope, private val fullSpeedPx: Float
) {
    internal val amount = Animatable(0f)
    private var job: Job? = null

    /** Feed the distance moved since the last event. Slow movement stays perfectly sharp. */
    fun push(deltaPx: Float) {
        val target = ((abs(deltaPx) / fullSpeedPx - 0.15f) / 0.85f).coerceIn(0f, 1f)
        if (target == 0f && amount.value < 0.01f) return // nothing to do while the strip is calm: no work per frame
        job?.cancel()
        job = scope.launch {
            amount.snapTo(max(amount.value * 0.7f, target))
            amount.animateTo(0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow))
        }
    }

    internal val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            push(consumed.x)
            return Offset.Zero
        }
    }
}

@Composable
fun rememberMotionBlurState(): MotionBlurState {
    val scope = rememberCoroutineScope()
    val fullSpeed = with(LocalDensity.current) { 28.dp.toPx() }
    return remember(scope, fullSpeed) { MotionBlurState(scope, fullSpeed) }
}

/**
 * A slight horizontal stretch while a strip moves fast. It only reads the speed in the layer phase, so nothing
 * recomposes, and it creates no effect objects per frame. Put it before the scrolling modifier.
 */
fun Modifier.scrollVelocityMotionBlur(state: MotionBlurState): Modifier = nestedScroll(state.connection)
    .graphicsLayer { scaleX = 1f + 0.04f * state.amount.value }

@RequiresApi(31)
private fun blurBehind(window: android.view.Window, radiusPx: Int) {
    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
    val attributes = window.attributes
    attributes.blurBehindRadius = radiusPx
    window.attributes = attributes
}

/**
 * Dialogs and sheets are their own windows. With Frosted (22 dp) or Liquid (16 dp) on Android 12+, the system blurs
 * what is behind the window: a real blur that bends nothing. Solid, and Android 10 to 11, stay unblurred.
 */
@Composable
internal fun GlassWindowBlur() {
    val style = LocalGlassConfig.current.style
    if (style == SurfaceStyle.Solid || Build.VERSION.SDK_INT < 31) return
    val view = LocalView.current
    val radius = with(LocalDensity.current) { (if (style == SurfaceStyle.Frosted) 22.dp else 16.dp).roundToPx() }
    SideEffect {
        val window = (view as? DialogWindowProvider)?.window ?: (view.parent as? DialogWindowProvider)?.window
        if (window != null) blurBehind(window, radius)
    }
}
