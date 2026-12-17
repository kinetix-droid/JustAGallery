@file:OptIn(ExperimentalMaterial3Api::class)

package com.justagallery.app.ui

import android.content.Context
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.justagallery.app.data.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

private const val LARGE = 50_000_000L

private fun sha256(context: Context, uri: String): String? = runCatching {
    val digest = MessageDigest.getInstance("SHA-256")
    checkNotNull(context.contentResolver.openInputStream(Uri.parse(uri))).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}.getOrNull()

/** Exact duplicates (same size, then same SHA-256) and large files. Everything runs on the device. */
@Composable
fun CleanupScreen(items: List<Media>, bin: Bin, onClose: () -> Unit) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val hashes = remember { ConcurrentHashMap<String, String>() }
    var progress by remember { mutableStateOf("Comparing files…") }
    val groups by produceState<List<List<Media>>?>(null, items) {
        value = withContext(Dispatchers.IO) {
            val candidates = items.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }.flatten()
            val hashed = ArrayList<Pair<String, Media>>()
            candidates.forEachIndexed { i, m ->
                ensureActive()
                progress = "Comparing ${i + 1} of ${candidates.size}…"
                val key = "${m.uri}|${m.size}"
                val hash = hashes[key] ?: sha256(context, m.uri)?.also { hashes[key] = it }
                if (hash != null) hashed.add(hash to m)
            }
            hashed.groupBy({ it.first }, { it.second }).values.filter { it.size > 1 }
                .map { group -> group.sortedBy { it.dateTaken } }
                .sortedByDescending { it[0].size * (it.size - 1) }
        }
    }
    val large = remember(items) { items.filter { it.size >= LARGE }.sortedByDescending { it.size } }
    var tab by remember { mutableIntStateOf(0) }
    var extra by remember { mutableStateOf(emptySet<String>()) }
    var videos by remember { mutableStateOf(emptySet<String>()) }
    // The oldest copy of each set is kept by default
    LaunchedEffect(groups) { extra = groups.orEmpty().flatMap { it.drop(1) }.map { it.uri }.toSet() }
    val chosen = if (tab == 0) groups.orEmpty().flatten().filter { it.uri in extra } else large.filter { it.uri in videos }

    @Composable
    fun Line(m: Media, on: Boolean, toggle: () -> Unit) {
        Row(Modifier.fillMaxWidth().clickable(onClick = toggle).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            ThumbImage(m, Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(m.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${m.bucketName} • ${size(m.size)}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Checkbox(on, { toggle() })
        }
    }

    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    FullScreen(close, motion = motion) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                ScreenBar("Cleanup", close, Modifier.statusBarsPadding())
            },
            bottomBar = {
                // Appears as soon as anything is ticked, above the system navigation buttons
                if (chosen.isNotEmpty()) Box(Modifier.fillMaxWidth().navBarSafe()
                    .padding(horizontal = 16.dp, vertical = 10.dp), Alignment.Center) {
                    LiquidGlassSurface(Modifier.widthIn(max = 560.dp).fillMaxWidth().riseIn(), RoundedCornerShape(24.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            TactileButton({ bin.toBin(chosen) }, Modifier.fillMaxWidth()) {
                                Text("Move ${itemCount(chosen.size)} (${size(chosen.sumOf { it.size })}) to Bin")
                            }
                            Text("Space is freed once the Bin is emptied.", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        listOf("Duplicates", "Large files").forEachIndexed { i, label ->
                            SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, 2),
                                modifier = Modifier.heightIn(min = 48.dp)) { Text(label, maxLines = 1, softWrap = false) }
                        }
                    }
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                        if (tab == 0) {
                            val sets = groups
                            if (sets == null) item { Text(progress, Modifier.padding(vertical = 24.dp)) }
                            else if (sets.isEmpty()) item { Text("No duplicates found. Your library is tidy.", Modifier.padding(vertical = 24.dp)) }
                            else sets.forEach { group ->
                                item(key = "set:" + group[0].uri) {
                                    Text("${group.size} copies • ${size(group[0].size)} each", Modifier.padding(top = 14.dp, bottom = 2.dp),
                                        style = MaterialTheme.typography.titleSmall)
                                }
                                items(group, key = { it.uri }, contentType = { it.isVideo }) { m ->
                                    Line(m, m.uri in extra) {
                                        when {
                                            m.uri in extra -> extra = extra - m.uri
                                            group.count { it.uri !in extra } > 1 -> extra = extra + m.uri
                                            else -> Toast.makeText(context, "One copy always stays", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        } else {
                            if (large.isEmpty()) item { Text("No large files. Nothing over 50 MB.", Modifier.padding(vertical = 24.dp)) }
                            items(large, key = { it.uri }, contentType = { it.isVideo }) { m ->
                                Line(m, m.uri in videos) { videos = if (m.uri in videos) videos - m.uri else videos + m.uri }
                            }
                        }
                    }
                }
            }
        }
    }
}
