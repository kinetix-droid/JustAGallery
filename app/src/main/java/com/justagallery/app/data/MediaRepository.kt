package com.justagallery.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.yield
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Bundle
import android.os.SystemClock
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private fun canReadLocation(context: Context) = Build.VERSION.SDK_INT >= 29 &&
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

/** Android 10+ blanks a photo's location in normal reads. Use this address to read the file as it really is. */
fun originalUri(context: Context, uri: Uri): Uri =
    if (Build.VERSION.SDK_INT >= 29 && canReadLocation(context) && uri.authority == MediaStore.AUTHORITY)
        MediaStore.setRequireOriginal(uri) else uri

class MediaRepository(private val context: Context) {
    private val db = Room.databaseBuilder(context, GalleryDatabase::class.java, "gallery.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
        .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING).build()
    private val dao = db.dao()
    private val lock = Mutex()
    private val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    private val videos = MediaStore.Video.Media.EXTERNAL_CONTENT_URI

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Starts loading the saved list as soon as the app process starts, so the first screen already has it. */
    private val _loaded = MutableStateFlow(false)
    /** True once the saved list has been read from Room (even if it is empty), so screens can tell "loading" from "empty". */
    val loaded: StateFlow<Boolean> = _loaded
    val media: StateFlow<List<Media>> = dao.observe().onEach { _loaded.value = true }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())
    val favorites = dao.favorites()
    /** Camera model per item, filled in quietly after each scan. */
    val cameras: StateFlow<Map<String, String>> = dao.metas().map { rows -> rows.associate { it.uri to it.camera } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    /** Photos whose EXIF lens names the front camera. Feeds the Selfies filter, with no network and no extra scan. */
    val frontShots: StateFlow<Set<String>> = dao.metas()
        .map { rows -> rows.asSequence().filter { it.lens.contains("front", ignoreCase = true) }.map { it.uri }.toSet() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())
    private val indexing = Mutex()

    /** A one-off read straight from Room, for the home screen widget, which cannot wait on a flow. */
    suspend fun allMedia(): List<Media> = withContext(Dispatchers.IO) { dao.snapshot() }
    suspend fun favoriteUris(): Set<String> = withContext(Dispatchers.IO) { dao.favoriteUris().toSet() }

    /** Removes items from the cached list immediately, without waiting for the next scan. */
    suspend fun forget(uris: List<String>) = withContext(Dispatchers.IO) { uris.chunked(500).forEach { dao.delete(it) } }

    val permissions: Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun hasAccess() = permissions.any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    /** What to ask for now; empty when nothing is missing. */
    fun missingPermissions(): Array<String> {
        val location = if (Build.VERSION.SDK_INT >= 29 && !canReadLocation(context))
            arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION) else emptyArray()
        return if (hasAccess()) location else permissions + location
    }

    suspend fun setFavorite(uri: String, favorite: Boolean) {
        if (favorite) dao.addFavorite(Favorite(uri)) else dao.removeFavorite(Favorite(uri))
    }

    private var lastStart = 0L

    /** Calls that queue up behind a running scan share one follow-up scan instead of each scanning everything. */
    suspend fun sync() {
        val requested = SystemClock.elapsedRealtime()
        lock.withLock {
            if (lastStart >= requested) return
            lastStart = SystemClock.elapsedRealtime()
            scanAndStore()
        }
    }

    /** Writes only what changed. A failed scan keeps the cache. */
    private suspend fun scanAndStore() {
        withContext(Dispatchers.IO) {
            if (!hasAccess()) return@withContext
            // Pass 1: the newest items, so a fresh install fills the grid quickly
            if (Build.VERSION.SDK_INT >= 26) {
                runCatching { scan(images, false, 100) + scan(videos, true, 100) }.getOrNull()?.let { dao.upsert(it) }
            }
            val fresh = runCatching { scan(images, false) + scan(videos, true) }
                .getOrNull() ?: return@withContext
            db.withTransaction {
                val old = dao.snapshot().associateBy { it.uri }
                dao.upsert(fresh.filter { old[it.uri] != it })
                (old.keys - fresh.map { it.uri }.toSet()).chunked(500).forEach { dao.delete(it) }
            }
            dao.pruneMeta()
        }
        // Runs on its own, so it never holds up the next scan
        if (indexing.tryLock()) scope.launch { try { indexCameras() } finally { indexing.unlock() } }
    }

    /** Reads the camera model and lens of photos not yet indexed, a small batch at a time, so search can find a camera. */
    private suspend fun indexCameras() {
        while (true) {
            val batch = dao.unindexed(200)
            if (batch.isEmpty()) return
            val rows = batch.map { uri ->
                yield()
                val (model, lens) = runCatching {
                    context.contentResolver.openInputStream(Uri.parse(uri))?.use {
                        val exif = android.media.ExifInterface(it)
                        exif.getAttribute(android.media.ExifInterface.TAG_MODEL).orEmpty().trim() to
                            exif.getAttribute("LensModel").orEmpty().trim()
                    }
                }.getOrNull() ?: ("" to "")
                Meta(uri, model, lens) // an empty model is stored too, so the file is not read again
            }
            dao.putMeta(rows)
        }
    }

    private fun scan(collection: Uri, video: Boolean, limit: Int = 0): List<Media> {
        val columns = mutableListOf("_id", "_data", "_display_name", "mime_type", "datetaken",
            "date_added", "_size", "bucket_id", "bucket_display_name", "width", "height")
        // Index 11: a video's length, or a photo's EXIF turn (so a portrait photo stored sideways reports its shown shape)
        columns += if (video) "duration" else "orientation"
        val cursor = checkNotNull(
            if (Build.VERSION.SDK_INT >= 26) {
                context.contentResolver.query(collection, columns.toTypedArray(), Bundle().apply {
                    if (limit > 0) {
                        putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "date_added DESC")
                        putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
                    }
                }, null)
            } else {
                context.contentResolver.query(collection, columns.toTypedArray(), null, null, if (limit > 0) "date_added DESC LIMIT $limit" else null)
            }
        )
        return cursor.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val turned = !video && c.getInt(11) % 180 != 0
                    add(Media(
                        uri = ContentUris.withAppendedId(collection, id).toString(),
                        id = id,
                        path = c.getString(1).orEmpty(),
                        name = c.getString(2).orEmpty(),
                        mimeType = c.getString(3) ?: if (video) "video/*" else "image/*",
                        isVideo = video,
                        dateTaken = c.getLong(4).takeIf { it > 0 } ?: (c.getLong(5) * 1000),
                        duration = if (video) c.getLong(11) else 0,
                        size = c.getLong(6),
                        bucketId = c.getLong(7),
                        bucketName = c.getString(8) ?: "Other",
                        width = if (turned) c.getInt(10) else c.getInt(9),
                        height = if (turned) c.getInt(9) else c.getInt(10)
                    ))
                }
            }
        }
    }

    fun changes() = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        context.contentResolver.registerContentObserver(images, true, observer)
        context.contentResolver.registerContentObserver(videos, true, observer)
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }
}
