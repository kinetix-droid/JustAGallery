// Copyright (c) 2026 Kinetix Droid — JustAGallery (MIT License)
@file:OptIn(ExperimentalMaterial3Api::class)

package com.justagallery.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.justagallery.app.data.Media
import com.justagallery.app.ui.theme.Sapphire

/** Photo picker for Collage (2 to 9) and GIF (2 to 10). Videos are never listed. */
@Composable
internal fun CollagePicker(library: List<Media>, gif: Boolean, onClose: () -> Unit, onPicked: (List<Media>) -> Unit) {
    val limit = if (gif) 10 else 9
    val verb = if (gif) "Create GIF" else "Create Collage"
    val stills = remember(library) { library.filter { !it.isVideo } }
    val albums = remember(stills) { stills.groupBy { it.bucketId }.values.sortedByDescending { it.size } }
    var album by remember { mutableStateOf<Long?>(null) }
    var menu by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(emptyList<String>()) }
    val shown = remember(stills, album) { if (album == null) stills else stills.filter { it.bucketId == album } }
    val chosen = remember(stills, picked) {
        val byUri = stills.associateBy { it.uri }
        picked.mapNotNull { byUri[it] }
    }
    val tick = rememberHapticTick()
    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }

    fun toggle(uri: String) {
        when {
            uri in picked -> picked = picked - uri
            picked.size >= limit -> Pill.show("Maximum $limit photos reached")
            else -> { tick(); picked = picked + uri }
        }
    }

    FullScreen(close, motion = motion) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Action(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = close)
                Text("Select 2–$limit Photos (${chosen.size} / $limit)", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, maxLines = 2)
            }
            Box(Modifier.padding(horizontal = 16.dp)) {
                val name = albums.firstOrNull { it[0].bucketId == album }?.get(0)?.bucketName ?: "All Photos"
                AssistChip({ menu = true }, { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = { Icon(Icons.Default.ArrowDropDown, "Choose album") }, shape = CircleShape)
                AppDropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("All Photos (${stills.size})") }, { album = null; menu = false })
                    albums.forEach { list ->
                        DropdownMenuItem({ Text("${list[0].bucketName} (${list.size})") },
                            { album = list[0].bucketId; menu = false })
                    }
                }
            }
            LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.weight(1f), contentPadding = PaddingValues(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(shown, key = { it.uri }) { m ->
                    val number = picked.indexOf(m.uri) + 1
                    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).tactile { toggle(m.uri) }) {
                        ThumbImage(m, Modifier.fillMaxSize())
                        if (number > 0) {
                            Box(Modifier.fillMaxSize().background(Sapphire.copy(alpha = 0.28f))
                                .border(3.dp, Sapphire, RoundedCornerShape(10.dp)))
                            Box(Modifier.padding(6.dp).size(24.dp).clip(CircleShape).background(Sapphire), Alignment.Center) {
                                Text("$number", color = Color.White, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            CtaPill("$verb (${chosen.size}/$limit)", Modifier.fillMaxWidth().navBarSafe().padding(16.dp),
                enabled = chosen.size >= 2) { motion.close { onPicked(chosen) } }
        }
    }
}
