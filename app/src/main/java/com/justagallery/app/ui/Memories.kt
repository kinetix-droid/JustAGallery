@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.justagallery.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.justagallery.app.data.Media
import com.justagallery.app.data.Memory
import com.justagallery.app.data.Prefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun yearsAgoLabel(years: Int) = if (years == 1) "1 year ago" else "$years years ago"

/**
 * The "On this day" row shown above the Photos grid: one card per year, with the cover photo, a "years ago" badge
 * and the item count. The close button hides it until tomorrow.
 */
@Composable
internal fun MemoriesRow(memories: List<Memory>, onOpen: (Int) -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("On this day", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Photos and videos from past years", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Action(Icons.Default.Close, "Hide memories for today") { onDismiss() }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(memories.size, key = { memories[it].year }) { index ->
                MemoryCard(memories[index]) { onOpen(index) }
            }
        }
    }
}

@Composable
private fun MemoryCard(memory: Memory, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.width(148.dp).height(196.dp).clip(shape)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
        .tactile(onClick = onClick).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        ThumbImage(memory.items.first(), Modifier.fillMaxSize(), px = 600)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xB3000000))))
        Text(yearsAgoLabel(memory.yearsAgo), Modifier.align(Alignment.TopStart).padding(10.dp).clip(CircleShape)
            .background(Color(0x99000000)).border(0.8.dp, Color.White.copy(alpha = 0.3f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 3.dp), color = Color.White, style = MaterialTheme.typography.labelMedium,
            maxLines = 1)
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text("${memory.year}", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(itemCount(memory.items.size), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** A photo or video of a memory with the year it came from, for the full-screen pager. */
private class Slide(val memory: Memory, val media: Media, val number: Int)

/**
 * Full-screen memories. Swipe through every item of every year, or let it play: each photo stays on screen for the
 * slideshow time from Settings. A video shows its cover with a play button that opens it in the video viewer of
 * your choice.
 */
@Composable
internal fun MemoriesViewer(memories: List<Memory>, start: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val slides = remember(memories) { memories.flatMap { m -> m.items.mapIndexed { i, item -> Slide(m, item, i + 1) } } }
    if (slides.isEmpty()) {
        SideEffect { onClose() }
        return
    }
    val first = remember(memories, start) {
        memories.take(start.coerceIn(0, memories.size)).sumOf { it.items.size }.coerceIn(0, slides.lastIndex)
    }
    val pager = rememberPagerState(first) { slides.size }
    var playing by remember { mutableStateOf(true) }
    var bars by remember { mutableStateOf(true) }
    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    // Moves on after the slideshow time; stops on the last item, and a swipe restarts the timer
    LaunchedEffect(playing, pager.currentPage) {
        if (!playing) return@LaunchedEffect
        delay(Prefs.seconds * 1000L)
        if (pager.currentPage < slides.lastIndex) pager.animateScrollToPage(pager.currentPage + 1) else playing = false
    }
    FullScreen(close, motion = motion) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { slides[it].media.uri }) { page ->
                val slide = slides[page]
                Box(Modifier.fillMaxSize().clickable { bars = !bars }, Alignment.Center) {
                    if (slide.media.isVideo) {
                        ThumbImage(slide.media, Modifier.fillMaxSize(), px = 720, scale = ContentScale.Fit)
                        Icon(Icons.Default.PlayCircle, "Play video", Modifier.size(72.dp).clickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW)
                                    .setDataAndType(Uri.parse(slide.media.uri), slide.media.mimeType)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                            }
                        }, tint = Color.White)
                    } else {
                        val request = remember(slide.media.uri) {
                            ImageRequest.Builder(context).data(Uri.parse(slide.media.uri)).size(1600).crossfade(true).build()
                        }
                        AsyncImage(request, slide.media.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                }
            }
            if (bars) {
                val current = slides[pager.currentPage.coerceIn(0, slides.lastIndex)]
                Box(Modifier.fillMaxWidth().align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
                    .statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Action(Icons.Default.Close, "Close", Color.White) { close() }
                        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                            Text("On this day • ${yearsAgoLabel(current.memory.yearsAgo)}", color = Color.White,
                                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${current.memory.year} • ${current.number} of ${current.memory.items.size}",
                                color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
                        }
                        Action(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            if (playing) "Pause slideshow" else "Play slideshow", Color.White) {
                            // Play again from the start when it has already reached the end
                            if (!playing && pager.currentPage == slides.lastIndex) scope.launch { pager.scrollToPage(0) }
                            playing = !playing
                        }
                        Action(Icons.Default.Share, "Share", Color.White) { share(context, listOf(current.media)) }
                    }
                }
                Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter).navBarSafe().padding(bottom = 16.dp), Alignment.Center) {
                    Text("${pager.currentPage + 1} / ${slides.size}", Modifier.clip(CircleShape).background(Color(0x99000000))
                        .padding(horizontal = 14.dp, vertical = 6.dp), color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
