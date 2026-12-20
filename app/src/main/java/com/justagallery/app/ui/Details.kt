@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:android.annotation.SuppressLint("NewApi")

package com.justagallery.app.ui

import android.Manifest
import android.app.Activity
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import kotlinx.coroutines.launch
import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.justagallery.app.data.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** The one File info panel for photos and videos: slides in from the right over a dimmed scrim. */
@Composable
fun DetailsSheet(media: Media, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf("strip") }
    var pendingDate by remember { mutableStateOf(0L) }
    var pickDate by remember { mutableStateOf(false) }
    var shownDate by remember(media.uri) { mutableStateOf<Long?>(null) }
    fun editDate() {
        val millis = pendingDate
        scope.launch {
            val ok = applyDateTime(context, media, millis)
            Toast.makeText(context, if (ok) "Date and time changed" else "Could not change the date. The file was left as it was.",
                Toast.LENGTH_LONG).show()
            if (ok) shownDate = millis
            version++
        }
    }
    fun strip() {
        scope.launch {
            val ok = stripInPlace(context, media)
            Toast.makeText(context, if (ok) "Location and camera info removed" else "Could not change the file. It was left as it was.",
                Toast.LENGTH_LONG).show()
            version++
        }
    }
    val write = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) { if (action == "date") editDate() else strip() }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) { if (action == "date") editDate() else strip() }
    }
    fun askWrite() {
        if (Build.VERSION.SDK_INT >= 30) write.launch(IntentSenderRequest.Builder(
            MediaStore.createWriteRequest(context.contentResolver, listOf(Uri.parse(media.uri))).intentSender).build())
        else permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
    if (pickDate) DateTimeDialog(shownDate ?: media.dateTaken, { pickDate = false }) { millis ->
        pickDate = false
        pendingDate = millis
        action = "date"
        askWrite()
    }
    if (confirm) GlassDialog({ confirm = false }, title = { Text("Strip EXIF from original?") },
        text = { Text("Location and camera details are removed from this photo for good. Date, time and rotation are kept.") },
        confirmButton = {
            TextButton({
                confirm = false
                action = "strip"
                askWrite()
            }) { Text("Strip") }
        },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
    val rows by produceState(emptyList<Pair<String, String>>(), media.uri, version, shownDate) {
        value = withContext(Dispatchers.IO) { details(context, media, shownDate ?: media.dateTaken) }
    }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val motion = rememberPageMotion()
    // The panel slides back out while the scrim fades
    val close = { visible = false; motion.close(onClose) }
    FullScreen(close, transparent = true, motion = motion) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            .pointerInput(Unit) { detectTapGestures { close() } }) {
            AnimatedVisibility(visible, Modifier.align(Alignment.CenterEnd),
                enter = slideInHorizontally(silk()) { it } + fadeIn(silk()),
                exit = slideOutHorizontally(silk()) { it } + fadeOut(silk())) {
              // A Surface sets the text colour too: without it the text stayed black in dark mode
              Surface(Modifier.fillMaxHeight().widthIn(max = 420.dp).fillMaxWidth(0.9f)
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
                  // The title stays put; everything below it scrolls
                  Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                      Text("File info", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                      IconButton(close) { Icon(Icons.Default.Close, "Close") }
                  }
                  Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                    ThumbImage(media, Modifier.padding(top = 8.dp).fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(16.dp)))
                    Text(media.name, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
                    if (!media.isVideo) FilledTonalButton({ scope.launch { shareWithoutExif(context, media) } },
                        Modifier.padding(top = 12.dp)) { Text("Share without EXIF") }
                    // In-place rewriting is offered for JPEG only, the one format it is reliable for
                    if (media.mimeType == "image/jpeg") OutlinedButton({ confirm = true }) { Text("Strip EXIF from original") }
                    OutlinedButton({ pickDate = true }) { Text("Edit date & time") }
                    rows.filter { it.first != "File name" }.forEach { (label, value) ->
                        Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                            Text(label, Modifier.width(104.dp).padding(end = 8.dp), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                  }
                }
              }
            }
        }
    }
}

