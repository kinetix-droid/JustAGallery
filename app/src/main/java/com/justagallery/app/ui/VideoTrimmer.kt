@file:OptIn(ExperimentalMaterial3Api::class, androidx.media3.common.util.UnstableApi::class)
@file:Suppress("UnsafeOptInUsageError")

package com.justagallery.app.ui

import androidx.compose.ui.text.style.TextAlign
import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.LayoutInflater
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.justagallery.app.R
import com.justagallery.app.data.Media
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MIN_CLIP_MS = 500L

// ---- Engine: copies the compressed samples, so there is no re-encoding and no quality loss ----

/**
 * The first moment a lossless cut can start at or before [ms]. Rounded up to a whole millisecond, so seeking to the
 * result finds this same keyframe again and not the one before it.
 */
private fun keyframeBefore(context: Context, uri: Uri, ms: Long): Long {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(context, uri, null)
        val video = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")
        } ?: return ms
        extractor.selectTrack(video)
        extractor.seekTo(ms * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        (extractor.sampleTime.coerceAtLeast(0) + 999) / 1000
    } catch (e: Exception) {
        ms
    } finally {
        runCatching { extractor.release() }
    }
}

private fun rotationOf(context: Context, uri: Uri): Int? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
    } catch (e: RuntimeException) {
        null // the caller then uses the value stored in the video track
    } finally {
        runCatching { retriever.release() }
    }
}

/** Writes [startMs]..[endMs] of [uri] into [out]. Returns true when the container is WebM. */
@SuppressLint("WrongConstant") // extractor sample flags are translated to muxer flags below
private suspend fun cut(context: Context, uri: Uri, startMs: Long, endMs: Long, out: File): Boolean {
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    try {
        extractor.setDataSource(context, uri, null)
        val formats = (0 until extractor.trackCount).map { it to extractor.getTrackFormat(it) }
        fun mime(f: MediaFormat) = f.getString(MediaFormat.KEY_MIME).orEmpty()
        val video = formats.first { mime(it.second).startsWith("video/") }
        // Phone videos can carry extra data tracks; only picture and sound are copied
        val wanted = listOf(video) + formats.filter { mime(it.second).startsWith("audio/") }
        val webm = mime(video.second).contains("vnd.on2")
        val writer = MediaMuxer(out.path, if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = writer
        // A track the container cannot hold throws here, so sound is never dropped silently
        val tracks = wanted.associate { (index, format) -> index to writer.addTrack(format) }
        if (!webm) {
            val stored = video.second.let { if (it.containsKey("rotation-degrees")) it.getInteger("rotation-degrees") else 0 }
            writer.setOrientationHint(((rotationOf(context, uri) ?: stored) % 360 + 360) % 360)
        }
        var capacity = 8 * 1024 * 1024
        wanted.forEach { (_, f) ->
            if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
                capacity = maxOf(capacity, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
        }
        val buffer = ByteBuffer.allocateDirect(capacity)
        val info = MediaCodec.BufferInfo()

        extractor.selectTrack(video.first)
        extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val base = extractor.sampleTime.coerceAtLeast(0)
        wanted.drop(1).forEach { extractor.selectTrack(it.first) }
        extractor.seekTo(base, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        writer.start()
        val open = tracks.keys.toMutableSet()
        while (open.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val index = extractor.sampleTrackIndex
            if (index < 0) break
            val time = extractor.sampleTime
            if (time > endMs * 1000) {
                open.remove(index)
                extractor.unselectTrack(index)
                continue
            }
            if (time >= base) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val key = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, size, time - base, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                writer.writeSampleData(tracks.getValue(index), buffer, info)
            }
            extractor.advance()
        }
        writer.stop()
        return webm
    } finally {
        runCatching { muxer?.release() }
        extractor.release()
    }
}

/** Trims into a temporary file first, then publishes it to Movies/JustAGallery. */
@Suppress("DEPRECATION")
private suspend fun saveTrim(context: Context, uri: Uri, startMs: Long, endMs: Long) {
    val temp = File(context.cacheDir, "trim_${System.currentTimeMillis()}.tmp")
    try {
        val webm = cut(context, uri, startMs, endMs, temp)
        val name = "Trimmed_${System.currentTimeMillis()}.${if (webm) "webm" else "mp4"}"
        val type = if (webm) "video/webm" else "video/mp4"
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put("_display_name", name)
                put("mime_type", type)
                put("relative_path", "Movies/JustAGallery")
                put("is_pending", 1)
            }
            val target = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
            try {
                checkNotNull(resolver.openOutputStream(target)).use { out -> temp.inputStream().use { it.copyTo(out) } }
                resolver.update(target, ContentValues().apply { put("is_pending", 0) }, null, null)
            } catch (e: Throwable) {
                resolver.delete(target, null, null)
                throw e
            }
        } else {
            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "JustAGallery")
                .apply { mkdirs() }
            val file = File(folder, name)
            try {
                temp.copyTo(file)
            } catch (e: Throwable) {
                file.delete()
                throw e
            }
            MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf(type), null)
        }
    } finally {
        temp.delete()
    }
}

