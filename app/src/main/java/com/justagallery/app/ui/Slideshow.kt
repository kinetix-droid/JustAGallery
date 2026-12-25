package com.justagallery.app.ui

import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import coil.compose.AsyncImage
import com.justagallery.app.data.Media
import com.justagallery.app.data.Prefs
import kotlinx.coroutines.delay

/** Photos only. Tap anywhere to stop. */
@Composable
fun Slideshow(items: List<Media>, onClose: () -> Unit) {
    if (items.isEmpty()) {
        SideEffect { onClose() }
        return
    }
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(items) {
        while (items.isNotEmpty()) {
            delay(Prefs.seconds * 1000L)
            index = (index + 1) % items.size
        }
    }
    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    FullScreen(close, motion = motion) {
        val view = LocalView.current
        DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
        val currentItem = items.getOrNull(index % items.size) ?: return@FullScreen
        Crossfade(currentItem, Modifier.fillMaxSize().background(Color.Black).clickable(onClickLabel = "Stop slideshow", onClick = close),
            animationSpec = tween(600), label = "slide") {
            AsyncImage(Uri.parse(it.uri), it.name, Modifier.fillMaxSize())
        }
    }
}
