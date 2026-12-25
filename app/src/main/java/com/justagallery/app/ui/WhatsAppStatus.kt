@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("DEPRECATION")

package com.justagallery.app.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.justagallery.app.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** One status photo or video. [source] says which app it came from. */
internal class StatusFile(val uri: Uri, val name: String, val video: Boolean, val modified: Long, val source: String)

private const val WHATSAPP = "com.whatsapp"
private const val BUSINESS = "com.whatsapp.w4b"
private val photoTypes = setOf("jpg", "jpeg", "png", "webp", "gif")
private val videoTypes = setOf("mp4", "3gp", "mkv", "webm")

internal object WhatsAppStatuses {
    private fun kind(name: String): Int? {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) { in photoTypes -> 0; in videoTypes -> 1; else -> null }
    }

    /**
     * Android 10 and older, and Android 11+ phones where the folder is open to the app: plain folders. This reads the
     * old WhatsApp/Media/.Statuses location and the newer Android/media/<package>/... location, for both apps.
     */
    fun folders(): List<StatusFile> {
        val root = Environment.getExternalStorageDirectory()
        val places = listOf(
            "WhatsApp/Media/.Statuses" to "WhatsApp",
            "Android/media/com.whatsapp/WhatsApp/Media/.Statuses" to "WhatsApp",
            "WhatsApp Business/Media/.Statuses" to "WhatsApp Business",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses" to "WhatsApp Business"
        )
        return places.flatMap { (path, label) ->
            runCatching { File(root, path).listFiles().orEmpty().toList() }.getOrDefault(emptyList())
                .filter { it.isFile && it.canRead() && kind(it.name) != null }
                .map { StatusFile(Uri.fromFile(it), it.name, kind(it.name) == 1, it.lastModified(), label) }
        }
    }

    private class Doc(val id: String, val name: String, val mime: String, val modified: Long) {
        val dir get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
    }

    private fun children(context: Context, tree: Uri, parentId: String): List<Doc> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        return runCatching {
            context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
                val list = ArrayList<Doc>()
                while (c.moveToNext()) list.add(Doc(c.getString(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getLong(3)))
                list
            }
        }.getOrNull().orEmpty()
    }

    private fun nameOf(context: Context, tree: Uri, id: String): String = runCatching {
        context.contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, id),
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull().orEmpty()

    /** Looks for the .Statuses folder, only walking through folders WhatsApp itself uses, never the whole storage. */
    private fun findStatuses(context: Context, tree: Uri, id: String, depth: Int): String? {
        if (nameOf(context, tree, id) == ".Statuses") return id
        if (depth > 6) return null
        val ways = setOf("android", "media", "com.whatsapp", "com.whatsapp.w4b", "whatsapp", "whatsapp business")
        val folders = children(context, tree, id).filter { it.dir }
        folders.firstOrNull { it.name == ".Statuses" }?.let { return it.id }
        for (f in folders) if (f.name.lowercase(Locale.US) in ways) findStatuses(context, tree, f.id, depth + 1)?.let { return it }
        return null
    }

    /** Android 11+: the folder the user granted with the system folder picker. */
    fun fromTree(context: Context, tree: Uri, label: String): List<StatusFile> {
        val root = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return emptyList()
        val statuses = findStatuses(context, tree, root, 0) ?: return emptyList()
        return children(context, tree, statuses).filter { !it.dir && kind(it.name) != null }.map {
            StatusFile(DocumentsContract.buildDocumentUriUsingTree(tree, it.id), it.name, kind(it.name) == 1, it.modified, label)
        }
    }

    fun all(context: Context): List<StatusFile> {
        val found = ArrayList<StatusFile>()
        found += folders()
        Prefs.waTrees.forEach { (pkg, tree) ->
            found += runCatching { fromTree(context, Uri.parse(tree), if (pkg == BUSINESS) "WhatsApp Business" else "WhatsApp") }.getOrDefault(emptyList())
        }
        return found.distinctBy { it.name }.sortedByDescending { it.modified }
    }

    /** Copies one status into Pictures/JustAGallery/Statuses (videos fall back to Movies where Android requires it). */
    suspend fun save(context: Context, f: StatusFile): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val ext = f.name.substringAfterLast('.', "").lowercase(Locale.US)
            val mime = when (ext) {
                "png" -> "image/png"; "webp" -> "image/webp"; "gif" -> "image/gif"
                "mp4" -> "video/mp4"; "3gp" -> "video/3gpp"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"
                else -> "image/jpeg"
            }
            val resolver = context.contentResolver
            if (Build.VERSION.SDK_INT >= 29) {
                val collection = if (f.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                fun insert(path: String): Uri? = resolver.insert(collection, ContentValues().apply {
                    put("_display_name", f.name); put("mime_type", mime); put("relative_path", path); put("is_pending", 1)
                })
                val target = runCatching { insert("Pictures/JustAGallery/Statuses") }.getOrNull()
                    ?: (if (f.video) insert("Movies/JustAGallery/Statuses") else null) ?: error("Could not create the file")
                try {
                    checkNotNull(resolver.openOutputStream(target)).use { out ->
                        checkNotNull(resolver.openInputStream(f.uri)).use { it.copyTo(out) }
                    }
                    resolver.update(target, ContentValues().apply { put("is_pending", 0) }, null, null)
                } catch (e: Throwable) {
                    resolver.delete(target, null, null)
                    throw e
                }
            } else {
                val file = File(galleryFolder(sub = "Statuses"), f.name)
                checkNotNull(resolver.openInputStream(f.uri)).use { input -> file.outputStream().use { input.copyTo(it) } }
                scanIntoGallery(context, file, mime)
            }
            true
        }.getOrDefault(false)
    }
}

