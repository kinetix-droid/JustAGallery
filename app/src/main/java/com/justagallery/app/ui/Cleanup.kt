@file:OptIn(ExperimentalMaterial3Api::class)

package com.justagallery.app.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.justagallery.app.data.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

private const val LARGE = 50_000_000L
/** Laplacian variance below this, measured on a copy 512 px wide, looks blurry to the eye. */
private const val BLURRY = 80f

/**
 * Sharpness score: the variance of the Laplacian of a small grey copy. Sharp photos have strong edges and score high;
 * blurry ones are smooth and score low. Null when the picture cannot be read.
 */
internal fun sharpness(context: Context, uri: String): Float? {
    return try {
        val u = Uri.parse(uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 512) sample *= 2
        val bitmap = context.contentResolver.openInputStream(u)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val w = bitmap.width
        val h = bitmap.height
        if (w < 8 || h < 8) { bitmap.recycle(); return null }
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        bitmap.recycle()
        val gray = FloatArray(w * h) {
            val c = px[it]
            0.299f * (c shr 16 and 255) + 0.587f * (c shr 8 and 255) + 0.114f * (c and 255)
        }
        var sum = 0.0
        var sumSquares = 0.0
        var n = 0
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val laplacian = gray[i - 1] + gray[i + 1] + gray[i - w] + gray[i + w] - 4f * gray[i]
                sum += laplacian
                sumSquares += laplacian * laplacian
                n++
            }
        }
        val mean = sum / n
        (sumSquares / n - mean * mean).toFloat()
    } catch (e: Throwable) {
        null
    }
}

private fun sha256(context: Context, uri: String): String? = runCatching {
    val digest = MessageDigest.getInstance("SHA-256")
    checkNotNull(context.contentResolver.openInputStream(Uri.parse(uri))).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}.getOrNull()

