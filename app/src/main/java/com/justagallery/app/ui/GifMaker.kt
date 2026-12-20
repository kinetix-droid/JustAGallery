@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("DEPRECATION")

package com.justagallery.app.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.justagallery.app.data.Media
import com.justagallery.app.data.decodeUpright
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

private const val GIF_EDGE = 480

/** Median-cut palette over 15-bit colours of every frame. Returns the 256 RGB entries and a lookup from 15-bit colour to entry. */
private fun buildPalette(frames: List<IntArray>): Pair<IntArray, IntArray> {
    val hist = IntArray(32768)
    for (px in frames) for (c in px) {
        val key = (((c shr 19) and 31) shl 10) or (((c shr 11) and 31) shl 5) or ((c shr 3) and 31)
        hist[key]++
    }
    val present = ArrayList<Int>()
    for (i in hist.indices) if (hist[i] > 0) present.add(i)
    val boxes = ArrayList<IntArray>()
    boxes.add(present.toIntArray())
    while (boxes.size < 256) {
        var pick = -1
        var most = 0L
        for (i in boxes.indices) {
            val b = boxes[i]
            if (b.size < 2) continue
            var pop = 0L
            for (c in b) pop += hist[c]
            if (pop > most) { most = pop; pick = i }
        }
        if (pick < 0) break
        val box = boxes[pick]
        var rMin = 31; var rMax = 0; var gMin = 31; var gMax = 0; var bMin = 31; var bMax = 0
        for (c in box) {
            val r = c shr 10; val g = (c shr 5) and 31; val b = c and 31
            if (r < rMin) rMin = r; if (r > rMax) rMax = r
            if (g < gMin) gMin = g; if (g > gMax) gMax = g
            if (b < bMin) bMin = b; if (b > bMax) bMax = b
        }
        val channel = when {
            rMax - rMin >= gMax - gMin && rMax - rMin >= bMax - bMin -> 0
            gMax - gMin >= bMax - bMin -> 1
            else -> 2
        }
        fun value(c: Int) = when (channel) { 0 -> c shr 10; 1 -> (c shr 5) and 31; else -> c and 31 }
        val sorted = box.sortedBy { value(it) }
        var total = 0L
        for (c in sorted) total += hist[c]
        var acc = 0L
        var cut = 1
        for (k in sorted.indices) {
            acc += hist[sorted[k]]
            if (acc * 2 >= total) { cut = k + 1; break }
        }
        cut = cut.coerceIn(1, sorted.size - 1)
        boxes[pick] = sorted.subList(0, cut).toIntArray()
        boxes.add(sorted.subList(cut, sorted.size).toIntArray())
    }
    val palette = IntArray(256)
    val lookup = IntArray(32768)
    boxes.forEachIndexed { index, box ->
        var r = 0L; var g = 0L; var b = 0L; var n = 0L
        for (c in box) {
            val w = hist[c].toLong()
            r += (c shr 10) * w; g += ((c shr 5) and 31) * w; b += (c and 31) * w; n += w
            lookup[c] = index
        }
        if (n > 0) {
            fun expand(v: Long): Int { val x = v.toInt(); return (x shl 3) or (x shr 2) }
            palette[index] = (expand(r / n) shl 16) or (expand(g / n) shl 8) or expand(b / n)
        }
    }
    return palette to lookup
}

private class BitSink(val out: ByteArrayOutputStream) {
    private var current = 0
    private var count = 0
    private val block = ByteArray(255)
    private var length = 0
    private fun push(b: Int) {
        block[length++] = b.toByte()
        if (length == 255) flushBlock()
    }
    private fun flushBlock() {
        if (length > 0) { out.write(length); out.write(block, 0, length); length = 0 }
    }
    fun put(code: Int, bits: Int) {
        current = current or (code shl count)
        count += bits
        while (count >= 8) { push(current and 255); current = current ushr 8; count -= 8 }
    }
    fun finish() {
        if (count > 0) push(current and 255)
        flushBlock()
    }
}

/** GIF flavour of LZW with 8-bit pixels. */
private fun lzw(indices: ByteArray, out: ByteArrayOutputStream) {
    out.write(8)
    val clear = 256
    val end = 257
    val sink = BitSink(out)
    var bits = 9
    var maxCode = (1 shl bits) - 1
    var next = 258
    val table = HashMap<Int, Int>()
    sink.put(clear, bits)
    var prefix = indices[0].toInt() and 255
    for (i in 1 until indices.size) {
        val k = indices[i].toInt() and 255
        val key = (prefix shl 8) or k
        val hit = table[key]
        if (hit != null) { prefix = hit; continue }
        sink.put(prefix, bits)
        if (next > maxCode) { bits++; maxCode = (1 shl bits) - 1 }
        table[key] = next++
        if (next == 4096) {
            sink.put(clear, bits)
            table.clear()
            bits = 9
            maxCode = (1 shl bits) - 1
            next = 258
        }
        prefix = k
    }
    sink.put(prefix, bits)
    if (next > maxCode && bits < 12) bits++
    sink.put(end, bits)
    sink.finish()
    out.write(0)
}

