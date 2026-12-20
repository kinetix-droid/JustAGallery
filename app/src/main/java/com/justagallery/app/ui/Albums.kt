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
import coil.compose.AsyncImage
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.justagallery.app.data.Prefs
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import com.justagallery.app.ui.theme.CardTint
import com.justagallery.app.ui.theme.ShortcutTints
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Gif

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
        confirmButton = { TextButton({ put(clean) }, enabled = clean.isNotEmpty()) { Text("Create", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        dismissButton = { TextButton(onClose) { Text("Cancel", maxLines = 1, overflow = TextOverflow.Ellipsis) } })
}

internal class AlbumEntry(val id: String, val name: String, val items: List<Media>)

/** The albums as a two-dimensional grid, or as a single column of full-width cards. */
@Composable
internal fun AlbumsBody(
    entries: List<AlbumEntry>, list: Boolean, listState: LazyListState, gridState: LazyGridState,
    footer: (@Composable () -> Unit)? = null, onOpen: (AlbumEntry) -> Unit
) {
    val around = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 128.dp + bottomBarInset())
    // Two columns on phones, as many 190 dp cards as fit on a tablet
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    if (list) LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = around,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(entries, key = { it.id }, contentType = { "album" }) { AlbumCard(it, true, onOpen) }
        if (footer != null) item(key = "utilities", contentType = "utilities") { footer() }
    } else LazyVerticalGrid(if (wide) GridCells.Adaptive(190.dp) else GridCells.Fixed(2), Modifier.fillMaxSize(),
        state = gridState, contentPadding = around,
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(entries, key = { it.id }, contentType = { "album" }) { AlbumCard(it, false, onOpen) }
        if (footer != null) item(key = "utilities", span = { GridItemSpan(maxLineSpan) }, contentType = "utilities") { footer() }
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
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(details, style = MaterialTheme.typography.bodySmall, color = muted)
            }
            if (pinned) Icon(Icons.Default.PushPin, "Pinned", tint = muted)
            Icon(Icons.Default.ChevronRight, null, tint = muted)
        } else Column(touch.cardSurface(shape)) {
            Box {
                cover(Modifier.fillMaxWidth().aspectRatio(1.15f))
                if (pinned) Icon(Icons.Default.PushPin, "Pinned",
                    Modifier.align(Alignment.TopEnd).padding(8.dp).clip(CircleShape).background(Color(0x9E000000))
                        .padding(5.dp).size(14.dp), tint = Color.White)
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(entry.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(details, style = MaterialTheme.typography.bodySmall, color = muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        AppDropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(if (pinned) "Unpin" else "Pin to top") }, { menu = false; Prefs.togglePin(entry.id) })
            if (virtual) DropdownMenuItem({ Text("Remove album (keeps photos)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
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

/** One row of the Utilities list: a round colour badge, a title, one line of detail and a chevron. */
@Composable
private fun UtilityRow(title: String, subtitle: String, icon: ImageVector, tint: CardTint, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).tactile(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(tint.badge), Alignment.Center) {
            Icon(icon, null, Modifier.size(21.dp), tint = Color.White)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The clean Utilities list under the album cards: Favorites, Locked Vault, Trash Bin, Collage & Tools and more. */
@Composable
internal fun UtilitiesList(
    favoriteCount: Int, binCount: Int, showVault: Boolean, showBin: Boolean, showStatuses: Boolean,
    onFavorites: () -> Unit, onVault: () -> Unit, onBin: () -> Unit, onTools: () -> Unit,
    onCleanup: () -> Unit, onStatuses: () -> Unit
) {
    val rows = buildList<@Composable () -> Unit> {
        add { UtilityRow("Favorites", itemCount(favoriteCount), Icons.Default.Favorite, ShortcutTints.Favorites, onFavorites) }
        if (showVault) add { UtilityRow("Locked Vault", "PIN protected", Icons.Default.Lock, ShortcutTints.Vault, onVault) }
        if (showBin) add { UtilityRow("Trash Bin", itemCount(binCount), Icons.Default.Delete, ShortcutTints.Bin, onBin) }
        add { UtilityRow("Collage & Tools", "Collage, GIF maker", Icons.Default.Dashboard, ShortcutTints.Tools, onTools) }
        add { UtilityRow("Cleanup", "Free up space", Icons.Default.CleaningServices, ShortcutTints.Cleanup, onCleanup) }
        if (showStatuses) add { UtilityRow("WhatsApp Statuses", "Save photos & videos", Icons.Default.Chat, ShortcutTints.Status, onStatuses) }
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text("Utilities", Modifier.padding(start = 4.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
        Column(Modifier.fillMaxWidth().cardSurface(RoundedCornerShape(20.dp))) {
            rows.forEachIndexed { i, row ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 68.dp), color = MaterialTheme.colorScheme.outlineVariant)
                row()
            }
        }
    }
}

/** What "Collage & Tools" offers. Both start by choosing photos, so they take you to Photos in selection mode. */
@Composable
internal fun ToolsDialog(onClose: () -> Unit, onPick: (String) -> Unit) {
    GlassDialog(onClose, confirmButton = { TextButton(onClose) { Text("Close", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        title = { Text("Collage & Tools") },
        text = {
            Column {
                UtilityRow("Create collage", "Join 2 to 9 photos in a layout", Icons.Default.Dashboard, ShortcutTints.Tools) { onPick("collage") }
                UtilityRow("Create GIF", "Turn 2 to 15 photos into an animation", Icons.Default.Gif, ShortcutTints.Cleanup) { onPick("gif") }
            }
        })
}
