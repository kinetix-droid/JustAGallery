package com.justagallery.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import java.io.File
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.core.net.toUri
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class Thumb(val media: Media, val px: Int = 280, val ahead: Boolean = false)

/** Decode size for grid tiles: small for dense grids, larger when only a few columns are shown. */
fun gridThumbPx(columns: Int): Int = when {
    columns >= 5 -> 240
    columns in 1..2 -> 600
    else -> 360 // Auto (about 3-4 tiles on a phone) and 3-4 columns
}

/**
 * Small on-disk copy of each thumbnail. Reading it back is a plain file read, so a cold scroll does not have to
 * ask the media provider for every tile again. Kept under about 120 MB; the oldest files go first.
 */
private object ThumbDisk {
    private const val LIMIT = 120L * 1024 * 1024
    private var writes = 0

    fun file(context: Context, m: Media, px: Int): File {
        val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }
        val key = "${m.uri}|${m.size}|${m.dateTaken}|${m.width}x${m.height}|$px|v3".hashCode().toUInt().toString(16) + "_" + m.id
        return File(dir, "$key.jpg")
    }

    fun read(f: File): Bitmap? = if (f.length() > 0) runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() else null

    fun write(f: File, b: Bitmap) {
        runCatching {
            val tmp = File(f.path + ".tmp")
            tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            if (!tmp.renameTo(f)) tmp.delete()
        }
        if (++writes % 200 == 0) trim(f.parentFile)
    }

    private fun trim(dir: File?) {
        val files = dir?.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= LIMIT) return
        for (f in files.sortedBy { it.lastModified() }) {
            total -= f.length()
            f.delete()
            if (total <= LIMIT * 0.8) break
        }
    }
}

/** True when a 8 x 8 sample of the picture is all but black, as many videos' first frames are. */
private fun isDark(b: Bitmap): Boolean = runCatching {
    (0 until 64).all { i ->
        val c = b.getPixel((i % 8) * (b.width - 1) / 7, (i / 8) * (b.height - 1) / 7)
        android.graphics.Color.red(c) < 24 && android.graphics.Color.green(c) < 24 && android.graphics.Color.blue(c) < 24
    }
}.getOrDefault(false)

/** A frame from further into the video: at 1 s, then a quarter and half way. */
private fun videoFrame(context: Context, media: Media, px: Int): Bitmap? {
    val retriever = android.media.MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, media.uri.toUri())
        var found: Bitmap? = null
        for (ms in listOf(1000L, media.duration / 4, media.duration / 2)) {
            val frame = retriever.getFrameAtTime(ms * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
            found = frame
            if (!isDark(frame)) break
        }
        found?.let {
            val scale = px.toFloat() / maxOf(it.width, it.height)
            if (scale >= 1f) it else Bitmap.createScaledBitmap(it, (it.width * scale).toInt().coerceAtLeast(1),
                (it.height * scale).toInt().coerceAtLeast(1), true)
        }
    } catch (e: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/** Android 10 can hand back a portrait video's thumbnail lying on its side, so turn it to match the video. */
private fun upright(context: Context, media: Media, b: Bitmap): Bitmap {
    if (b.width <= b.height) return b
    val retriever = android.media.MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, media.uri.toUri())
        fun read(key: Int) = retriever.extractMetadata(key)?.toIntOrNull() ?: 0
        val turn = read(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
        val codedWide = read(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) >
            read(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        if ((turn == 90 || turn == 270) && codedWide) {
            val matrix = android.graphics.Matrix().apply { postRotate(turn.toFloat()) }
            Bitmap.createBitmap(b, 0, 0, b.width, b.height, matrix, true)
        } else b
    } catch (e: Exception) {
        b
    } finally {
        runCatching { retriever.release() }
    }
}

/** The memory-cache key of a grid thumbnail, so a tile can look its picture up synchronously. */
fun thumbKey(m: Media, px: Int) = "thumb:${m.uri}:${m.size}:${m.dateTaken}:${m.width}x${m.height}:$px"

class ThumbKeyer : Keyer<Thumb> {
    override fun key(data: Thumb, options: Options) = thumbKey(data.media, data.px)
}

/** Items from the system Bin (Android 11+) are built by loadBin(): no bucket, and the folder name is "Bin". */
private fun Media.isTrashed() = bucketId == 0L && bucketName == "Bin"

/** A file on disk that can be read directly, or null. Trashed items often refuse a MediaStore thumbnail lookup. */
private fun Media.readableFile(): File? = path.takeIf { it.isNotEmpty() }?.let { File(it) }?.takeIf { it.isFile && it.canRead() }

private fun scaled(b: Bitmap, px: Int): Bitmap {
    val scale = px.toFloat() / maxOf(b.width, b.height)
    return if (scale >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * scale).toInt().coerceAtLeast(1),
        (b.height * scale).toInt().coerceAtLeast(1), true)
}

