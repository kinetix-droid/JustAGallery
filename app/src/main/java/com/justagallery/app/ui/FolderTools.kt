@file:android.annotation.SuppressLint("NewApi")

package com.justagallery.app.ui

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.justagallery.app.data.originalUri
import com.justagallery.app.data.relativeDir
import com.justagallery.app.data.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Copies one item and checks the copy is complete. The original is never touched here. */
private fun copyOne(context: Context, m: Media, target: String): Boolean {
    val resolver = context.contentResolver
    val source = originalUri(context, Uri.parse(m.uri))
    val dir = if (m.isVideo && target.startsWith("Pictures")) "Movies" + target.removePrefix("Pictures") else target
    val base = if (m.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val values = ContentValues().apply {
        put("_display_name", m.name)
        put("mime_type", m.mimeType)
        put("relative_path", dir)
        put("is_pending", 1)
    }
    val out = resolver.insert(base, values) ?: return false
    return try {
        val expected = resolver.openAssetFileDescriptor(source, "r")?.use { it.length } ?: -1L
        val written = checkNotNull(resolver.openInputStream(source)).use { input ->
            checkNotNull(resolver.openOutputStream(out)).use { input.copyTo(it) }
        }
        resolver.update(out, ContentValues().apply { put("is_pending", 0) }, null, null)
        val stored = resolver.openAssetFileDescriptor(out, "r")?.use { it.length } ?: -1L
        check(written > 0 && stored == written && (expected < 0 || expected == written))
        true
    } catch (e: Throwable) {
        resolver.delete(out, null, null)
        false
    }
}

/** [mode]: null = closed, false = Copy, true = Move. Move removes originals only after the copy is verified. */
@Composable
fun FolderActions(chosen: List<Media>, all: List<Media>, mode: Boolean?, onClose: () -> Unit, onDone: () -> Unit) {
    if (Build.VERSION.SDK_INT < 29) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    val removeOriginals = rememberRemoveOriginals(onDone)
    // Primary storage only: the path after /storage/emulated/0/ is the MediaStore relative path
    val targets = remember(all) {
        all.groupBy { it.bucketId }.mapNotNull { (_, list) ->
            relativeDir(list[0].path)
                .takeIf { it.startsWith("Pictures") || it.startsWith("DCIM") }
                ?.let { FolderTarget(list[0].bucketName, it, list) }
        }.distinctBy { it.path }.sortedBy { it.name.lowercase() }
    }

    fun run(target: String) {
        val isMove = mode == true
        onClose()
        name = ""
        filter = ""
        creating = false
        scope.launch {
            val copied = withContext(Dispatchers.IO) { chosen.filter { copyOne(context, it, target) } }
            when {
                copied.isEmpty() -> { say("Nothing was copied, so nothing was removed"); onDone() }
                !isMove -> { say("Copied ${copied.size} of ${chosen.size}"); onDone() }
                else -> {
                    if (copied.size < chosen.size) say("Only ${copied.size} of ${chosen.size} copied; the rest stay where they are")
                    removeOriginals(copied)
                }
            }
        }
    }

    if (mode != null) GlassSheetDialog(onClose) {
        val shown = remember(targets, filter) { targets.filter { it.name.contains(filter.trim(), ignoreCase = true) } }
        val clean = name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "")
        Column(Modifier.padding(top = 24.dp, bottom = 8.dp)) {
            Text(if (mode) "Move to" else "Copy to", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.headlineSmall)
            Text(itemCount(chosen.size), Modifier.padding(horizontal = 24.dp, vertical = 2.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Instant filter, only worth showing when there is more than one folder to choose from
            if (targets.size > 1) OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                singleLine = true, placeholder = { Text("Search folders") },
                leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(16.dp))
            LazyColumn(Modifier.heightIn(max = 380.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // The "+ Create new folder" card is always first
                item(key = "create") {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                        .clickable(enabled = !creating) { creating = true }.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary),
                                Alignment.Center) {
                                Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.onPrimary)
                            }
                            Text("+ Create new folder", Modifier.padding(start = 14.dp), style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        if (creating) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(name, { name = it }, Modifier.weight(1f), singleLine = true,
                                placeholder = { Text("Folder name") }, shape = RoundedCornerShape(14.dp))
                            Spacer(Modifier.width(8.dp))
                            Button({ run("Pictures/$clean") }, enabled = clean.isNotEmpty()) { Text("Create", maxLines = 1) }
                        }
                    }
                }
                items(shown, key = { it.path }) { folder ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { run(folder.path) }.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        ThumbImage(folder.items[0], Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)))
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(folder.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(itemCount(folder.items.size), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (shown.isEmpty() && targets.isNotEmpty()) item(key = "none") {
                    Text("No folder matches \"${filter.trim()}\"", Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                TextButton({ onClose(); filter = ""; name = ""; creating = false }) { Text("Cancel") }
            }
        }
    }
}

private class FolderTarget(val name: String, val path: String, val items: List<Media>)