/** Encodes frames of equal size as a looping GIF89a. [delayCs] is the time per frame in hundredths of a second. */
internal fun encodeGif(frames: List<Bitmap>, delayCs: Int): ByteArray {
    val w = frames[0].width
    val h = frames[0].height
    val pixels = frames.map { f -> IntArray(w * h).also { f.getPixels(it, 0, w, 0, 0, w, h) } }
    val (palette, lookup) = buildPalette(pixels)
    val out = ByteArrayOutputStream()
    fun short(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }
    out.write("GIF89a".toByteArray(Charsets.US_ASCII))
    short(w); short(h)
    out.write(0xF7); out.write(0); out.write(0)
    for (c in palette) { out.write((c shr 16) and 255); out.write((c shr 8) and 255); out.write(c and 255) }
    out.write(0x21); out.write(0xFF); out.write(0x0B)
    out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
    out.write(0x03); out.write(0x01); short(0); out.write(0x00)
    for (px in pixels) {
        out.write(0x21); out.write(0xF9); out.write(0x04); out.write(0x04); short(delayCs); out.write(0); out.write(0)
        out.write(0x2C); short(0); short(0); short(w); short(h); out.write(0)
        val indices = ByteArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            indices[i] = lookup[(((c shr 19) and 31) shl 10) or (((c shr 11) and 31) shl 5) or ((c shr 3) and 31)].toByte()
        }
        lzw(indices, out)
    }
    out.write(0x3B)
    return out.toByteArray()
}

/** Loads one photo upright and centre-crops it to [w] x [h]. */
private fun frameOf(context: Context, m: Media, w: Int, h: Int): Bitmap? {
    val src = decodeUpright(context, Uri.parse(m.uri), GIF_EDGE * 2) ?: return null
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val scale = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
    val matrix = Matrix().apply {
        postScale(scale, scale)
        postTranslate((w - src.width * scale) / 2f, (h - src.height * scale) / 2f)
    }
    Canvas(out).apply { drawColor(android.graphics.Color.BLACK); drawBitmap(src, matrix, Paint(Paint.FILTER_BITMAP_FLAG)) }
    src.recycle()
    return out
}

/** Saves the GIF into Pictures/JustAGallery and lists it in the gallery. Throws on failure. */
private fun saveGif(context: Context, bytes: ByteArray): Uri {
    val name = "GIF_${System.currentTimeMillis()}.gif"
    if (Build.VERSION.SDK_INT >= 29) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put("_display_name", name); put("mime_type", "image/gif")
            put("relative_path", "Pictures/JustAGallery"); put("is_pending", 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { it.write(bytes) }
            resolver.update(uri, ContentValues().apply { put("is_pending", 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }
    val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "JustAGallery").apply { mkdirs() }
    val file = File(folder, name)
    file.writeBytes(bytes)
    android.media.MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/gif"), null)
    return Uri.fromFile(file)
}

/** Make a looping GIF from 2 to 15 photos, oldest first, at a speed you choose. Runs entirely on the device. */
@Composable
internal fun GifDialog(items: List<Media>, onClose: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gate = rememberWriteGate()
    val ordered = remember(items) { items.sortedBy { it.dateTaken } }
    var fps by remember { mutableFloatStateOf(4f) }
    var working by remember { mutableStateOf(false) }
    GlassSheetDialog({ if (!working) onClose() }) {
        Column(Modifier.padding(20.dp)) {
            Text("Create GIF", style = MaterialTheme.typography.titleLarge)
            Text("${ordered.size} photos, oldest first, looping. Frames are centred and cropped to the first photo's shape, up to $GIF_EDGE px.",
                Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyRow(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(ordered, key = { it.uri }) { m -> ThumbImage(m, Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)), px = 160) }
            }
            Text("Speed: ${fps.roundToInt()} frames per second", style = MaterialTheme.typography.labelLarge)
            Slider(fps, { fps = it }, valueRange = 1f..12f, steps = 10, enabled = !working)
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClose, enabled = !working) { Text("Cancel") }
                TextButton({
                    gate {
                        working = true
                        scope.launch {
                            val result = withContext(Dispatchers.Default) {
                                runCatching {
                                    val first = decodeUpright(context, Uri.parse(ordered[0].uri), GIF_EDGE)!!
                                    val k = GIF_EDGE.toFloat() / maxOf(first.width, first.height)
                                    val w = (first.width * k).roundToInt().coerceAtLeast(16)
                                    val h = (first.height * k).roundToInt().coerceAtLeast(16)
                                    first.recycle()
                                    val frames = ordered.map { checkNotNull(frameOf(context, it, w, h)) }
                                    val bytes = encodeGif(frames, (100f / fps.roundToInt()).roundToInt().coerceAtLeast(2))
                                    frames.forEach { it.recycle() }
                                    saveGif(context, bytes)
                                }
                            }
                            working = false
                            if (result.isSuccess) { Pill.show("GIF saved in Pictures/JustAGallery"); onSaved() }
                            else Pill.show("Could not create the GIF")
                        }
                    }
                }, enabled = !working && ordered.size in 2..15) { Text(if (working) "Creating…" else "Create GIF") }
            }
        }
    }
}
