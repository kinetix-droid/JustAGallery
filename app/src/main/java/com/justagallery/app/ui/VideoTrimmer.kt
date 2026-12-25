@file:OptIn(ExperimentalMaterial3Api::class, androidx.media3.common.util.UnstableApi::class)
@file:Suppress("UnsafeOptInUsageError")

package com.justagallery.app.ui

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.LayoutInflater
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import com.justagallery.app.ui.theme.Sapphire
import kotlin.math.roundToInt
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
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.media3.common.PlaybackParameters
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
private suspend fun cut(context: Context, uri: Uri, startMs: Long, endMs: Long, out: File, mute: Boolean = false,
    speed: Float = 1f, turn: Int = 0): Boolean {
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    try {
        extractor.setDataSource(context, uri, null)
        val formats = (0 until extractor.trackCount).map { it to extractor.getTrackFormat(it) }
        fun mime(f: MediaFormat) = f.getString(MediaFormat.KEY_MIME).orEmpty()
        val video = formats.first { mime(it.second).startsWith("video/") }
        // Phone videos can carry extra data tracks; only picture and sound are copied
        // Speed is changed by rewriting the picture's time stamps; sound cannot follow without re-encoding, so it is dropped
        val silent = mute || speed != 1f
        val wanted = listOf(video) + (if (silent) emptyList() else formats.filter { mime(it.second).startsWith("audio/") })
        val webm = mime(video.second).contains("vnd.on2")
        val writer = MediaMuxer(out.path, if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = writer
        // A track the container cannot hold throws here, so sound is never dropped silently
        val tracks = wanted.associate { (index, format) -> index to writer.addTrack(format) }
        if (!webm) {
            val stored = video.second.let { if (it.containsKey("rotation-degrees")) it.getInteger("rotation-degrees") else 0 }
            writer.setOrientationHint((((rotationOf(context, uri) ?: stored) + turn) % 360 + 360) % 360)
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
                info.set(0, size, ((time - base) / speed).toLong(), if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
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
private suspend fun saveTrim(context: Context, uri: Uri, startMs: Long, endMs: Long, mute: Boolean, speed: Float, turn: Int) {
    val temp = File(context.cacheDir, "trim_${System.currentTimeMillis()}.tmp")
    try {
        val webm = cut(context, uri, startMs, endMs, temp, mute, speed, turn)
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
            val file = File(galleryFolder(Environment.DIRECTORY_MOVIES), name)
            try {
                temp.copyTo(file)
            } catch (e: Throwable) {
                file.delete()
                throw e
            }
            scanIntoGallery(context, file, type)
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
    var mute by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var turn by remember { mutableIntStateOf(0) }
    var tool by remember { mutableStateOf(VideoTool.Trim) }
    // Filters and Adjust shape the preview and Save Frame. A lossless export copies the original pictures untouched.
    var filter by remember { mutableIntStateOf(0) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(0f) }
    var saturation by remember { mutableFloatStateOf(0f) }
    val tuned = filter != 0 || brightness != 0f || contrast != 0f || saturation != 0f
    val tunePaint = remember(filter, brightness, contrast, saturation) {
        android.graphics.Paint().apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(colorMatrixFor(filter) {
                when (it) { Adjustment.Brightness -> brightness; Adjustment.Contrast -> contrast; Adjustment.Saturation -> saturation; else -> 0f }
            }))
        }
    }
    val info by produceState("", media.uri) { value = withContext(Dispatchers.IO) { runCatching { videoInfo(context, uri) }.getOrDefault("") } }
    val webmSource = media.mimeType.contains("webm", ignoreCase = true)
    LaunchedEffect(speed, player) { player.playbackParameters = PlaybackParameters(speed) }
    val writeGate = rememberWriteGate()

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
            val ok = withContext(Dispatchers.IO) { runCatching { saveTrim(context, uri, start, end, mute, speed, turn) }.isSuccess }
            Toast.makeText(context, if (ok) "Saved a copy to Movies/JustAGallery"
                else "This video can't be trimmed", Toast.LENGTH_LONG).show()
            // Stays "saving" while the page fades out, so Save can't be tapped twice
            if (ok) motion.close(onClose) else saving = false
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) save() }
    val changed = duration > 0 && (start > 0 || end < duration || mute || speed != 1f || turn != 0)

    FullScreen(close, motion = motion) {
        MaterialTheme(colorScheme = darkColorScheme(primary = Sapphire, onPrimary = Color.White)) {
            Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
                LightSystemIcons()
                Column(Modifier.fillMaxSize().statusBarsPadding().navBarSafe(),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    ScreenBar("Video Editor", close) {
                        CtaPill("Export", Modifier.padding(start = 8.dp, end = 8.dp).heightIn(min = 48.dp), enabled = changed && !saving, busy = saving) {
                            if (Build.VERSION.SDK_INT < 29) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            else save()
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                        AndroidView({
                            (LayoutInflater.from(it).inflate(R.layout.player_texture, null) as PlayerView)
                        }, Modifier.fillMaxSize().graphicsLayer {
                            // A quarter turn is previewed shrunk to fit; the saved file carries the real rotation
                            rotationZ = turn.toFloat()
                            val fit = if (turn % 180 == 90) minOf(size.width, size.height) / maxOf(size.width, size.height) else 1f
                            scaleX = fit; scaleY = fit
                        }, update = {
                            it.player = player
                            (it.videoSurfaceView as? android.view.TextureView)?.setLayerPaint(if (tuned) tunePaint else null)
                        }, onRelease = { it.player = null })
                        if (failed) Text("Preview is not available for this video")
                        // The source quality, as a smoked chip: black at 0.62 with a hairline rim
                        if (info.isNotEmpty()) Text(info, Modifier.align(Alignment.TopStart).padding(12.dp).clip(CircleShape)
                            .background(Color(0x9E000000)).border(1.dp, Color(0x26FFFFFF), CircleShape)
                            .padding(horizontal = 12.dp, vertical = 9.dp), color = Color.White,
                            style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        // Floating badge: the frame under the playhead, at full size, saved as a JPEG
                        Row(Modifier.align(Alignment.TopEnd).padding(12.dp).glass(CircleShape, forceDark = true)
                            .tactile(enabled = !saving) {
                                val at = player.currentPosition
                                val framePaint = if (tuned) tunePaint else null
                                val quarterTurns = turn
                                writeGate {
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) {
                                            runCatching {
                                                val retriever = MediaMetadataRetriever()
                                                try {
                                                    retriever.setDataSource(context, uri)
                                                    val frame = checkNotNull(retriever.getFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST))
                                                    val tinted = if (framePaint == null) frame else Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
                                                        .also { bmp -> android.graphics.Canvas(bmp).drawBitmap(frame, 0f, 0f, framePaint) }
                                                    // The picture is saved the way the preview shows it, quarter turn included
                                                    val out = if (quarterTurns == 0) tinted else Bitmap.createBitmap(tinted, 0, 0, tinted.width, tinted.height,
                                                        android.graphics.Matrix().apply { postRotate(quarterTurns.toFloat()) }, true)
                                                    saveJpegToGallery(context, out, "Frame")
                                                } finally { runCatching { retriever.release() } }
                                            }.isSuccess
                                        }
                                        Toast.makeText(context, if (ok) "Saved frame to Pictures/JustAGallery" else "Couldn't save the frame",
                                            Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.PhotoCamera, null, Modifier.size(18.dp), tint = Color.White)
                            Text("Save Frame", Modifier.padding(start = 6.dp), color = Color.White,
                                style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                    }
                    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // The open tab's controls. Short windows scroll inside the card instead of pushing the dock away
                        Column(Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.4f).dp)
                            .glass(RoundedCornerShape(24.dp), forceDark = true).verticalScroll(rememberScrollState()).padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            when (tool) {
                                VideoTool.Trim -> {
                                    Text("${clock(start)} – ${clock(end)}  •  ${"%.1f".format((end - start) / 1000f)} s selected",
                                        style = MaterialTheme.typography.titleSmall)
                                    Row(Modifier.fillMaxWidth().padding(top = 10.dp).height(48.dp).clip(RoundedCornerShape(10.dp))
                                        .background(Color.White.copy(alpha = 0.08f))) {
                                        if (frames.isEmpty()) Text("Loading preview…", Modifier.weight(1f).align(Alignment.CenterVertically),
                                            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                                        frames.forEach {
                                            Image(it.asImageBitmap(), null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                                        }
                                    }
                                    RangeSlider(
                                        modifier = Modifier.semantics { contentDescription = "Trim start and end" },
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
                                        colors = SliderDefaults.colors(thumbColor = Sapphire, activeTrackColor = Sapphire),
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
                                    TactileButton(tonal = true, onClick = {
                                        if (playing) player.pause() else {
                                            val at = player.currentPosition
                                            if (at < start || at >= end - 100) player.seekTo(start)
                                            player.play()
                                        }
                                    }, enabled = !saving) {
                                        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null)
                                        Text(if (playing) "Pause" else "Preview clip", Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text("Fast trim with no quality loss. The start may shift slightly earlier, to the nearest keyframe.",
                                        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.62f))
                                }
                                VideoTool.Rotate -> {
                                    TactileButton({ turn = (turn + 90) % 360 }, Modifier.fillMaxWidth(),
                                        enabled = !saving && !webmSource, tonal = true) {
                                        Icon(Icons.Default.RotateRight, null)
                                        Text("Rotate 90°" + if (turn != 0) " (now $turn°)" else "", Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(if (webmSource) "WebM videos can't be rotated without re-encoding." else "Cropping the frame would re-encode the video, so the editor rotates it instead, with no quality loss.",
                                        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.62f))
                                }
                                VideoTool.Filters -> {
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        EditorFilters.forEachIndexed { index, (name, _) ->
                                            ChoicePill(name, filter == index, Modifier.widthIn(min = 76.dp).padding(horizontal = 0.dp)) { filter = index }
                                        }
                                    }
                                    Text("Filters show in the preview and in Save Frame. Exported video keeps its original colours.",
                                        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.62f))
                                }
                                VideoTool.Speed -> {
                                    val speeds = listOf(0.5f, 1.0f, 1.5f, 2.0f)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        speeds.forEach { s -> ChoicePill("${s}x", speed == s, Modifier.weight(1f)) { speed = s } }
                                    }
                                    if (speed != 1f) Text("Speed changes mute the sound, because the video isn't re-encoded.",
                                        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.62f))
                                }
                                VideoTool.Audio -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ChoicePill("Keep audio", !mute, Modifier.weight(1f)) { mute = false }
                                    ChoicePill("Mute audio", mute, Modifier.weight(1f)) { mute = true }
                                }
                                VideoTool.Adjust -> {
                                    VideoSlider("Brightness", brightness) { brightness = it }
                                    VideoSlider("Contrast", contrast) { contrast = it }
                                    VideoSlider("Saturation", saturation) { saturation = it }
                                    TextButton({ brightness = 0f; contrast = 0f; saturation = 0f }, enabled = brightness != 0f || contrast != 0f || saturation != 0f) {
                                        Text("Reset", maxLines = 1)
                                    }
                                    Text("Adjustments show in the preview and in Save Frame. Exported video keeps its original colours.",
                                        style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.62f))
                                }
                            }
                            if (saving) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                        }
                        LiquidGlassSurface(Modifier.fillMaxWidth(), CircleShape, forceDark = true) {
                            Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                VideoTool.entries.forEach { option ->
                                    val on = tool == option
                                    val tint = if (on) Color.White else Color.White.copy(alpha = glassInk)
                                    Column(Modifier.weight(1f).clip(CircleShape).background(if (on) Sapphire else Color.Transparent)
                                        .tactile { tool = option }.heightIn(min = 52.dp).padding(vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Icon(option.icon, null, Modifier.size(20.dp), tint = tint)
                                        Text(option.label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1, softWrap = false,
                                            overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class VideoTool(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Trim("Trim", Icons.Default.ContentCut), Rotate("Rotate", Icons.Default.RotateRight), Filters("Filters", Icons.Default.AutoAwesome),
    Speed("Speed", Icons.Default.Speed), Audio("Audio", Icons.AutoMirrored.Filled.VolumeUp), Adjust("Adjust", Icons.Default.Tune)
}

@Composable
private fun VideoSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(92.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Slider(value, onChange, Modifier.weight(1f).semantics { contentDescription = label; stateDescription = "%+d".format((value * 100).roundToInt()) },
            valueRange = -1f..1f,
            colors = SliderDefaults.colors(thumbColor = Sapphire, activeTrackColor = Sapphire))
        Text("%+d".format((value * 100).roundToInt()), Modifier.width(40.dp), textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** "1080p • 60fps" for the chip, read from the video track; empty when the file doesn't say. */
private fun videoInfo(context: Context, uri: Uri): String {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, uri, null)
        val format = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            .firstOrNull { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") } ?: return ""
        val short = minOf(format.getInteger(MediaFormat.KEY_WIDTH), format.getInteger(MediaFormat.KEY_HEIGHT))
        val resolution = when {
            short >= 2160 -> "4K"; short >= 1440 -> "1440p"; short >= 1080 -> "1080p"
            short >= 720 -> "720p"; short >= 480 -> "480p"; else -> "${short}p"
        }
        val fps = if (!format.containsKey(MediaFormat.KEY_FRAME_RATE)) null
        else runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrNull()
            ?: runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE).roundToInt() }.getOrNull()
        return if (fps != null && fps > 0) "$resolution • ${fps}fps" else resolution
    } finally {
        runCatching { extractor.release() }
    }
}
