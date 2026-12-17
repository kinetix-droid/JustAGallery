package com.justagallery.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.justagallery.app.data.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Suppress("DEPRECATION")
private val privateTags = listOf(
    ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE,
    ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
    ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_PROCESSING_METHOD,
    ExifInterface.TAG_GPS_AREA_INFORMATION, ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF,
    ExifInterface.TAG_GPS_TRACK, ExifInterface.TAG_GPS_TRACK_REF, ExifInterface.TAG_GPS_IMG_DIRECTION,
    ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
    ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL,
    ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
    ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT, ExifInterface.TAG_MAKER_NOTE,
    ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_ISO_SPEED_RATINGS,
    ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE
)

/**
 * Shares a temporary copy without metadata. JPEGs keep their pixels and only lose the tags. Every other
 * image (PNG, WebP, HEIC and so on) is decoded and saved again, which leaves no metadata behind.
 * The original is never changed.
 */
suspend fun shareWithoutExif(context: Context, media: Media) {
    val clean = withContext(Dispatchers.IO) { runCatching { cleanCopy(context, media) }.getOrNull() }
    if (clean == null) {
        Toast.makeText(context, "Could not remove metadata, nothing was shared", Toast.LENGTH_LONG).show()
        return
    }
    Toast.makeText(context, "Sharing clean copy without metadata", Toast.LENGTH_SHORT).show()
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", clean.first)
    val send = Intent(Intent.ACTION_SEND).setType(clean.second).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri("", uri)
    context.startActivity(Intent.createChooser(send, "Share without metadata"))
}

private fun cleanCopy(context: Context, media: Media): Pair<File, String> {
    val dir = File(context.cacheDir, "shared_clean").apply { mkdirs() }
    val old = System.currentTimeMillis() - 3_600_000
    dir.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
    val source = Uri.parse(media.uri)
    val stamp = System.currentTimeMillis()
    if (media.mimeType == "image/jpeg") {
        val copy = File(dir, "clean_$stamp.jpg")
        checkNotNull(context.contentResolver.openInputStream(source)).use { input -> copy.outputStream().use { input.copyTo(it) } }
        val exif = ExifInterface(copy.absolutePath)
        privateTags.forEach { exif.setAttribute(it, null) }
        exif.saveAttributes()
        val check = ExifInterface(copy.absolutePath)
        check(check.getAttribute(ExifInterface.TAG_GPS_LATITUDE) == null && check.getAttribute(ExifInterface.TAG_MODEL) == null)
        return copy to "image/jpeg"
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 4096) sample *= 2
    val bitmap = checkNotNull(context.contentResolver.openInputStream(source)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    })
    val png = media.mimeType in listOf("image/png", "image/webp", "image/gif")
    val copy = File(dir, "clean_$stamp.${if (png) "png" else "jpg"}")
    copy.outputStream().use {
        check(bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it))
    }
    return copy to (if (png) "image/png" else "image/jpeg")
}

/** Date and time stay, so the photo keeps its place in the timeline. */
@Suppress("DEPRECATION")
private val scrubTags = privateTags - setOf(
    ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED)

/**
 * Rewrites a JPEG itself without location and camera tags. The caller must already have write access.
 * The clean copy is built and checked first; if writing it back fails, the original bytes are put back.
 */
suspend fun stripInPlace(context: Context, media: Media): Boolean = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val source = Uri.parse(media.uri)
    val dir = File(context.filesDir, "strip").apply { mkdirs() }
    val backup = File(dir, "original_${media.id}.jpg")
    val clean = File(dir, "clean_${media.id}.jpg")
    var writing = false
    var keepBackup = false
    fun writeBack(file: File) = checkNotNull(resolver.openOutputStream(source, "rwt")).use { out ->
        file.inputStream().use { it.copyTo(out) }
    }
    try {
        checkNotNull(resolver.openInputStream(source)).use { input -> backup.outputStream().use { input.copyTo(it) } }
        backup.copyTo(clean, overwrite = true)
        val exif = ExifInterface(clean.absolutePath)
        scrubTags.forEach { exif.setAttribute(it, null) }
        exif.saveAttributes()
        dropXmp(clean)
        val after = ExifInterface(clean.absolutePath)
        check(after.getAttribute(ExifInterface.TAG_GPS_LATITUDE) == null && after.getAttribute(ExifInterface.TAG_MODEL) == null)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(clean.path, bounds)
        check(bounds.outWidth > 0)
        writing = true
        writeBack(clean)
        if (media.path.isNotEmpty()) android.media.MediaScannerConnection.scanFile(context, arrayOf(media.path), arrayOf(media.mimeType), null)
        true
    } catch (e: Throwable) {
        if (writing) keepBackup = runCatching { writeBack(backup) }.isFailure
        false
    } finally {
        clean.delete()
        if (!keepBackup) backup.delete()
    }
}

/** Removes XMP blocks, which can hold a second copy of the location. */
private fun dropXmp(file: File) {
    val b = file.readBytes()
    if (b.size < 4 || b[0] != 0xFF.toByte() || b[1] != 0xD8.toByte()) return
    val out = java.io.ByteArrayOutputStream(b.size)
    out.write(b, 0, 2)
    var i = 2
    while (i + 4 <= b.size && b[i] == 0xFF.toByte()) {
        val marker = b[i + 1].toInt() and 0xFF
        if (marker == 0xDA) break // picture data starts here
        val length = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
        val end = i + 2 + length
        if (length < 2 || end > b.size) break
        val xmp = marker == 0xE1 &&
            String(b, i + 4, minOf(length - 2, 40), Charsets.ISO_8859_1).startsWith("http://ns.adobe.com/x")
        if (!xmp) out.write(b, i, end - i)
        i = end
    }
    out.write(b, i, b.size - i)
    file.writeBytes(out.toByteArray())
}
