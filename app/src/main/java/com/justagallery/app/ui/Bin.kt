@file:android.annotation.SuppressLint("NewApi")

package com.justagallery.app.ui

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.MediaStore
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import com.justagallery.app.ui.theme.Sapphire
import com.justagallery.app.ui.theme.Danger
import androidx.compose.ui.Alignment
import com.justagallery.app.data.Prefs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.justagallery.app.data.Media
import kotlinx.coroutines.*

class Bin(
    val hidden: Set<String>,
    val toBin: (List<Media>) -> Unit,
    val restore: (List<Media>) -> Unit,
    val delete: (List<Media>) -> Unit,
    /** Permanently deletes everything in the Bin after one confirmation. */
    val empty: (List<Media>) -> Unit,
    /** Deletes what has outlived the Bin retention setting. Called once when the app opens. */
    val purge: (List<Media>) -> Unit
)

/** When each item went into the Bin, kept by the app so the 15, 30 and 90 day settings can be honoured. */
internal object BinClock {
    private const val DAY = 86_400_000L
    private fun prefs(c: Context) = c.getSharedPreferences("bin", Context.MODE_PRIVATE)

    fun stamp(c: Context, uris: Collection<String>) {
        val now = System.currentTimeMillis()
        val e = prefs(c).edit()
        uris.forEach { e.putLong("t:$it", now) }
        e.apply()
    }

    fun forget(c: Context, uris: Collection<String>) {
        val e = prefs(c).edit()
        uris.forEach { e.remove("t:$it") }
        e.apply()
    }

    fun trashedAt(c: Context, uri: String): Long = prefs(c).getLong("t:$uri", 0L)

    /** Android 11+: items put in the Bin by other apps carry only their expiry (30 days out), so the entry time is worked back. */
    fun systemTimes(c: Context): Map<String, Long> {
        if (Build.VERSION.SDK_INT < 30) return emptyMap()
        val out = HashMap<String, Long>()
        runCatching {
            val extras = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }
            c.contentResolver.query(MediaStore.Files.getContentUri("external"),
                arrayOf("_id", "media_type", "date_expires", "date_modified"), extras, null)?.use { q ->
                while (q.moveToNext()) {
                    val collection = if (q.getInt(1) == 3) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    val expires = q.getLong(2)
                    out[ContentUris.withAppendedId(collection, q.getLong(0)).toString()] =
                        if (expires > 0) expires * 1000 - 30 * DAY else q.getLong(3) * 1000
                }
            }
        }
        return out
    }

    /** Android keeps its own Bin items 30 days. For a longer setting, push the expiry out where the app is allowed to. */
    fun extend(c: Context, uris: Collection<String>) {
        if (Build.VERSION.SDK_INT < 30) return
        val extras = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
        val expiry = System.currentTimeMillis() / 1000 + 30 * 86_400L
        uris.forEach {
            runCatching { c.contentResolver.update(Uri.parse(it), ContentValues().apply { put("date_expires", expiry) }, extras) }
        }
    }

    /** Deletes without asking when Android lets this app (items it owns); false when a confirmation is needed. */
    fun deleteQuietly(c: Context, uri: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 30) c.contentResolver.delete(Uri.parse(uri),
            Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }) > 0
        else c.contentResolver.delete(Uri.parse(uri), null, null) > 0
    }.getOrDefault(false)
}

