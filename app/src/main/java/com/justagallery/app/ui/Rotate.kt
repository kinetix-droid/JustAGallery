// Copyright (c) 2026 Kinetix Droid — JustAGallery (MIT License)
package com.justagallery.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import coil.imageLoader
import com.justagallery.app.data.Media
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun canRotate(m: Media) = m.mimeType == "image/jpeg" || m.mimeType == "image/png"

/** EXIF orientation after one more quarter turn clockwise. */
private fun quarterTurn(orientation: Int) = when (orientation) {
    6 -> 3
    3 -> 8
    8 -> 1
    2 -> 7
    7 -> 4
    4 -> 5
    5 -> 2
    else -> 6
}

/**
 * JPEG: only the orientation tag changes, so pixels are untouched. PNG: turned and saved again without loss.
 * The original bytes are backed up first and written back if anything fails.
 */
private fun rotateFile(context: Context, m: Media): Boolean {
    val resolver = context.contentResolver
    val uri = Uri.parse(m.uri)
    val dir = File(context.filesDir, "rotate").apply { mkdirs() }
    val backup = File(dir, "original_${m.id}")
    val turned = File(dir, "turned_${m.id}")
    var writing = false
    var keepBackup = false
    fun writeBack(file: File) = checkNotNull(resolver.openOutputStream(uri, "rwt")).use { out ->
        file.inputStream().use { it.copyTo(out) }
    }
    return try {
        checkNotNull(resolver.openInputStream(uri)).use { input -> backup.outputStream().use { input.copyTo(it) } }
        if (m.mimeType == "image/jpeg") {
            backup.copyTo(turned, overwrite = true)
            val exif = ExifInterface(turned.path)
            val now = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, quarterTurn(now).toString())
            exif.saveAttributes()
            // A motion photo carries its clip after the picture: refuse a rewrite that dropped it
            check(turned.length() >= backup.length() - 4096)
        } else {
            val source = checkNotNull(BitmapFactory.decodeFile(backup.path))
            val bitmap = Bitmap.createBitmap(source, 0, 0, source.width, source.height,
                Matrix().apply { postRotate(90f) }, true)
            turned.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        writing = true
        writeBack(turned)
        scanAndWait(context, m.path, m.mimeType)
        File(context.cacheDir, "thumbs").listFiles()?.filter { it.name.endsWith("_${m.id}.jpg") }?.forEach { it.delete() }
        true
    } catch (e: Throwable) {
        if (writing) keepBackup = runCatching { writeBack(backup) }.isFailure
        false
    } finally {
        turned.delete()
        if (!keepBackup) backup.delete()
    }
}

/** Returns a function that rotates a photo after asking for write access where Android requires it. */
@Composable
internal fun rememberRotator(onDone: (Media) -> Unit): (Media) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<Media?>(null) }
    var busy by remember { mutableStateOf(false) }
    val done by rememberUpdatedState(onDone)
    fun run() {
        val m = target ?: return
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { rotateFile(context, m) }
            busy = false
            if (ok) {
                context.imageLoader.memoryCache?.clear()
                done(m)
            } else Pill.show("Couldn't rotate this photo")
        }
    }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) run()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) run() else Pill.show("Storage permission is needed to rotate")
    }
    return { m ->
        if (!busy) {
            target = m
            when {
                Build.VERSION.SDK_INT >= 30 -> consent.launch(IntentSenderRequest.Builder(
                    MediaStore.createWriteRequest(context.contentResolver, listOf(Uri.parse(m.uri))).intentSender).build())
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED -> run()
                else -> permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }
}