private fun filmstrip(context: Context, uri: Uri, durationMs: Long, onFrame: (Bitmap) -> Unit) {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        (0 until 8).forEach { i ->
            retriever.getFrameAtTime(durationMs * 1000 * i / 8, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let {
                val scale = 160f / maxOf(it.width, it.height)
                onFrame(Bitmap.createScaledBitmap(it, (it.width * scale).toInt().coerceAtLeast(1),
                    (it.height * scale).toInt().coerceAtLeast(1), true))
            }
        }
    } catch (e: Exception) {
        // the strip just stays partly empty; trimming still works
    } finally {
        runCatching { retriever.release() }
    }
}

// ---- Screen ----

@Composable
fun TrimScreen(media: Media, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uri = remember(media.uri) { Uri.parse(media.uri) }
    val player = remember(media.uri) {
        ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true)).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
        }
    }
    var duration by remember { mutableLongStateOf(media.duration) }
    var start by remember { mutableLongStateOf(0L) }
    var end by remember { mutableLongStateOf(media.duration) }
    var playing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) {
                val real = player.duration
                if (real > 0 && real != duration) {
                    // The library's length can be missing or rounded; an untouched end handle follows the real one
                    if (end >= duration) end = real
                    duration = real
                }
            }
            override fun onPlayerError(error: PlaybackException) { failed = true }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    LaunchedEffect(playing) {
        while (playing) {
            if (player.currentPosition >= end) { player.pause(); player.seekTo(start) }
            delay(40)
        }
    }
    val frames by produceState(emptyList<Bitmap>(), media.uri) {
        withContext(Dispatchers.IO) { filmstrip(context, uri, media.duration) { value = value + it } }
    }

    val motion = rememberPageMotion()
    val close = { if (!saving) motion.close(onClose) }
    fun save() {
        if (saving) return
        saving = true
        player.pause()
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { saveTrim(context, uri, start, end) }.isSuccess }
            Toast.makeText(context, if (ok) "Saved a copy to Movies/JustAGallery"
                else "This video can't be trimmed", Toast.LENGTH_LONG).show()
            // Stays "saving" while the page fades out, so Save can't be tapped twice
            if (ok) motion.close(onClose) else saving = false
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) save() }
    val changed = duration > 0 && (start > 0 || end < duration)

    FullScreen(close, motion = motion) {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
                LightSystemIcons()
                Column(Modifier.fillMaxSize().statusBarsPadding()
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                    .navBarSafe(),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    ScreenBar("Trim video", close) {
                        TactileButton({
                            if (Build.VERSION.SDK_INT < 29) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            else save()
                        }, Modifier.padding(end = 8.dp), enabled = changed && !saving) { Text(if (saving) "Saving…" else "Save copy", maxLines = 1) }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                        AndroidView({
                            (LayoutInflater.from(it).inflate(R.layout.player_texture, null) as PlayerView)
                        }, Modifier.fillMaxSize(), update = { it.player = player }, onRelease = { it.player = null })
                        if (failed) Text("Preview is not available for this video")
                    }
                    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp)
                        // Short windows scroll inside the card instead of pushing it under the navigation bar
                        .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.6f).dp)
                        .liquidGlassSurface(RoundedCornerShape(24.dp)).verticalScroll(rememberScrollState()).padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${clock(start)} – ${clock(end)}  •  ${"%.1f".format((end - start) / 1000f)} s selected",
                            style = MaterialTheme.typography.titleSmall)
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp).height(48.dp).clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.08f))) {
                            if (frames.isEmpty()) Text("Loading preview…", Modifier.weight(1f).align(Alignment.CenterVertically),
                                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                            frames.forEach {
                                Image(it.asImageBitmap(), null, Modifier.weight(1f).fillMaxHeight(),
                                    contentScale = ContentScale.Crop)
                            }
                        }
                        RangeSlider(
                            value = start.toFloat()..end.toFloat(),
                            onValueChange = { range ->
                                val from = range.start.toLong()
                                val to = range.endInclusive.toLong()
                                if (to - from >= MIN_CLIP_MS) {
                                    player.pause()
                                    if (from != start) player.seekTo(from) else if (to != end) player.seekTo(to)
                                    start = from
                                    end = to
                                }
                            },
                            valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                            enabled = !saving && duration > MIN_CLIP_MS,
                            // A lossless cut must start on a keyframe: move the handle there so the preview is truthful
                            onValueChangeFinished = {
                                val asked = start
                                if (asked > 0) scope.launch {
                                    val key = withContext(Dispatchers.IO) {
                                        runCatching { keyframeBefore(context, uri, asked) }.getOrNull()
                                    }
                                    if (key != null && start == asked && key != asked) {
                                        start = key
                                        player.seekTo(key)
                                    }
                                }
                            })
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TactileButton(tonal = true, onClick = {
                                if (playing) player.pause() else {
                                    val at = player.currentPosition
                                    if (at < start || at >= end - 100) player.seekTo(start)
                                    player.play()
                                }
                            }, enabled = !saving) {
                                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null)
                                Text(if (playing) "Pause" else "Preview clip", Modifier.padding(start = 8.dp))
                            }
                        }
                        Text("No re-encoding: the start snaps to the nearest earlier keyframe.",
                            Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.62f))
                        if (saving) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                }
            }
        }
    }
}
