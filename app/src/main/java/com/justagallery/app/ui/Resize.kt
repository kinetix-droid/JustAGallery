package com.justagallery.app.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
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
private fun saveResized(context: Context, bitmap: Bitmap, png: Boolean) {
    val name = "Resized_${System.currentTimeMillis()}.${if (png) "png" else "jpg"}"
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
            checkNotNull(resolver.openOutputStream(target)).use { check(bitmap.compress(format, 95, it)) }
            resolver.update(target, ContentValues().apply { put("is_pending", 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(target, null, null)
            throw e
        }
    } else {
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "JustAGallery")
            .apply { mkdirs() }
        val file = File(folder, name)
        try {
            file.outputStream().use { check(bitmap.compress(format, 95, it)) }
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
        MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf(type), null)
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
                        media.mimeType == "image/png" || media.mimeType == "image/webp")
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
            Text("Resize", style = MaterialTheme.typography.headlineSmall)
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