/**
 * Preview for an item in the Bin. It reads the file itself (path first, then the address) instead of asking
 * MediaStore, which returns nothing, or a black frame, for trashed videos.
 */
@android.annotation.SuppressLint("NewApi")
private fun trashedThumbnail(context: Context, media: Media, px: Int): Bitmap? {
    val file = media.readableFile()
    if (media.isVideo) {
        // Frames at 1 s, a quarter and half way; the first one that is not (almost) black wins
        fun frames(open: (android.media.MediaMetadataRetriever) -> Unit): Bitmap? {
            val retriever = android.media.MediaMetadataRetriever()
            return try {
                open(retriever)
                var found: Bitmap? = null
                for (ms in listOf(1000L, media.duration / 4, media.duration / 2, 0L)) {
                    val frame = retriever.getFrameAtTime(ms * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                    found = frame
                    if (!isDark(frame)) break
                }
                found?.let { scaled(it, px) }
            } catch (e: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
        val viaFile = file?.let { f -> frames { it.setDataSource(f.path) } }
        if (viaFile != null && !isDark(viaFile)) return viaFile
        val viaUri = frames { it.setDataSource(context, media.uri.toUri()) }
        if (viaUri != null && !isDark(viaUri)) return viaUri
        if (Build.VERSION.SDK_INT >= 29 && file != null) {
            runCatching { android.media.ThumbnailUtils.createVideoThumbnail(file, Size(px, px), null) }.getOrNull()?.let { return it }
        }
        return viaFile ?: viaUri
    }
    if (Build.VERSION.SDK_INT >= 29 && file != null) {
        runCatching { android.media.ThumbnailUtils.createImageThumbnail(file, Size(px, px), null) }.getOrNull()?.let { return it }
    }
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(media.uri.toUri())?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= px) sample *= 2
        context.contentResolver.openInputStream(media.uri.toUri())?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }.getOrNull()
}

private val slowDecodes = Semaphore(3)
// Read-ahead waits in its own line, so it never queues in front of a tile that is on screen
private val aheadDecodes = Semaphore(1)

class ThumbFetcher(private val context: Context, private val media: Media, private val px: Int, private val ahead: Boolean) : Fetcher {
    @Suppress("DEPRECATION")
    override suspend fun fetch(): FetchResult? {
        val cached = ThumbDisk.file(context, media, px)
        ThumbDisk.read(cached)?.let {
            // Reported as a memory hit so a cached tile appears at once, without the fade from grey
            return DrawableResult(BitmapDrawable(context.resources, it), isSampled = true, dataSource = DataSource.MEMORY_CACHE)
        }
        // Decoding an original is slow. It may never take every loader thread, so saved tiles are not stuck behind it.
        (if (ahead) aheadDecodes else slowDecodes).withPermit { return decode(cached) }
    }

    @android.annotation.SuppressLint("NewApi")
    @Suppress("DEPRECATION")
    private fun decode(cached: File): FetchResult? {
        val resolver = context.contentResolver
        val system = when {
            media.isTrashed() -> trashedThumbnail(context, media, px)
            Build.VERSION.SDK_INT >= 29 ->
                runCatching { resolver.loadThumbnail(media.uri.toUri(), Size(px, px), null) }.getOrNull()
            media.isVideo -> MediaStore.Video.Thumbnails.getThumbnail(
                resolver,
                media.id,
                MediaStore.Video.Thumbnails.MINI_KIND,
                null,
            )
            else -> MediaStore.Images.Thumbnails.getThumbnail(
                resolver,
                media.id,
                MediaStore.Images.Thumbnails.MINI_KIND,
                null,
            )
        }
        val better = if (media.isVideo && (system == null || isDark(system))) videoFrame(context, media, px) else null
        val found = better ?: system ?: return null
        val bitmap = if (media.isVideo) upright(context, media, found) else found
        ThumbDisk.write(cached, bitmap)
        return DrawableResult(
            drawable = BitmapDrawable(context.resources, bitmap),
            isSampled = true,
            dataSource = DataSource.DISK,
        )
    }

    class Factory : Fetcher.Factory<Thumb> {
        override fun create(data: Thumb, options: Options, imageLoader: ImageLoader) =
            ThumbFetcher(options.context, data.media, data.px, data.ahead)
    }
}
