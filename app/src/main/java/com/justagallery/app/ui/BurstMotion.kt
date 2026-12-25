@file:OptIn(androidx.media3.common.util.UnstableApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("UnsafeOptInUsageError")
@file:android.annotation.SuppressLint("NewApi")

package com.justagallery.app.ui

import android.content.Context
import android.net.Uri
import android.view.LayoutInflater
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.justagallery.app.R
import com.justagallery.app.data.Media
import com.justagallery.app.data.Prefs
import com.justagallery.app.data.originalUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

// ------------------------------------------------------------------------------------------------------------------
// Burst shots
// ------------------------------------------------------------------------------------------------------------------

/** Frames of one burst, oldest first. [id] is stable enough to remember the user's best-shot pick. */
class BurstGroup(val id: String, val items: List<Media>) {
    /** The frame shown on the grid: the user's pick, else the camera's cover frame, else the middle one. */
    fun cover(): Media =
        items.firstOrNull { it.uri == Prefs.burstBest[id] }
            ?: items.firstOrNull { it.name.contains("COVER", ignoreCase = true) }
            ?: items[items.size / 2]
}

class BurstIndex(val groups: List<BurstGroup>, private val byMember: Map<String, BurstGroup>) {
    fun groupOf(uri: String): BurstGroup? = byMember[uri]

    /** One tile per burst, placed where its first frame was found. */
    fun collapse(list: List<Media>): List<Media> {
        if (groups.isEmpty()) return list
        val present = HashSet<String>(list.size)
        list.forEach { present.add(it.uri) }
        val emitted = HashSet<String>()
        val out = ArrayList<Media>(list.size)
        for (m in list) {
            val g = byMember[m.uri]
            if (g == null) { out.add(m); continue }
            if (!emitted.add(g.id)) continue
            val cover = g.cover()
            out.add(if (cover.uri in present) cover else m)
        }
        return out
    }

    companion object { val None = BurstIndex(emptyList(), emptyMap()) }
}

private val burstName = Regex("(?i)burst(\\d+)")

/** Pixel names carry the burst's start time (a long number); other phones number the frames after a shared prefix. */
private fun burstKey(name: String): String? {
    val m = burstName.find(name) ?: return null
    val digits = m.groupValues[1]
    return if (digits.length >= 12) digits else name.substring(0, m.range.first).lowercase()
}

/** Finds bursts by name (Pixel, Xiaomi, Huawei) and as 4 or more same-size photos taken less than 0.4 s apart. */
fun detectBursts(items: List<Media>): BurstIndex {
    val stills = items.filter {
        !it.isVideo && it.mimeType != "image/gif" && !it.bucketName.contains("screenshot", true) && !it.name.contains("screenshot", true)
    }
    val groups = ArrayList<BurstGroup>()
    val used = HashSet<String>()
    stills.filter { burstKey(it.name) != null }.groupBy { burstKey(it.name) + "|" + it.bucketId }.forEach { (key, list) ->
        if (list.size >= 3) {
            groups.add(BurstGroup("n:$key", list.sortedBy { it.dateTaken }))
            list.forEach { used.add(it.uri) }
        }
    }
    val rest = stills.filter { it.uri !in used && it.dateTaken > 0 }.sortedWith(compareBy({ it.bucketId }, { it.dateTaken }))
    var sequence = ArrayList<Media>()
    fun flush() {
        if (sequence.size >= 4) groups.add(BurstGroup("t:" + sequence[0].uri, sequence.toList()))
        sequence = ArrayList()
    }
    for (m in rest) {
        val last = sequence.lastOrNull()
        if (last != null && last.bucketId == m.bucketId && m.dateTaken - last.dateTaken in 0L..400L &&
            last.width == m.width && last.height == m.height) sequence.add(m)
        else { flush(); sequence.add(m) }
    }
    flush()
    val byMember = HashMap<String, BurstGroup>()
    groups.forEach { g -> g.items.forEach { byMember[it.uri] = g } }
    return BurstIndex(groups, byMember)
}

/** All frames of a burst, with a Best Shot picker: tap a star to choose, or let the app pick the sharpest. */
@Composable
internal fun BurstScreen(group: BurstGroup, onOpen: (Int) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    var working by remember { mutableStateOf(false) }
    val best = group.cover().uri
    FullScreen(close, motion = motion) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { ScreenBar("Burst • ${group.items.size}", close, Modifier.statusBarsPadding()) }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Text("Tap a frame to open it. Tap the star to make it the Best Shot shown on your grid.",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton({
                    if (!working) {
                        working = true
                        scope.launch {
                            val scores = withContext(Dispatchers.Default) { group.items.map { it to (sharpness(context, it.uri) ?: -1f) } }
                            val pick = scores.maxByOrNull { it.second }?.takeIf { it.second >= 0f }
                            working = false
                            if (pick != null) { Prefs.chooseBurstBest(group.id, pick.first.uri); Pill.show("Best Shot picked: the sharpest frame") }
                            else Pill.show("Could not read these frames")
                        }
                    }
                }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), enabled = !working) {
                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp))
                    Text(if (working) "Comparing frames…" else "Pick the sharpest for me", Modifier.padding(start = 8.dp))
                }
                LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(group.items, key = { _, m -> m.uri }) { index, m ->
                        val isBest = m.uri == best
                        Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { onOpen(index) }) {
                            AsyncImage(Uri.parse(m.uri), m.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            // 48 dp touch target around the 32 dp round button
                            Box(Modifier.align(Alignment.TopEnd).size(48.dp)
                                .clickable { Prefs.chooseBurstBest(group.id, m.uri) }.padding(8.dp).clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f)), Alignment.Center) {
                                Icon(if (isBest) Icons.Default.Star else Icons.Outlined.StarBorder,
                                    if (isBest) "Best Shot" else "Make Best Shot", Modifier.size(20.dp),
                                    tint = if (isBest) Color(0xFFFFD54F) else Color.White)
                            }
                            if (isBest) Text("Best Shot", Modifier.align(Alignment.BottomStart).padding(6.dp)
                                .clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 2.dp),
                                color = Color.White, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Motion Photos (Pixel and Samsung): a JPEG with a short MP4 stored after the picture