private fun details(context: Context, m: Media, taken: Long): List<Pair<String, String>> {
    val uri = Uri.parse(m.uri)
    var width = 0
    var height = 0
    context.contentResolver.query(uri, arrayOf("width", "height"), null, null, null)?.use {
        if (it.moveToFirst()) { width = it.getInt(0); height = it.getInt(1) }
    }
    val rows = mutableListOf(
        "Date & time" to DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.MEDIUM).format(Date(taken)),
        "File name" to m.name
    )
    if (width > 0 && height > 0) {
        rows += "Resolution" to "$width x $height"
        rows += "Megapixels" to "%.1f MP".format(width.toLong() * height / 1_000_000.0)
    }
    rows += "File size" to Formatter.formatFileSize(context, m.size)
    rows += "Folder" to m.bucketName
    rows += "Path" to m.path
    if (!m.isVideo) runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            exif.getAttribute(ExifInterface.TAG_MODEL)?.let { rows += "Camera" to it }
            exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0 }
                ?.let { rows += "Focal length" to "%.1f mm".format(it) }
            exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }
                ?.let { rows += "Aperture" to "f/%.1f".format(it) }
            exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }
                ?.let { rows += "Shutter speed" to (if (it < 1) "1/${(1 / it).roundToInt()} s" else "%.1f s".format(it)) }
            exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let { rows += "ISO" to it }
        }
    }
    return rows
}

/** Pick a date, then a time. The result is in milliseconds, in the phone's time zone. */
@Composable
private fun DateTimeDialog(initial: Long, onClose: () -> Unit, onPick: (Long) -> Unit) {
    val start = remember { Calendar.getInstance().apply { timeInMillis = if (initial > 0) initial else System.currentTimeMillis() } }
    // The date picker works in UTC midnight of the chosen day
    val utcStart = remember {
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(start.get(Calendar.YEAR), start.get(Calendar.MONTH), start.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
    }
    val dateState = rememberDatePickerState(initialSelectedDateMillis = utcStart)
    val timeState = rememberTimePickerState(start.get(Calendar.HOUR_OF_DAY), start.get(Calendar.MINUTE), false)
    var step by remember { mutableIntStateOf(0) }
    GlassSheetDialog(onClose) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (step == 0) "Pick the date" else "Pick the time", style = MaterialTheme.typography.titleLarge)
            Box(Modifier.padding(vertical = 8.dp)) {
                if (step == 0) DatePicker(dateState, showModeToggle = false) else TimePicker(timeState)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton({ if (step == 0) onClose() else step = 0 }) { Text(if (step == 0) "Cancel" else "Back") }
                TextButton({
                    if (step == 0) step = 1
                    else {
                        val chosen = dateState.selectedDateMillis ?: utcStart
                        val day = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = chosen }
                        val result = Calendar.getInstance().apply {
                            clear()
                            set(day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH),
                                timeState.hour, timeState.minute, 0)
                        }
                        onPick(result.timeInMillis)
                    }
                }) { Text(if (step == 0) "Next" else "Save") }
            }
        }
    }
}

/**
 * Sets the capture date. JPEGs get their EXIF date tags rewritten (through a checked copy, with the original put back if
 * anything fails); every file type gets its MediaStore "date taken" updated so the gallery sorts it in the right place.
 */
internal suspend fun applyDateTime(context: Context, media: Media, millis: Long): Boolean = withContext(Dispatchers.IO) {
    var ok = true
    if (media.mimeType == "image/jpeg") ok = writeExifDate(context, media, millis)
    if (ok) ok = runCatching {
        context.contentResolver.update(Uri.parse(media.uri), ContentValues().apply { put("datetaken", millis) }, null, null) > 0
    }.getOrDefault(false)
    ok
}

private fun writeExifDate(context: Context, media: Media, millis: Long): Boolean {
    val resolver = context.contentResolver
    val source = Uri.parse(media.uri)
    val folder = File(context.filesDir, "strip").apply { mkdirs() }
    val backup = File(folder, "date_orig_${media.id}.jpg")
    val work = File(folder, "date_work_${media.id}.jpg")
    var writing = false
    var keepBackup = false
    fun writeBack(from: File) {
        checkNotNull(resolver.openOutputStream(source, "rwt")).use { out -> from.inputStream().use { it.copyTo(out) } }
    }
    return try {
        checkNotNull(resolver.openInputStream(source)).use { input -> backup.outputStream().use { input.copyTo(it) } }
        backup.copyTo(work, overwrite = true)
        val text = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(millis))
        val exif = ExifInterface(work.absolutePath)
        exif.setAttribute(ExifInterface.TAG_DATETIME, text)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, text)
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, text)
        exif.saveAttributes()
        check(ExifInterface(work.absolutePath).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) == text)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(work.absolutePath, bounds)
        check(bounds.outWidth > 0 && bounds.outHeight > 0)
        writing = true
        writeBack(work)
        true
    } catch (e: Throwable) {
        if (writing) keepBackup = runCatching { writeBack(backup) }.isFailure
        false
    } finally {
        work.delete()
        if (!keepBackup) backup.delete()
    }
}
