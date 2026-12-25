package com.justagallery.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay

private class Layer(
    val content: @Composable () -> Unit, val back: () -> Unit, val transparent: Boolean, val motion: PageMotion
)

private val LocalLayers = staticCompositionLocalOf<SnapshotStateList<Layer>> { error("LayerHost is missing") }

/**
 * A full-screen page drawn inside the activity's own window. A Dialog is a second window that does not get the
 * status and navigation bar insets reliably, which pushed bottom buttons off the screen. The newest page is on top.
 * [motion] fades the page in; screens close through [PageMotion.close] so it also fades out.
 */
@Composable
fun FullScreen(
    onBack: () -> Unit, transparent: Boolean = false, motion: PageMotion = rememberPageMotion(),
    content: @Composable () -> Unit
) {
    val layers = LocalLayers.current
    val latestContent by rememberUpdatedState(content)
    val latestBack by rememberUpdatedState(onBack)
    val body: @Composable () -> Unit = { latestContent() }
    val layer = remember { Layer(body, { latestBack() }, transparent, motion) }
    DisposableEffect(layer) {
        layers.add(layer)
        onDispose { layers.remove(layer) }
    }
}

/** Wraps the whole app: the screens, then any full-screen pages, then the toast pill. */
@Composable
fun LayerHost(content: @Composable () -> Unit) {
    val layers = remember { mutableStateListOf<Layer>() }
    val focus = LocalFocusManager.current
    CompositionLocalProvider(LocalLayers provides layers) {
        Box(Modifier.fillMaxSize()) {
            content()
            layers.forEach { layer ->
                key(layer) {
                    BackHandler(onBack = layer.back)
                    LaunchedEffect(Unit) { focus.clearFocus() } // closes the keyboard of the page underneath
                    // Surface also stops touches from reaching anything below
                    Surface(Modifier.fillMaxSize().pageMotion(layer.motion, scaled = !layer.transparent),
                        color = if (layer.transparent) Color.Transparent else MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground) { layer.content() }
                }
            }
            PillHost(Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** A short Liquid Glass message, for example "Added to Favorites". */
object Pill {
    /** [action] and [onAction] add a button, such as Undo, and keep the message up a little longer. */
    internal class Message(val text: String, val action: String? = null, val onAction: (() -> Unit)? = null) // a new object each time, so a repeat restarts the timer
    internal var message by mutableStateOf<Message?>(null)
    fun show(text: String) { message = Message(text) }
    fun show(text: String, action: String, onAction: () -> Unit) { message = Message(text, action, onAction) }
}

@Composable
private fun PillHost(modifier: Modifier) {
    val message = Pill.message ?: return
    LaunchedEffect(message) { delay(if (message.action != null) 4500 else 1600); Pill.message = null }
    // High enough to clear the viewer's action dock and video controls
    // Rises and fades in
    val enter = remember(message) { Animatable(0f) }
    LaunchedEffect(message) { enter.animateTo(1f, silk()) }
    LiquidGlassSurface(modifier.navBarSafe().padding(bottom = 160.dp).graphicsLayer {
        alpha = enter.value.coerceIn(0f, 1f)
        translationY = (1f - enter.value) * 16.dp.toPx()
    }.semantics { liveRegion = LiveRegionMode.Polite }, CircleShape) { // TalkBack reads the message when it appears
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(message.text, Modifier.widthIn(max = 280.dp).padding(start = 20.dp, end = if (message.action != null) 4.dp else 20.dp, top = 12.dp, bottom = 12.dp),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (message.action != null) TextButton({ Pill.message = null; message.onAction?.invoke() },
                Modifier.padding(end = 6.dp).heightIn(min = 48.dp)) {
                Text(message.action, style = MaterialTheme.typography.labelLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
        }
    }
}
