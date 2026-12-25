@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.justagallery.app.ui

import android.net.Uri
import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import com.justagallery.app.ui.theme.Sapphire
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.justagallery.app.data.Media
import com.justagallery.app.data.Prefs
import com.justagallery.app.data.gridThumbPx
import java.text.DateFormat
import java.util.Date

/** What TalkBack says for a tile: "Video, 0:18, 20 Dec 2026, favorite". */
private fun tileDescription(m: Media, favorite: Boolean): String = buildString {
    append(when {
        m.isVideo -> if (m.duration > 0) "Video, ${clock(m.duration)}" else "Video"
        m.mimeType == "image/gif" -> "Animated image"
        else -> "Photo"
    })
    if (m.dateTaken > 0) append(", ").append(java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(m.dateTaken)))
    if (favorite) append(", favorite")
}

private val SmokedFill = Color(0x9E000000) // black at 0.62
private val SmokedRim = Color(0x26FFFFFF) // white at 0.15
private val TileShape = RoundedCornerShape(10.dp) // one shape for every tile: nothing is allocated per cell while scrolling

/** One photo or video, as a square tile or (with [list]) a row. Used by Photos, folders and the Bin. */
@Composable
internal fun MediaTile(
    m: Media, on: Boolean, selecting: Boolean, list: Boolean, onToggle: () -> Unit,
    /** Width / height for the masonry layout; null keeps the tile square. */
    aspect: Float? = null,
    /** A stack badge such as "Burst • 6", drawn at the bottom right. */
    badge: String? = null,
    /** Why a search found this photo, e.g. "Matched text in image", drawn at the bottom left. */
    note: String? = null,
    /** Draws the small heart for a favorite, top right. */
    favorite: Boolean = false,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    // The pick animation exists only while selecting, so a scrolling tile carries no animation state
    val scale = if (selecting || on) animateFloatAsState(if (on) 0.94f else 1f, flagshipSpring(), label = "pick") else null
    val tick = rememberHapticTick()
    val shape = TileShape
    val source = remember { MutableInteractionSource() }
    val touch = (if (scale == null) Modifier else Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value })
        .clip(shape)
        .then(if (on) Modifier.border(2.dp, Sapphire, shape) else Modifier)
        .semantics(mergeDescendants = true) {
            // Built only when TalkBack (or another service) asks, so scrolling never pays for it
            contentDescription = tileDescription(m, favorite)
            if (selecting) {
                selected = on
                stateDescription = if (on) "Selected" else "Not selected"
            }
        }
        .combinedClickable(source, LocalIndication.current, onClickLabel = if (selecting) "Select" else "Open",
            onLongClickLabel = "Select", onLongClick = { tick(); onToggle() }, onClick = onClick)
    val fit = ContentScale.Crop // always fills the tile edge to edge: no grey letterbox bars

    val picture: @Composable (Modifier) -> Unit = { frame ->
        Box(frame.then(if (list) Modifier.clip(shape) else Modifier).background(MaterialTheme.colorScheme.surfaceContainer)) {
            if (Prefs.animateGifs && m.mimeType == "image/gif") {
                val px = gridThumbPx(Prefs.columns)
                val request = remember(m.uri, px) { ImageRequest.Builder(context).data(Uri.parse(m.uri)).size(px).build() }
                AsyncImage(request, m.name, Modifier.fillMaxSize(), contentScale = fit)
            } else ThumbImage(m, Modifier.fillMaxSize(), scale = fit)
            // Every badge is a smoked pill: black at 0.62, a 1.dp white 0.15 rim and white text. Colours are file-level
            // constants, so a tile allocates no brushes while it scrolls.
            if (!list && m.isVideo && m.duration > 0) Row(
                Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(CircleShape)
                    .background(SmokedFill).border(1.dp, SmokedRim, CircleShape)
                    .padding(start = 5.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(13.dp), tint = Color.White)
                Text(clock(m.duration), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
            if (!list && badge != null) Text(badge, Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(CircleShape)
                .background(SmokedFill).border(1.dp, SmokedRim, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            if (!list && note != null) Text(note, Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(8.dp))
                .background(SmokedFill).border(1.dp, SmokedRim, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                color = Color.White, fontSize = 9.sp, lineHeight = 11.sp, maxLines = 2)
            if (!list && favorite && !selecting) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp)
                .clip(CircleShape).background(SmokedFill).border(1.dp, SmokedRim, CircleShape), Alignment.Center) {
                Icon(Icons.Default.Favorite, null, Modifier.size(13.dp), tint = Color.White)
            }
            if (on) Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp)
                .clip(CircleShape).background(Sapphire).border(1.5.dp, Color.White, CircleShape), Alignment.Center) {
                Icon(Icons.Default.Check, null, Modifier.size(14.dp), tint = Color.White)
            } else if (selecting) Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp)
                .clip(CircleShape).background(SmokedFill).border(1.5.dp, Color.White, CircleShape))
        }
    }

    if (!list) picture(Modifier.aspectRatio(aspect ?: 1f).then(touch))
    else Row(touch.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        picture(Modifier.size(64.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(m.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            val parts = listOfNotNull(
                m.dateTaken.takeIf { it > 0 }?.let { DateFormat.getDateInstance().format(Date(it)) },
                Formatter.formatShortFileSize(context, m.size),
                m.duration.takeIf { m.isVideo && it > 0 }?.let { clock(it) })
            Text(parts.joinToString(" • "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            (note ?: badge)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
        }
    }
}

/** A photo's natural shape for the masonry grid, kept between a tall 0.65 and a wide 1.6 so no tile is extreme. */
internal fun tileAspect(m: Media): Float =
    if (m.width > 0 && m.height > 0) (m.width.toFloat() / m.height).coerceIn(0.65f, 1.6f) else 1f
