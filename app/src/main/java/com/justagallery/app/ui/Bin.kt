@file:android.annotation.SuppressLint("NewApi")

package com.justagallery.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
    val empty: (List<Media>) -> Unit
)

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
    var hidden by remember { mutableStateOf(prefs.getStringSet("uris", emptySet())!!.toSet()) }
    var asked by remember { mutableStateOf<Pair<Ask, List<Media>>?>(null) }
    var deleting by remember { mutableStateOf(emptyList<Media>()) }
    val system = systemRequest(onDone)
    val modern = Build.VERSION.SDK_INT >= 30

    fun save(value: Set<String>) {
        hidden = value
        prefs.edit().putStringSet("uris", value).apply()
    }
    fun uris(items: List<Media>) = items.map { Uri.parse(it.uri) }

    // Android 11+: the system confirms the permanent delete
    val deleteRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) scope.launch {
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
            onDeleted(gone.map { it.uri })
            save(hidden - gone.map { it.uri }.toSet())
            onDone()
        } else Toast.makeText(context, "Storage permission is needed to delete. Nothing was deleted.", Toast.LENGTH_LONG).show()
    }

    fun run(ask: Ask, items: List<Media>) {
        when (ask) {
            Ask.BIN ->
                if (modern) system(MediaStore.createTrashRequest(context.contentResolver, uris(items), true))
                else { save(hidden + items.map { it.uri }); onDone() }
            Ask.RESTORE ->
                if (modern) system(MediaStore.createTrashRequest(context.contentResolver, uris(items), false))
                else { save(hidden - items.map { it.uri }.toSet()); onDone() }
            Ask.DELETE, Ask.EMPTY -> {
                deleting = items
                if (modern) deleteRequest.launch(IntentSenderRequest.Builder(
                    MediaStore.createDeleteRequest(context.contentResolver, uris(items)).intentSender).build())
                else permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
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
                    Ask.BIN -> (if (modern) "Android deletes Bin items automatically after about 30 days."
                        else "On this Android version, items stay in the Bin until you delete them.") +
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

    return Bin(
        hidden = if (modern) emptySet() else hidden,
        toBin = { asked = Ask.BIN to it },
        restore = { asked = Ask.RESTORE to it },
        delete = { asked = Ask.DELETE to it },
        empty = { if (it.isNotEmpty()) asked = Ask.EMPTY to it }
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
