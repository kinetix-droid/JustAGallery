@file:OptIn(androidx.media3.common.util.UnstableApi::class)
@file:Suppress("UnsafeOptInUsageError")

package com.justagallery.app.ui

import android.net.Uri
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.justagallery.app.R
import com.justagallery.app.data.Media
import com.justagallery.app.data.Thumb
import me.saket.telephoto.zoomable.coil.ZoomableAsyncImage
import com.justagallery.app.ui.theme.Cobalt
import com.justagallery.app.ui.theme.Danger

/** Looks at deleted items before deciding: swipe between them, then restore or delete for good. */
@Composable
fun BinViewer(items: List<Media>, start: Int, bin: Bin, onClose: () -> Unit) {
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val pager = rememberPagerState(start.coerceIn(items.indices)) { items.size }
    val current = items[pager.currentPage.coerceIn(items.indices)]
    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    BackHandler(onBack = close)
    Column(Modifier.fillMaxSize().pageMotion(motion).pointerInput(Unit) {}.background(Color.Black).statusBarsPadding().navBarSafe()) {
        ScreenBar(current.name, close, tint = Color.White)
        HorizontalPager(pager, Modifier.weight(1f), key = { items[it].uri }) { page ->
            val m = items[page]
            when {
                !m.isVideo -> ZoomableAsyncImage(binUri(m), m.name, Modifier.fillMaxSize())
                page == pager.settledPage -> SimpleVideo(binUri(m))
                else -> AsyncImage(Thumb(m), null, Modifier.fillMaxSize())
            }
        }
        // Solid pills on the black canvas: always readable, whatever the photo
        BinPillRow("Restore", { bin.restore(listOf(current)) }, { bin.delete(listOf(current)) }, Modifier.padding(16.dp))
    }
}

/** Trashed items are read from their file when it can be reached, because the system address may refuse to open. */
private fun binUri(m: Media): Uri =
    m.path.takeIf { it.isNotEmpty() }?.let { java.io.File(it) }?.takeIf { it.isFile && it.canRead() }?.let { Uri.fromFile(it) }
        ?: Uri.parse(m.uri)

/** A plain player with the standard controls, for the Bin and the Vault. */
@Composable
fun SimpleVideo(uri: Uri) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true)).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    AndroidView({
        (LayoutInflater.from(it).inflate(R.layout.player_texture, null) as PlayerView).apply { useController = true }
    }, Modifier.fillMaxSize(), update = { it.player = player }, onRelease = { it.player = null })
}