/** Exact duplicates (same size, then same SHA-256) and large files. Everything runs on the device. */
@Composable
fun CleanupScreen(items: List<Media>, bin: Bin, onClose: () -> Unit) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val hashes = remember { ConcurrentHashMap<String, String>() }
    var progress by remember { mutableStateOf("Comparing files…") }
    val groups by produceState<List<List<Media>>?>(null, items) {
        value = withContext(Dispatchers.IO) {
            val candidates = items.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }.flatten()
            val hashed = ArrayList<Pair<String, Media>>()
            candidates.forEachIndexed { i, m ->
                ensureActive()
                progress = "Comparing ${i + 1} of ${candidates.size}…"
                val key = "${m.uri}|${m.size}"
                val hash = hashes[key] ?: sha256(context, m.uri)?.also { hashes[key] = it }
                if (hash != null) hashed.add(hash to m)
            }
            hashed.groupBy({ it.first }, { it.second }).values.filter { it.size > 1 }
                .map { group -> group.sortedBy { it.dateTaken } }
                .sortedByDescending { it[0].size * (it.size - 1) }
        }
    }
    val large = remember(items) { items.filter { it.size >= LARGE }.sortedByDescending { it.size } }
    var tab by remember { mutableIntStateOf(0) }
    var extra by remember { mutableStateOf(emptySet<String>()) }
    var videos by remember { mutableStateOf(emptySet<String>()) }
    var blurPicked by remember { mutableStateOf(emptySet<String>()) }
    // Blurry photos are scored only once their tab is opened, a few at a time, and the scores are kept
    val scores = remember { ConcurrentHashMap<String, Float>() }
    var scanned by remember { mutableIntStateOf(0) }
    var toScan by remember { mutableIntStateOf(0) }
    val blurry by produceState<List<Pair<Media, Float>>?>(null, tab == 2, items) {
        if (tab != 2) return@produceState
        val candidates = items.filter {
            !it.isVideo && (it.mimeType == "image/jpeg" || it.mimeType == "image/heic" || it.mimeType == "image/heif") &&
                !it.bucketName.contains("screenshot", true)
        }
        toScan = candidates.size
        scanned = 0
        val found = ArrayList<Pair<Media, Float>>()
        for (chunk in candidates.chunked(24)) {
            ensureActive()
            val results = chunk.map { m ->
                async(Dispatchers.Default) { scores[m.uri] ?: sharpness(context, m.uri)?.also { scores[m.uri] = it } }
            }.awaitAll()
            chunk.forEachIndexed { i, m -> val s = results[i]; if (s != null && s < BLURRY) found.add(m to s) }
            scanned += chunk.size
            value = found.sortedBy { it.second }
        }
        value = found.sortedBy { it.second }
    }
    // The oldest copy of each set is kept by default
    LaunchedEffect(groups) { extra = groups.orEmpty().flatMap { it.drop(1) }.map { it.uri }.toSet() }
    val chosen = when (tab) {
        0 -> groups.orEmpty().flatten().filter { it.uri in extra }
        1 -> large.filter { it.uri in videos }
        else -> blurry.orEmpty().map { it.first }.filter { it.uri in blurPicked }
    }

    @Composable
    fun Line(m: Media, on: Boolean, detail: String? = null, toggle: () -> Unit) {
        Row(Modifier.fillMaxWidth().clickable(onClick = toggle).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            ThumbImage(m, Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(m.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${m.bucketName} • ${size(m.size)}" + (detail?.let { " • $it" } ?: ""), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Checkbox(on, { toggle() })
        }
    }

    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    FullScreen(close, motion = motion) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                ScreenBar("Cleanup", close, Modifier.statusBarsPadding())
            },
            bottomBar = {
                // Appears as soon as anything is ticked, above the system navigation buttons
                if (chosen.isNotEmpty()) Box(Modifier.fillMaxWidth().navBarSafe()
                    .padding(horizontal = 16.dp, vertical = 10.dp), Alignment.Center) {
                    LiquidGlassSurface(Modifier.widthIn(max = 560.dp).fillMaxWidth().riseIn(), RoundedCornerShape(24.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            TactileButton({ bin.toBin(chosen) }, Modifier.fillMaxWidth()) {
                                Text("Move ${itemCount(chosen.size)} (${size(chosen.sumOf { it.size })}) to Bin")
                            }
                            Text("Space is freed once the Bin is emptied.", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        listOf("Duplicates", "Large files", "Blurry").forEachIndexed { i, label ->
                            SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, 3),
                                modifier = Modifier.heightIn(min = 48.dp)) { Text(label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                        if (tab == 0) {
                            val sets = groups
                            if (sets == null) item { Text(progress, Modifier.padding(vertical = 24.dp)) }
                            else if (sets.isEmpty()) item { Text("No duplicates found. Your library is tidy.", Modifier.padding(vertical = 24.dp)) }
                            else sets.forEach { group ->
                                item(key = "set:" + group[0].uri) {
                                    Text("${group.size} copies • ${size(group[0].size)} each", Modifier.padding(top = 14.dp, bottom = 2.dp),
                                        style = MaterialTheme.typography.titleSmall)
                                }
                                items(group, key = { it.uri }, contentType = { it.isVideo }) { m ->
                                    Line(m, m.uri in extra) {
                                        when {
                                            m.uri in extra -> extra = extra - m.uri
                                            group.count { it.uri !in extra } > 1 -> extra = extra + m.uri
                                            else -> Toast.makeText(context, "One copy always stays", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        } else if (tab == 1) {
                            if (large.isEmpty()) item { Text("No large files. Nothing over 50 MB.", Modifier.padding(vertical = 24.dp)) }
                            items(large, key = { it.uri }, contentType = { it.isVideo }) { m ->
                                Line(m, m.uri in videos) { videos = if (m.uri in videos) videos - m.uri else videos + m.uri }
                            }
                        } else {
                            val list = blurry
                            item {
                                val scanning = list == null || scanned < toScan
                                Text(if (scanning) "Checking sharpness: $scanned of $toScan photos…"
                                    else if (list.isNullOrEmpty()) "No blurry photos found." else "${itemCount(list.size)} look blurry. Nothing is ticked for you.",
                                    Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                            }
                            items(list.orEmpty(), key = { it.first.uri }, contentType = { "blur" }) { (m, score) ->
                                Line(m, m.uri in blurPicked, "Sharpness ${score.toInt()}" + if (score < 25f) " (very blurry)" else "") {
                                    blurPicked = if (m.uri in blurPicked) blurPicked - m.uri else blurPicked + m.uri
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
