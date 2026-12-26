package com.justagallery.app.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.justagallery.app.data.Media
import com.justagallery.app.data.decodeUpright
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Width and height as the photo is shown, after its EXIF rotation. */
private fun shownSize(context: Context, uri: Uri): IntSize? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val turn = runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        }
    }.getOrNull() ?: 1
    when {
        bounds.outWidth <= 0 || bounds.outHeight <= 0 -> null
        turn in 5..8 -> IntSize(bounds.outHeight, bounds.outWidth)
        else -> IntSize(bounds.outWidth, bounds.outHeight)
    }
}.getOrNull()

@Suppress("DEPRECATION")
private fun saveResized(context: Context, bitmap: Bitmap, png: Boolean, quality: Int) {
    val name = "Resized_${System.nanoTime()}.${if (png) "png" else "jpg"}"
    val type = if (png) "image/png" else "image/jpeg"
    val format = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
    if (Build.VERSION.SDK_INT >= 29) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put("_display_name", name)
            put("mime_type", type)
            put("relative_path", "Pictures/JustAGallery")
            put("is_pending", 1)
        }
        val target = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(target)).use { check(bitmap.compress(format, quality, it)) }
            resolver.update(target, ContentValues().apply { put("is_pending", 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(target, null, null)
            throw e
        }
    } else {
        val file = File(galleryFolder(), name)
        try {
            file.outputStream().use { check(bitmap.compress(format, quality, it)) }
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
        scanIntoGallery(context, file, type)
    }
}

/** Saves a smaller copy. Width and height stay linked, and the original is never touched. */
@Composable
fun ResizeDialog(media: Media, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var width by remember { mutableStateOf("") }
    var height by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var quality by remember { mutableIntStateOf(95) }
    var original by remember { mutableStateOf<IntSize?>(null) }
    var unreadable by remember { mutableStateOf(false) }
    LaunchedEffect(media.uri) {
        val size = withContext(Dispatchers.IO) { shownSize(context, Uri.parse(media.uri)) }
        if (size == null) unreadable = true
        else {
            original = size
            width = "${size.width}"
            height = "${size.height}"
        }
    }
    val w = width.toIntOrNull() ?: 0
    val h = height.toIntOrNull() ?: 0
    val valid = original?.let { w in 1..it.width && h in 1..it.height } == true

    fun save() {
        saving = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val source = checkNotNull(decodePhoto(context, media.uri, maxOf(w, h)))
                    saveResized(context, Bitmap.createScaledBitmap(source, w, h, true),
                        quality == 95 && (media.mimeType == "image/png" || media.mimeType == "image/webp"), quality)
                }.isSuccess
            }
            Toast.makeText(context, if (ok) "Saved a copy to Pictures/JustAGallery" else "Couldn't save the copy",
                Toast.LENGTH_SHORT).show()
            saving = false
            if (ok) onClose()
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) save() }
    val numbers = KeyboardOptions(keyboardType = KeyboardType.Number)

    GlassSheetDialog({ if (!saving) onClose() }) {
        val size = original
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Compress / Resize", style = MaterialTheme.typography.headlineSmall)
            Text(when {
                unreadable -> "This photo could not be read"
                size == null -> "Reading…"
                else -> "Current: ${size.width} × ${size.height}"
            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(25, 50, 75).forEach { percent ->
                    val pw = size?.let { (it.width * percent / 100f).roundToInt().coerceAtLeast(1) }
                    val ph = size?.let { (it.height * percent / 100f).roundToInt().coerceAtLeast(1) }
                    FilterChip(pw != null && w == pw && h == ph, {
                        if (pw != null && ph != null) { width = "$pw"; height = "$ph" }
                    }, { Text("$percent%") }, enabled = size != null && !saving)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(width, { text ->
                    width = text.filter { it.isDigit() }.take(5)
                    val typed = width.toIntOrNull()
                    height = if (typed == null || size == null) ""
                        else "${(typed.toFloat() * size.height / size.width).roundToInt().coerceAtLeast(1)}"
                }, Modifier.weight(1f), label = { Text("Width") }, singleLine = true, keyboardOptions = numbers,
                    enabled = !saving)
                OutlinedTextField(height, { text ->
                    height = text.filter { it.isDigit() }.take(5)
                    val typed = height.toIntOrNull()
                    width = if (typed == null || size == null) ""
                        else "${(typed.toFloat() * size.width / size.height).roundToInt().coerceAtLeast(1)}"
                }, Modifier.weight(1f), label = { Text("Height") }, singleLine = true, keyboardOptions = numbers,
                    enabled = !saving)
            }
            QualityChips(quality, !saving) { quality = it }
            // Live preview of what will be saved
            Text(when {
                size == null || w == 0 || h == 0 -> "Output: enter a width or height"
                !valid -> "Output: $w × $h px (larger than the original)"
                else -> "Output: $w × $h px • %.1f MP • ${(w * 100f / size.width).roundToInt()}%%".format(w.toLong() * h / 1_000_000.0)
            }, style = MaterialTheme.typography.labelLarge,
                color = if (size != null && w > 0 && !valid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            Text("Saves a copy without camera or location info. It can't be larger than the original.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClose, enabled = !saving) { Text("Cancel") }
                Button({
                    if (Build.VERSION.SDK_INT < 29) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    else save()
                }, enabled = valid && !saving) { Text(if (saving) "Saving…" else "Save copy", maxLines = 1) }
            }
        }
    }
}

@Composable
private fun QualityChips(quality: Int, enabled: Boolean, onPick: (Int) -> Unit) {
    Text("JPEG quality", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(95 to "Best", 85 to "High", 70 to "Small").forEach { (value, label) ->
            FilterChip(quality == value, { onPick(value) }, { Text(label) }, enabled = enabled)
        }
    }
}

/** Shrinks several photos at once by longest side and JPEG quality. Originals are never touched. */
@Composable
internal fun BatchResizeDialog(items: List<Media>, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var edge by remember { mutableIntStateOf(2048) }
    var quality by remember { mutableIntStateOf(85) }
    var done by remember { mutableIntStateOf(-1) }
    val saving = done >= 0

    fun save() {
        done = 0
        scope.launch {
            var saved = 0
            for (m in items) {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        var bitmap = checkNotNull(decodeUpright(context, Uri.parse(m.uri), if (edge == 0) 8192 else edge * 2))
                        val scale = if (edge == 0) 1f else edge.toFloat() / maxOf(bitmap.width, bitmap.height)
                        if (scale < 1f) bitmap = Bitmap.createScaledBitmap(bitmap,
                            (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                            (bitmap.height * scale).roundToInt().coerceAtLeast(1), true)
                        saveResized(context, bitmap, false, quality)
                    }.isSuccess
                }
                if (ok) saved++
                done++
            }
            Toast.makeText(context, "Saved $saved of ${items.size} copies to Pictures/JustAGallery", Toast.LENGTH_LONG).show()
            onClose()
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) save() }

    GlassSheetDialog({ if (!saving) onClose() }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Compress ${items.size} photos", style = MaterialTheme.typography.headlineSmall)
            Text("Longest side", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Keep", 3840 to "3840", 2048 to "2048", 1280 to "1280").forEach { (value, label) ->
                    FilterChip(edge == value, { edge = value }, { Text(label) }, enabled = !saving)
                }
            }
            QualityChips(quality, !saving) { quality = it }
            Text("Saves JPEG copies without camera or location info. Originals stay as they are.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (saving) LinearProgressIndicator({ done.toFloat() / items.size }, Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClose, enabled = !saving) { Text("Cancel") }
                Button({
                    if (Build.VERSION.SDK_INT < 29) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else save()
                }, enabled = !saving) { Text("Save copies") }
            }
        }
    }
}