// ------------------------------------------------------------------------------------------------------------------

internal class MotionClip(val start: Long, val length: Long)

internal object MotionPhotos {
    private val none = MotionClip(-1L, 0L)
    private val cache = ConcurrentHashMap<String, MotionClip>()
    private val containerItem = Regex("<Container:Item\\b[^>]*>")
    private val microOffset = Regex("MicroVideoOffset=\"(\\d+)\"")
    private val itemLength = Regex("Item:Length=\"(\\d+)\"")

    private fun readAt(ch: java.nio.channels.FileChannel, position: Long, count: Int): ByteArray {
        val buffer = ByteBuffer.allocate(count)
        var at = position
        while (buffer.hasRemaining()) {
            val n = ch.read(buffer, at)
            if (n <= 0) break
            at += n
        }
        return buffer.array().copyOf(buffer.position())
    }

    private fun isMp4At(ch: java.nio.channels.FileChannel, start: Long): Boolean {
        if (start < 0) return false
        val head = readAt(ch, start, 12)
        return head.size >= 8 && head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
    }

    /** Samsung files do not say where the video starts, so look for an MP4 "ftyp" box after the picture. */
    private fun findFtyp(ch: java.nio.channels.FileChannel, size: Long): Long {
        val chunk = 1 shl 20
        var pos = 4096L
        while (pos < size) {
            val bytes = readAt(ch, pos, chunk)
            if (bytes.size < 8) break
            for (i in 4 until bytes.size - 4) {
                if (bytes[i] == 'f'.code.toByte() && bytes[i + 1] == 't'.code.toByte() &&
                    bytes[i + 2] == 'y'.code.toByte() && bytes[i + 3] == 'p'.code.toByte() &&
                    bytes[i - 4].toInt() == 0 && bytes[i - 3].toInt() == 0 && bytes[i - 2].toInt() == 0 &&
                    (bytes[i - 1].toInt() and 255) in 16..64) return pos + i - 4
            }
            pos += chunk - 16
        }
        return -1L
    }