/** The line at the top of the Bin that says how long things are kept. */
@Composable
internal fun BinRetentionBanner() {
    val days = Prefs.binDays
    val modern = Build.VERSION.SDK_INT >= 30
    val text = if (days == 0) {
        "Auto-delete is off. Items stay in the Bin until you delete them." +
            if (modern) " Items other apps put here may still be removed by Android after about 30 days." else ""
    } else {
        "Items are deleted automatically after $days days in the Bin." +
            if (modern && days > 30) " Items other apps put here may be removed sooner, after about 30 days." else ""
    }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Schedule, null, Modifier.size(18.dp))
            Text(text, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private enum class Ask { BIN, RESTORE, DELETE, EMPTY }

/**
 * Every action asks first. Android 11+ uses the system Bin; older versions hide items inside the app.
 * [onDeleted] runs after a permanent delete, before the items could show up in Photos again.
 */
@Composable
fun rememberBin(onDone: () -> Unit, onDeleted: suspend (List<String>) -> Unit): Bin {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("bin", Context.MODE_PRIVATE) }
    var hidden by remember { mutableStateOf(prefs.getStringSet("uris", emptySet()).orEmpty().toSet()) }
    var asked by remember { mutableStateOf<Pair<Ask, List<Media>>?>(null) }
    var deleting by remember { mutableStateOf(emptyList<Media>()) }
    var pendingTrash by remember { mutableStateOf(emptyList<String>()) }
    var pendingTrashItems by remember { mutableStateOf(emptyList<Media>()) }
    var undoBin by remember { mutableStateOf(emptyList<Media>()) }
    var expiredAsk by remember { mutableStateOf(emptyList<Media>()) }
    val modern = Build.VERSION.SDK_INT >= 30
    val system = systemRequest {
        val trashed = pendingTrash
        if (trashed.isNotEmpty()) {
            pendingTrash = emptyList()
            BinClock.stamp(context, trashed)
            if (modern && (Prefs.binDays > 30 || Prefs.binDays == 0)) scope.launch(Dispatchers.IO) { BinClock.extend(context, trashed) }
            val moved = pendingTrashItems
            pendingTrashItems = emptyList()
            if (moved.isNotEmpty()) Pill.show("Moved ${itemCount(moved.size)} to Bin", "Undo") { undoBin = moved }
        }
        onDone()
    }

    fun save(value: Set<String>) {
        hidden = value
        prefs.edit().putStringSet("uris", value).apply()
    }
    fun uris(items: List<Media>) = items.map { Uri.parse(it.uri) }

    // Android 11+: the system confirms the permanent delete
    val deleteRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) scope.launch {
            BinClock.forget(context, deleting.map { it.uri })
            onDeleted(deleting.map { it.uri })
            onDone()
        }
    }
    // Android 10: needs storage permission, then deletes directly
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scope.launch {
            val gone = withContext(Dispatchers.IO) {
                deleting.filter {
                    runCatching { context.contentResolver.delete(Uri.parse(it.uri), null, null) }.getOrDefault(0) > 0
                }
            }
            if (gone.size < deleting.size) Toast.makeText(context, "Some files could not be deleted", Toast.LENGTH_LONG).show()
            // Drop them from the gallery list first, then from the Bin list, so they never flash back into Photos
            BinClock.forget(context, gone.map { it.uri })
            onDeleted(gone.map { it.uri })
            save(hidden - gone.map { it.uri }.toSet())
            onDone()
        } else Toast.makeText(context, "Storage permission is needed to delete. Nothing was deleted.", Toast.LENGTH_LONG).show()
    }

    fun run(ask: Ask, items: List<Media>) {
        when (ask) {
            Ask.BIN ->
                if (modern) {
                    pendingTrash = items.map { it.uri }; pendingTrashItems = items
                    system(MediaStore.createTrashRequest(context.contentResolver, uris(items), true))
                } else {
                    BinClock.stamp(context, items.map { it.uri }); save(hidden + items.map { it.uri }); onDone()
                    Pill.show("Moved ${itemCount(items.size)} to Bin", "Undo") { undoBin = items }
                }
            Ask.RESTORE -> {
                BinClock.forget(context, items.map { it.uri })
                if (modern) system(MediaStore.createTrashRequest(context.contentResolver, uris(items), false))
                else { save(hidden - items.map { it.uri }.toSet()); onDone() }
            }
            Ask.DELETE, Ask.EMPTY -> {
                deleting = items
                if (modern) deleteRequest.launch(IntentSenderRequest.Builder(
                    MediaStore.createDeleteRequest(context.contentResolver, uris(items)).intentSender).build())
                else permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }

    // "Undo" on the Moved-to-Bin message restores at once, with no second question
    if (undoBin.isNotEmpty()) {
        val items = undoBin
        LaunchedEffect(items) { undoBin = emptyList(); run(Ask.RESTORE, items) }
    }

    asked?.let { (ask, items) -> key(ask) {
        val total = items.sumOf { it.size }
        val count = "${itemCount(items.size)} (${Formatter.formatShortFileSize(context, total)})"
        val size = Formatter.formatShortFileSize(context, total)
        GlassDialog(
            onDismissRequest = { asked = null },
            title = {
                Text(when (ask) {
                    Ask.BIN -> "Move $count to Bin?"
                    Ask.RESTORE -> "Restore ${itemCount(items.size)} to Photos?"
                    Ask.DELETE -> if (items.size == 1) "Delete permanently?" else "Permanently delete $count?"
                    Ask.EMPTY -> "Empty Bin?"
                })
            },
            text = {
                Text(when (ask) {
                    Ask.BIN -> (if (Prefs.binDays == 0) "Auto-delete is off, so items stay in the Bin until you delete them."
                        else "Items are deleted automatically after ${Prefs.binDays} days in the Bin.") +
                        (if (total > 25_000_000) "\n\nThis includes large files." else "")
                    Ask.RESTORE -> "They will appear in Photos again."
                    Ask.DELETE -> if (items.size == 1) "This item ($size) cannot be recovered from the Bin."
                        else "This cannot be undone."
                    Ask.EMPTY -> "Permanently delete all ${itemCount(items.size)} ($size)? This cannot be undone."
                })
            },
            // Nothing happens until this button is tapped. The question is cleared first so it cannot show twice.
            confirmButton = {
                val red = ask == Ask.DELETE || ask == Ask.EMPTY
                TextButton({ asked = null; run(ask, items) },
                    colors = if (red) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        else ButtonDefaults.textButtonColors()) {
                    Text(when (ask) { Ask.BIN -> "Move to Bin"; Ask.RESTORE -> "Restore"; Ask.DELETE -> "Delete permanently"
                        Ask.EMPTY -> "Empty Bin" }, maxLines = 1)
                }
            },
            dismissButton = { TextButton({ asked = null }) { Text("Cancel") } }
        )
    } }

    expiredAsk.takeIf { it.isNotEmpty() }?.let { items ->
        GlassDialog(
            onDismissRequest = { expiredAsk = emptyList() },
            title = { Text("Delete old Bin items?") },
            text = { Text("${itemCount(items.size)} in the Bin ${if (items.size == 1) "has" else "have"} been there longer than " +
                "${Prefs.binDays} days. Android needs your OK to delete them for good.") },
            confirmButton = {
                TextButton({ expiredAsk = emptyList(); run(Ask.DELETE, items) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
            },
            dismissButton = { TextButton({ expiredAsk = emptyList() }) { Text("Keep for now") } }
        )
    }

    return Bin(
        hidden = if (modern) emptySet() else hidden,
        toBin = { asked = Ask.BIN to it },
        restore = { asked = Ask.RESTORE to it },
        delete = { asked = Ask.DELETE to it },
        empty = { if (it.isNotEmpty()) asked = Ask.EMPTY to it },
        purge = { items ->
            val days = Prefs.binDays
            if (items.isNotEmpty()) scope.launch {
                val old = withContext(Dispatchers.IO) {
                    if (modern && (days > 30 || days == 0)) BinClock.extend(context, items.map { it.uri })
                    if (days == 0) emptyList() else {
                        val system = BinClock.systemTimes(context)
                        val now = System.currentTimeMillis()
                        items.filter { m ->
                            val at = BinClock.trashedAt(context, m.uri).takeIf { it > 0 } ?: system[m.uri]
                            at != null && now - at > days * 86_400_000L
                        }
                    }
                }
                if (old.isNotEmpty()) {
                    val (gone, left) = withContext(Dispatchers.IO) { old.partition { BinClock.deleteQuietly(context, it.uri) } }
                    if (gone.isNotEmpty()) {
                        BinClock.forget(context, gone.map { it.uri })
                        onDeleted(gone.map { it.uri })
                        save(hidden - gone.map { it.uri }.toSet())
                        onDone()
                    }
                    if (left.isNotEmpty()) expiredAsk = left
                }
            }
        }
    )
}

/** A tap opens the preview. Only a long press, or the Select button (which sets [selecting]), selects. */
@Composable
internal fun BinGrid(
    items: List<Media>, picked: Set<String>, selecting: Boolean, state: LazyGridState, cells: GridCells,
    list: Boolean, onToggle: (String) -> Unit, onOpen: (Int) -> Unit
) {
    LazyVerticalGrid(cells, Modifier.fillMaxSize(), state = state,
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 100.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(items, key = { _, m -> m.uri }, contentType = { _, m -> m.isVideo }) { index, m ->
            MediaTile(m, m.uri in picked, selecting, list, onToggle = { onToggle(m.uri) }) {
                if (selecting) onToggle(m.uri) else onOpen(index)
            }
        }
    }
}

/** Restore and Delete Permanently side by side, or stacked on a narrow phone so neither label is ever cut off. */
@Composable
internal fun BinPillRow(restoreLabel: String, onRestore: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth >= 400.dp) androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            CtaPill(restoreLabel, Modifier.weight(1f).heightIn(min = 52.dp), Sapphire, Icons.Default.Refresh, onClick = onRestore)
            CtaPill("Delete Permanently", Modifier.weight(1f).heightIn(min = 52.dp), Danger, Icons.Default.Delete, onClick = onDelete)
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CtaPill(restoreLabel, Modifier.fillMaxWidth().heightIn(min = 48.dp), Sapphire, Icons.Default.Refresh, onClick = onRestore)
            CtaPill("Delete Permanently", Modifier.fillMaxWidth().heightIn(min = 48.dp), Danger, Icons.Default.Delete, onClick = onDelete)
        }
    }
}

/** Bin selection dock: a solid cobalt Restore (N) pill and a solid red Delete Permanently pill. */
@Composable
internal fun BinActionPills(count: Int, onRestore: () -> Unit, onDelete: () -> Unit) {
    BinPillRow("Restore ($count)", onRestore, onDelete,
        Modifier.riseIn().navBarSafe().padding(horizontal = 16.dp, vertical = 10.dp))
}
