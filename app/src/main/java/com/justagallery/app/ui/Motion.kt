package com.justagallery.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.justagallery.app.ui.theme.LocalReducedMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The one curve for pages, tabs and fades. */
internal fun <T> silk() = tween<T>(durationMillis = 220, easing = FastOutSlowInEasing)

/** The open and close animation of one full-screen page. Call [close] instead of removing the page directly. */
@Stable
class PageMotion internal constructor(private val scope: CoroutineScope, internal val reduced: Boolean = false) {
    internal val progress = Animatable(0f)
    internal var closing = false
        private set

    internal suspend fun open() {
        if (closing) return
        if (reduced) progress.snapTo(1f) else progress.animateTo(1f, silk())
    }

    /** Fades the page out, then runs [then], which must remove it. Repeated calls are ignored. */
    fun close(then: () -> Unit) {
        if (closing) return
        closing = true
        scope.launch {
            if (reduced) progress.snapTo(0f) else progress.animateTo(0f, silk())
            then()
        }
    }
}

@Composable
internal fun rememberPageMotion(): PageMotion {
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    return remember(reduced) { PageMotion(scope, reduced) }
}

/** Fade, plus (when [scaled]) a 96% to 100% settle from the centre. A closing page ignores touches. */
@Composable
internal fun Modifier.pageMotion(motion: PageMotion, scaled: Boolean = true): Modifier {
    LaunchedEffect(motion) { motion.open() }
    return graphicsLayer {
        val v = motion.progress.value.coerceIn(0f, 1f)
        alpha = v
        if (scaled && !motion.reduced) {
            val s = 0.96f + 0.04f * v
            scaleX = s
            scaleY = s
        }
    }.pointerInput(motion) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (motion.closing) event.changes.forEach { it.consume() }
            }
        }
    }
}

/** A hidden but still mounted page takes no taps and is not read out. */
internal fun Modifier.ignoreTouches(ignore: Boolean): Modifier = if (!ignore) this else clearAndSetSemantics {}
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