    private fun scan(context: Context, m: Media): MotionClip? {
        val uri = originalUri(context, Uri.parse(m.uri))
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { stream ->
                val ch = stream.channel
                val size = ch.size()
                if (size < 64 * 1024) return null
                val head = String(readAt(ch, 0, minOf(size, 262_144L).toInt()), Charsets.ISO_8859_1)
                // Older Pixel format: the video's distance from the end of the file
                microOffset.find(head)?.let {
                    val offset = it.groupValues[1].toLong()
                    if (offset in 1 until size && isMp4At(ch, size - offset)) return MotionClip(size - offset, offset)
                }
                // Newer format: a list of items, the video last, with its length
                for (item in containerItem.findAll(head)) {
                    val text = item.value
                    if (!text.contains("Item:Mime=\"video/")) continue
                    val length = itemLength.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: continue
                    if (length in 1 until size && isMp4At(ch, size - length)) return MotionClip(size - length, length)
                }
                // Samsung: a marker near the end of the file, then find the MP4 itself
                val tail = String(readAt(ch, maxOf(0L, size - 8192), minOf(size, 8192L).toInt()), Charsets.ISO_8859_1)
                if (tail.contains("MotionPhoto_Data")) {
                    val start = findFtyp(ch, size)
                    if (start > 0 && isMp4At(ch, start)) return MotionClip(start, size - start)
                }
            }
        }
        return null
    }

    fun find(context: Context, m: Media): MotionClip? {
        if (m.isVideo || m.mimeType != "image/jpeg") return null
        cache[m.uri]?.let { return if (it.start >= 0) it else null }
        val found = runCatching { scan(context, m) }.getOrNull()
        cache[m.uri] = found ?: none
        return found
    }

    /** Copies the video part into the app cache so a normal player can open it. */
    fun extract(context: Context, m: Media, clip: MotionClip): File {
        val folder = File(context.cacheDir, "motion").apply { mkdirs() }
        val out = File(folder, "m${m.id}_${clip.start}.mp4")
        if (out.exists() && out.length() == clip.length) return out
        val part = File(folder, out.name + ".part")
        context.contentResolver.openFileDescriptor(originalUri(context, Uri.parse(m.uri)), "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { stream ->
                val ch = stream.channel
                ch.position(clip.start)
                part.outputStream().use { o ->
                    val buffer = ByteBuffer.allocate(64 * 1024)
                    var left = clip.length
                    while (left > 0) {
                        buffer.clear()
                        if (left < buffer.capacity()) buffer.limit(left.toInt())
                        val n = ch.read(buffer)
                        if (n <= 0) break
                        o.write(buffer.array(), 0, n)
                        left -= n
                    }
                }
            }
        }
        check(part.renameTo(out))
        return out
    }
}

@Stable
internal class MotionState {
    var clip by mutableStateOf<File?>(null)
    var holding by mutableStateOf(false)
}

/** Looks for a motion video in the photo once its page has settled; [MotionState.clip] is set when there is one. */
@Composable
internal fun rememberMotion(m: Media, active: Boolean): MotionState {
    val context = LocalContext.current
    val state = remember(m.uri) { MotionState() }
    LaunchedEffect(m.uri, active) {
        if (!active || state.clip != null) return@LaunchedEffect
        state.clip = withContext(Dispatchers.IO) {
            runCatching { MotionPhotos.find(context, m)?.let { MotionPhotos.extract(context, m, it) } }.getOrNull()
        }
    }
    return state
}

/** Press and hold (without moving or using a second finger) to play. Pinching and dragging still zoom and swipe. */
@Composable
internal fun Modifier.motionHold(enabled: Boolean, onHold: (Boolean) -> Unit): Modifier {
    val hold by rememberUpdatedState(onHold)
    if (!enabled) return this
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var cancelled = false
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (!cancelled) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed || event.changes.size > 1 ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop) cancelled = true
                }
            }
            if (cancelled) return@awaitEachGesture
            hold(true)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed || event.changes.size > 1) break
                }
            } finally {
                hold(false)
            }
        }
    }
}

/** The clip, prepared before the press so it starts at once, shown only while the finger holds. Muted. */
@Composable
internal fun MotionPlayback(state: MotionState, modifier: Modifier = Modifier) {
    val file = state.clip ?: return
    val context = LocalContext.current
    val player = remember(file) {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_OFF
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(state.holding, player) {
        if (state.holding) { player.seekTo(0); player.play() } else { player.pause(); player.seekTo(0) }
    }
    val shown by animateFloatAsState(if (state.holding) 1f else 0f, tween(120), label = "motionPhoto")
    Box(modifier.graphicsLayer { alpha = shown }) {
        AndroidView({ LayoutInflater.from(it).inflate(R.layout.player_texture, null) as PlayerView },
            Modifier.fillMaxSize(), update = { it.player = player }, onRelease = { it.player = null })
    }
}
