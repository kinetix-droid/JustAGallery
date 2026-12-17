@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.justagallery.app.ui

import androidx.compose.foundation.border
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import com.justagallery.app.data.Media
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.justagallery.app.data.Prefs

/**
 * Virtual albums only remember which items belong to them; no file is copied or moved. With [uris] this adds them
 * to an album; with an empty set it just creates one.
 */
@Composable
fun AlbumPicker(uris: Set<String>, onClose: () -> Unit, onDone: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val clean = name.trim().replace("|", "")
    fun put(album: String) {
        Prefs.addToAlbum(album, uris)
        onDone()
    }
    GlassDialog(onClose,
        title = { Text(if (uris.isEmpty()) "New album" else "Add to album") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextField(name, { name = it }, singleLine = true, placeholder = { Text("Album name") })
                if (uris.isNotEmpty()) Prefs.virtualAlbums.keys.sorted().forEach { album ->
                    Text(album, Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { put(album) }.padding(vertical = 14.dp))
                }
            }
        },
        confirmButton = { TextButton({ put(clean) }, enabled = clean.isNotEmpty()) { Text("Create") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
}

internal class AlbumEntry(val id: String, val name: String, val items: List<Media>)

/** The albums as a two-dimensional grid, or as a single column of full-width cards. */
@Composable
internal fun AlbumsBody(
    entries: List<AlbumEntry>, list: Boolean, listState: LazyListState, gridState: LazyGridState,
    onOpen: (AlbumEntry) -> Unit
) {
    val around = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 112.dp)
    if (list) LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = around,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(entries, key = { it.id }, contentType = { "album" }) { AlbumCard(it, true, onOpen) }
    } else LazyVerticalGrid(GridCells.Adaptive(170.dp), Modifier.fillMaxSize(), state = gridState, contentPadding = around,
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(entries, key = { it.id }, contentType = { "album" }) { AlbumCard(it, false, onOpen) }
    }
}

@Composable
private fun AlbumCard(entry: AlbumEntry, row: Boolean, onOpen: (AlbumEntry) -> Unit) {
    val context = LocalContext.current
    val virtual = entry.id.startsWith("v:")
    val excluded = !virtual && Prefs.isExcluded(entry.id)
    val pinned = entry.id in Prefs.pinned
    val details = (if (virtual) "Virtual • " else if (excluded) "Excluded • " else "") +
        "${itemCount(entry.items.size)} • ${Formatter.formatShortFileSize(context, entry.items.sumOf { it.size })}"
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    val touch = Modifier.clip(shape).tactile(onLongClick = { menu = true }) { onOpen(entry) }
    val cover: @Composable (Modifier) -> Unit = { m ->
        val first = entry.items.firstOrNull()
        if (first != null) ThumbImage(first, m)
        else Box(m.background(MaterialTheme.colorScheme.surfaceContainerHighest))
    }
    Box {
        if (row) Row(touch.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            cover(Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(details, style = MaterialTheme.typography.bodySmall, color = muted)
            }
            if (pinned) Icon(Icons.Default.PushPin, "Pinned", tint = muted)
            Icon(Icons.Default.ChevronRight, null, tint = muted)
        } else Column(touch) {
            Box {
                cover(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape))
                Box(Modifier.matchParentSize().background(
                    Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0x80000000))))
                if (pinned) Icon(Icons.Default.PushPin, "Pinned",
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp), tint = Color.White)
            }
            Text(entry.name, Modifier.padding(start = 4.dp, top = 8.dp), style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(details, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(if (pinned) "Unpin" else "Pin to top") }, { menu = false; Prefs.togglePin(entry.id) })
            if (virtual) DropdownMenuItem({ Text("Delete album (files stay)") },
                { menu = false; Prefs.deleteAlbum(entry.name) })
            else DropdownMenuItem({ Text(if (excluded) "Include folder again" else "Exclude folder") }, {
                menu = false
                val first = entry.items.firstOrNull()
                val folderName = first?.bucketName ?: entry.name
                if (excluded) { Prefs.include(entry.id); Pill.show("Included '$folderName' again") }
                else if (first != null) { Prefs.hide("${first.bucketId}|${first.bucketName}"); Pill.show("Excluded '$folderName'") }
            })
        }
    }
}
