package com.justagallery.app.ui

import com.justagallery.app.data.Prefs
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Stable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

private val PorcelainRim = Color(0xFFD8DDE8)

/**
 * Two looks. Frost (default): a crisp, near-solid surface with a hairline and a soft shadow. Liquid: translucent
 * luminous glass with a bright top rim and a faint inner ring.
 */
private fun Modifier.acrylic(shape: Shape, dark: Boolean): Modifier = if (Prefs.glassStyle == "liquid") {
    clip(shape)
        .background(if (dark) Color(0xC714171F) else Color(0xD1FFFFFF))
        .background(Brush.verticalGradient(0f to Color.White.copy(alpha = if (dark) 0.14f else 0.5f), 0.4f to Color.Transparent))
        .border(2.5.dp, Color.White.copy(alpha = if (dark) 0.05f else 0.3f), shape)
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) 0.6f else 0.9f),
            if (dark) Color.White.copy(alpha = 0.08f) else PorcelainRim)), shape)
} else {
    shadow(8.dp, shape, clip = false).clip(shape)
        .background(if (dark) Color(0xF0161922) else Color(0xF5FFFFFF))
        .background(Brush.verticalGradient(0f to Color.White.copy(alpha = if (dark) 0.05f else 0.4f), 0.25f to Color.Transparent))
        .border(1.dp, if (dark) Color.White.copy(alpha = 0.12f) else PorcelainRim, shape)
}

/** A floating surface in the theme's glass; [forceDark] for controls drawn over photos and video. */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier, shape: Shape, forceDark: Boolean = false, content: @Composable BoxScope.() -> Unit
) = Box(modifier.glass(shape, forceDark), content = content)

@Composable
fun Modifier.glass(shape: Shape, forceDark: Boolean = false): Modifier =
    acrylic(shape, forceDark || MaterialTheme.colorScheme.background.luminance() <= 0.5f)

/** Editor glass is always dark, so it never tints how the photo's colours are judged. */
fun Modifier.liquidGlassSurface(shape: Shape): Modifier = acrylic(shape, dark = true)

fun Modifier.liquidGlassPill(): Modifier = liquidGlassSurface(CircleShape)

@Composable
fun LiquidGlassPanel(shape: Shape, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.liquidGlassSurface(shape), content = content)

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
 * Horizontal motion blur plus a slight stretch. Put it before the scrolling modifier. It only reads the speed in
 * the layer phase, so nothing recomposes. Below Android 12 there is no blur, only the stretch.
 */
fun Modifier.scrollVelocityMotionBlur(state: MotionBlurState): Modifier = nestedScroll(state.connection)
    .graphicsLayer {
        val a = state.amount.value
        scaleX = 1f + 0.04f * a
        // Both radii must be above zero, otherwise there is no valid blur effect
        renderEffect = if (Build.VERSION.SDK_INT >= 31 && a > 0.02f)
            BlurEffect(a * 7.dp.toPx(), 0.1f, TileMode.Decal) else null
    }