@Composable
private fun StatusThumb(f: StatusFile, modifier: Modifier) {
    val context = LocalContext.current
    if (!f.video) {
        AsyncImage(ImageRequest.Builder(context).data(f.uri).size(360).build(), null, modifier, contentScale = ContentScale.Crop)
    } else {
        val frame by produceState<Bitmap?>(null, f.uri) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val r = MediaMetadataRetriever()
                    try { r.setDataSource(context, f.uri); r.getFrameAtTime(0) } finally { r.release() }
                }.getOrNull()
            }
        }
        val bitmap = frame
        if (bitmap != null) Image(bitmap.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop)
        else Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh))
    }
}

private fun folderHint(pkg: String): Uri {
    val path = if (pkg == BUSINESS) "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses"
        else "Android/media/com.whatsapp/WhatsApp/Media/.Statuses"
    return DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$path")
}

/** View statuses WhatsApp has cached on the phone and save the ones you want with one tap. */
@Composable
internal fun WhatsAppStatusScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    var reload by remember { mutableIntStateOf(0) }
    var target by remember { mutableStateOf(WHATSAPP) }
    var saved by remember { mutableStateOf(emptySet<String>()) }
    var viewing by remember { mutableStateOf<StatusFile?>(null) }
    val items by produceState<List<StatusFile>?>(null, reload, Prefs.waTrees) {
        value = withContext(Dispatchers.IO) { WhatsAppStatuses.all(context) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            Prefs.setWaTree(target, tree.toString())
            reload++
        }
    }
    FullScreen(close, motion = motion) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { ScreenBar("WhatsApp Statuses", close, Modifier.statusBarsPadding()) }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (Build.VERSION.SDK_INT >= 30) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text("On Android 11 and newer, WhatsApp keeps statuses where apps cannot look without your permission. " +
                            "Choose the folder once and JustAGallery can read it. Nothing leaves your phone.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(WHATSAPP to "WhatsApp", BUSINESS to "WhatsApp Business").forEach { (pkg, label) ->
                                val linked = pkg in Prefs.waTrees
                                OutlinedButton({ target = pkg; picker.launch(folderHint(pkg)) }) {
                                    Text(if (linked) "$label: change folder" else "Connect $label", maxLines = 1)
                                }
                            }
                        }
                    }
                }
                val list = items
                when {
                    list == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    list.isEmpty() -> Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                        Text("No statuses found", style = MaterialTheme.typography.titleMedium)
                        Text(if (Build.VERSION.SDK_INT >= 30) "Open a status in WhatsApp first so it is stored, then connect the folder above and come back."
                            else "Open a status in WhatsApp first so it is stored, then come back.",
                            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton({ reload++ }) { Text("Refresh") }
                    }
                    else -> {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(itemCount(list.size), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            TextButton({
                                scope.launch {
                                    var done = 0
                                    for (f in list) if (f.uri.toString() !in saved && WhatsAppStatuses.save(context, f)) { saved = saved + f.uri.toString(); done++ }
                                    Pill.show("Saved $done to Pictures/JustAGallery/Statuses")
                                }
                            }) { Text("Save all") }
                        }
                        LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.weight(1f),
                            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 32.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(list, key = { it.uri.toString() }) { f ->
                                val done = f.uri.toString() in saved
                                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .semantics { contentDescription = if (f.video) "Status video" else "Status photo" }
                                    .clickable { viewing = f }) {
                                    StatusThumb(f, Modifier.fillMaxSize())
                                    if (f.video) Icon(Icons.Default.PlayArrow, null, Modifier.align(Alignment.Center), tint = Color.White)
                                    // 48 dp touch target around the round save button
                                    Box(Modifier.align(Alignment.BottomEnd).size(48.dp)
                                        .clickable(enabled = !done) {
                                            scope.launch {
                                                if (WhatsAppStatuses.save(context, f)) { saved = saved + f.uri.toString(); Pill.show("Saved to Pictures/JustAGallery/Statuses") }
                                                else Pill.show("Could not save this status")
                                            }
                                        }.padding(6.dp).clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.55f)), Alignment.Center) {
                                        Icon(if (done) Icons.Default.Check else Icons.Default.Download, if (done) "Saved" else "Save",
                                            Modifier.size(20.dp), tint = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    viewing?.let { f -> ExternalViewer(f.uri, if (f.video) "video/*" else "image/*") { viewing = null } }
}
