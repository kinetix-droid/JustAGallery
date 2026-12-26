// Copyright (c) 2026 Kinetix Droid — JustAGallery (MIT License)
package com.justagallery.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BorderOuter
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.ui.graphics.vector.ImageVector
import com.justagallery.app.ui.theme.Sapphire
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.justagallery.app.data.Media
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// Offline collage maker. Pure Android Canvas, no library.

/** Shape of the finished picture: [ratio] is width / height. */
internal enum class CollageAspect(val label: String, val ratio: Float) {
    Square("1:1", 1f), Portrait("4:5", 4f / 5f), Story("9:16", 9f / 16f), Wide("16:9", 16f / 9f)
}

private fun box(l: Float, t: Float, r: Float, b: Float) = floatArrayOf(l, t, r, b)

private fun grid(cols: Int, rows: Int) = List(cols * rows) { i ->
    val c = i % cols
    val r = i / cols
    box(c / cols.toFloat(), r / rows.toFloat(), (c + 1) / cols.toFloat(), (r + 1) / rows.toFloat())
}

/** Cells as fractions (left, top, right, bottom) of the picture, so every layout suits every aspect ratio. */
internal enum class CollageLayout(val label: String, val cells: List<FloatArray>) {
    Vertical2("2-Vertical", listOf(box(0f, 0f, .5f, 1f), box(.5f, 0f, 1f, 1f))),
    Horizontal2("2-Horizontal", listOf(box(0f, 0f, 1f, .5f), box(0f, .5f, 1f, 1f))),
    Grid3("3-Grid", listOf(box(0f, 0f, 1f, .6f), box(0f, .6f, .5f, 1f), box(.5f, .6f, 1f, 1f))),
    Hero3("3-Hero Left", listOf(box(0f, 0f, .6f, 1f), box(.6f, 0f, 1f, .5f), box(.6f, .5f, 1f, 1f))),
    Grid4("4-Grid", grid(2, 2)),
    Magazine4("4-Magazine", listOf(box(0f, 0f, .6f, .62f), box(.6f, 0f, 1f, .31f), box(.6f, .31f, 1f, .62f), box(0f, .62f, 1f, 1f))),
    Mosaic5("5-Mosaic", listOf(box(0f, 0f, .6f, .5f), box(.6f, 0f, 1f, .5f),
        box(0f, .5f, 1f / 3, 1f), box(1f / 3, .5f, 2f / 3, 1f), box(2f / 3, .5f, 1f, 1f))),
    Grid6("6-Grid", grid(3, 2)),
    Grid9("9-Grid", grid(3, 3));

    val slots get() = cells.size
}

/** Frame behind and around the photos: one colour, or a diagonal gradient when there are several. */
internal enum class CollageFrame(val label: String, vararg val colors: Int) {
    White("Pure White", 0xFFFFFFFF.toInt()),
    Oled("True OLED Black", 0xFF000000.toInt()),
    Obsidian("Obsidian Slate", 0xFF131926.toInt()),
    Alabaster("Warm Alabaster", 0xFFF3EEE4.toInt()),
    Gold("Champagne Gold", 0xFFE8D48A.toInt(), 0xFFD4AF37.toInt(), 0xFFB48F2A.toInt()),
    Sapphire("Sapphire Gradient", 0xFF1E3A8A.toInt(), 0xFF3B82F6.toInt(), 0xFF60A5FA.toInt());

    fun brush(): Brush = if (colors.size == 1) SolidColor(Color(colors[0])) else Brush.linearGradient(colors.map { Color(it) })
}

/** Zoom (1 to 4) and pan (-1 to 1, as a share of the spare room) of one photo inside its cell. */
internal data class CellView(val zoom: Float = 1f, val panX: Float = 0f, val panY: Float = 0f)

/** Everything that decides how the collage looks. [order] lists which photo sits in each cell. */
internal class CollageSpec(
    val layout: CollageLayout, val aspect: CollageAspect, val spacing: Float, val margin: Float, val radius: Float,
    val frame: CollageFrame, val order: List<Int>, val views: Map<Int, CellView>
)

/** The layout that fits this many photos best. */
internal fun defaultLayout(count: Int) = when {
    count <= 2 -> CollageLayout.Vertical2
    count == 3 -> CollageLayout.Hero3
    count == 4 -> CollageLayout.Grid4
    count == 5 -> CollageLayout.Mosaic5
    count <= 8 -> CollageLayout.Grid6
    else -> CollageLayout.Grid9
}

private fun gapFor(spacing: Float, width: Float) = spacing * 0.04f * width
private fun marginFor(margin: Float, width: Float) = margin * 0.08f * width

/** Cell rectangles in pixels: [margin] around the whole picture, [gap] between neighbouring cells. */
internal fun collageCells(layout: CollageLayout, w: Float, h: Float, gap: Float, margin: Float): List<RectF> {
    val aw = w - 2 * margin
    val ah = h - 2 * margin
    val half = gap / 2f
    return layout.cells.map { c ->
        RectF(
            margin + c[0] * aw + (if (c[0] > 0.001f) half else 0f),
            margin + c[1] * ah + (if (c[1] > 0.001f) half else 0f),
            margin + c[2] * aw - (if (c[2] < 0.999f) half else 0f),
            margin + c[3] * ah - (if (c[3] < 0.999f) half else 0f)
        )
    }
}

private fun fillFrame(canvas: Canvas, frame: CollageFrame, w: Int, h: Int) {
    if (frame.colors.size == 1) { canvas.drawColor(frame.colors[0]); return }
    val paint = Paint().apply {
        shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), frame.colors, null, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
}

/**
 * Draws the collage. [load] returns a photo no bigger than the asked edge (or null when it cannot be read); that
 * cell is then left as plain frame. Cells without a photo stay empty.
 */
internal suspend fun renderCollage(
    uris: List<String>, spec: CollageSpec, width: Int,
    recycle: Boolean = false, load: suspend (uri: String, edge: Int) -> Bitmap?
): Bitmap {
    val height = (width / spec.aspect.ratio).toInt()
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    fillFrame(canvas, spec.frame, width, height)
    val rects = collageCells(spec.layout, width.toFloat(), height.toFloat(),
        gapFor(spec.spacing, width.toFloat()), marginFor(spec.margin, width.toFloat()))
    val corner = spec.radius * 0.08f * width
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    rects.forEachIndexed { i, cell ->
        val index = spec.order.getOrNull(i) ?: return@forEachIndexed
        val uri = uris.getOrNull(index) ?: return@forEachIndexed
        val view = spec.views[index] ?: CellView()
        val edge = (maxOf(cell.width(), cell.height()) * view.zoom).toInt().coerceIn(64, 3000)
        val photo = load(uri, edge) ?: return@forEachIndexed
        // Cover the cell, then zoom in; pan moves the visible window within the spare room
        val scale = maxOf(cell.width() / photo.width, cell.height() / photo.height) * view.zoom
        val shownW = cell.width() / scale
        val shownH = cell.height() / scale
        val left = (photo.width - shownW) * (0.5f + view.panX.coerceIn(-1f, 1f) * 0.5f)
        val top = (photo.height - shownH) * (0.5f + view.panY.coerceIn(-1f, 1f) * 0.5f)
        val matrix = Matrix().apply { setRectToRect(RectF(left, top, left + shownW, top + shownH), cell, Matrix.ScaleToFit.FILL) }
        paint.shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { it.setLocalMatrix(matrix) }
        canvas.drawRoundRect(cell, corner, corner, paint)
        paint.shader = null
        if (recycle) photo.recycle()
    }
    return out
}

/** Everything the studio can undo, in one immutable value. [order] lists which photo sits in each cell. */
private data class CollageState(
    val layout: CollageLayout, val aspect: CollageAspect, val spacing: Float, val margin: Float, val radius: Float,
    val frame: CollageFrame, val order: List<Int>, val views: Map<Int, CellView>
) {
    fun spec() = CollageSpec(layout, aspect, spacing, margin, radius, frame, order, views)
}

private enum class CollageTab(val label: String, val icon: ImageVector) {
    Layout("Layout", Icons.Default.GridView), Border("Border", Icons.Default.BorderOuter),
    Ratio("Ratio", Icons.Default.AspectRatio), Background("Background", Icons.Default.Palette),
    Swap("Swap", Icons.Default.SwapHoriz)
}

/** The sliders are drawn on a nominal 360 dp wide canvas, so the readout is a real size in dp. */
private fun dpReadout(value: Float, factor: Float) = "${(value * factor * 360f).roundToInt()} dp"

/** Handle positions of a selected cell: four corners, then the middle of top, right, bottom and left edges. */
private fun handlePoints(r: RectF): List<Offset> = listOf(
    Offset(r.left, r.top), Offset(r.right, r.top), Offset(r.left, r.bottom), Offset(r.right, r.bottom),
    Offset(r.centerX(), r.top), Offset(r.right, r.centerY()), Offset(r.centerX(), r.bottom), Offset(r.left, r.centerY()))

/**
 * Collage Studio. Top bar (Back, title, Undo, Redo, Save), an interactive canvas and a five-tab tool dock.
 * Canvas: tap a photo to select it (cobalt outline with handles), tap another to swap. Pinch and drag zoom and
 * move the selected photo inside its cell; a corner handle zooms it, an edge handle moves it along that edge.
 */
@Composable
internal fun CollageStudio(picked: List<Media>, onClose: () -> Unit, onSaved: () -> Unit) {
    // Photos only: a video cannot be a collage cell, so any that reach the studio are dropped here as well
    val items = remember(picked) { picked.filter { !it.isVideo } }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uris = remember(items) { items.map { it.uri } }
    var state by remember(items) {
        mutableStateOf(CollageState(defaultLayout(items.size), CollageAspect.Square, 0.4f, 0.25f, 0.4f,
            CollageFrame.White, uris.indices.toList(), emptyMap()))
    }
    val undoStack = remember(items) { mutableStateListOf<CollageState>() }
    val redoStack = remember(items) { mutableStateListOf<CollageState>() }
    var open by remember { mutableStateOf(false) } // a slider or gesture is in progress: it is one undo step
    var selected by remember { mutableIntStateOf(-1) }
    var tab by remember { mutableStateOf(CollageTab.Layout) }
    var saving by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val gate = rememberWriteGate()
    // Photos decoded for the preview are kept, so moving a slider never reads a file again
    val cache = remember { ConcurrentHashMap<String, Bitmap>() }

    fun begin() {
        if (open) return
        undoStack.add(state)
        if (undoStack.size > 60) undoStack.removeAt(0)
        redoStack.clear()
        open = true
    }
    fun end() { open = false }
    fun change(next: CollageState) { begin(); state = next }
    fun commit(next: CollageState) { begin(); state = next; end() }
    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(state)
        state = undoStack.removeAt(undoStack.lastIndex)
        selected = -1; open = false
    }
    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(state)
        state = redoStack.removeAt(redoStack.lastIndex)
        selected = -1; open = false
    }
    fun tapCell(hit: Int) {
        val s = state
        when {
            hit !in s.order.indices -> selected = -1
            selected < 0 -> selected = hit
            selected == hit -> selected = -1
            else -> {
                val next = s.order.toMutableList()
                val keep = next[selected]
                next[selected] = next[hit]
                next[hit] = keep
                commit(s.copy(order = next))
                selected = -1
            }
        }
    }

    val preview by produceState<Bitmap?>(null, state) {
        val current = state.spec()
        delay(30) // a drag restarts this, so only the latest value is drawn
        value = withContext(Dispatchers.Default) {
            renderCollage(uris, current, 900) { uri, _ ->
                cache[uri] ?: decodePhoto(context, uri, 1100)?.also { cache[uri] = it }
            }
        }
    }
    DisposableEffect(cache) { onDispose { cache.clear() } } // up to nine decoded photos must not outlive the studio
    val motion = rememberPageMotion()
    fun save() {
        if (saving) return
        saving = true
        val finalState = state
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap = renderCollage(uris, finalState.spec(), if (finalState.aspect == CollageAspect.Story) 1600 else 2000,
                        recycle = true) { uri, edge -> decodePhoto(context, uri, edge) }
                    saveJpegToGallery(context, bitmap, "Collage")
                }.isSuccess
            }
            Toast.makeText(context, if (ok) "Saved collage to Pictures/JustAGallery" else "Couldn't save the collage",
                Toast.LENGTH_SHORT).show()
            saving = false
            if (ok) motion.close(onSaved)
        }
    }
    val close: () -> Unit = {
        if (!saving) {
            if (undoStack.isNotEmpty()) discard = true else motion.close(onClose)
        }
    }

    FullScreen(close, motion = motion) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
            Column(Modifier.fillMaxSize().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                // Top bar: Back, title, Undo, Redo, solid cobalt Save
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Action(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = close)
                    Text("Collage", Modifier.weight(1f).padding(horizontal = 4.dp), style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val ink = LocalContentColor.current
                    Action(Icons.AutoMirrored.Filled.Undo, "Undo", ink.copy(alpha = if (undoStack.isNotEmpty()) 1f else 0.35f)) { undo() }
                    Action(Icons.AutoMirrored.Filled.Redo, "Redo", ink.copy(alpha = if (redoStack.isNotEmpty()) 1f else 0.35f)) { redo() }
                    CtaPill("Save", Modifier.padding(start = 4.dp, end = 12.dp).heightIn(min = 48.dp), enabled = preview != null,
                        busy = saving) { gate { save() } }
                }
                // Interactive canvas
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
                    val ratio = state.aspect.ratio
                    val boxH = minOf(maxHeight, maxWidth / ratio)
                    Box(Modifier.size(boxH * ratio, boxH).clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) {
                        preview?.let {
                            Image(it.asImageBitmap(), "Collage preview", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        } ?: CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                        ComposeCanvas(Modifier.fillMaxSize().pointerInput(Unit) {
                            val slop = viewConfiguration.touchSlop
                            val reach = 26.dp.toPx()
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val w = size.width.toFloat()
                                val h = size.height.toFloat()
                                val first = state
                                val cells = collageCells(first.layout, w, h, gapFor(first.spacing, w), marginFor(first.margin, w))
                                // A touch that starts on a handle of the selected cell drags that handle
                                var handle = -1
                                if (selected in cells.indices) {
                                    val points = handlePoints(cells[selected])
                                    val near = points.indices.minByOrNull { (points[it] - down.position).getDistance() } ?: 0
                                    if ((points[near] - down.position).getDistance() <= reach) handle = near
                                }
                                var moved = false
                                var total = Offset.Zero
                                var pinched = false
                                do {
                                    val event = awaitPointerEvent()
                                    val fingers = event.changes.count { it.pressed }
                                    if (fingers >= 2) pinched = true
                                    val s = state
                                    val index = selected
                                    val cell = cells.getOrNull(index)
                                    val photo = s.order.getOrNull(index)
                                    if (handle >= 0 && cell != null && photo != null) {
                                        val d = event.changes.first().positionChange()
                                        if (d != Offset.Zero) {
                                            moved = true
                                            val v = s.views[photo] ?: CellView()
                                            val next = if (handle < 4) {
                                                // Corner: dragging away from the centre zooms in, towards it zooms out
                                                val dx = if (handle % 2 == 0) -1f else 1f
                                                val dy = if (handle < 2) -1f else 1f
                                                val grow = (d.x * dx + d.y * dy) / 2f
                                                v.copy(zoom = (v.zoom * (1f + grow / (maxOf(cell.width(), cell.height()) * 0.6f))).coerceIn(1f, 4f))
                                            } else when (handle) {
                                                4, 6 -> v.copy(panY = (v.panY - d.y / (cell.height() / 2f)).coerceIn(-1f, 1f))
                                                else -> v.copy(panX = (v.panX - d.x / (cell.width() / 2f)).coerceIn(-1f, 1f))
                                            }
                                            change(s.copy(views = s.views + (photo to next)))
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    } else {
                                        val pan = event.calculatePan()
                                        val zoom = event.calculateZoom()
                                        total += pan
                                        if (!moved && (total.getDistance() > slop || (pinched && zoom != 1f))) moved = true
                                        if (moved && cell != null && photo != null) {
                                            val v = s.views[photo] ?: CellView()
                                            // Dragging right shows more of the photo's left side, so the pan runs the other way
                                            val next = CellView(
                                                (v.zoom * zoom).coerceIn(1f, 4f),
                                                (v.panX - pan.x / (cell.width() / 2f)).coerceIn(-1f, 1f),
                                                (v.panY - pan.y / (cell.height() / 2f)).coerceIn(-1f, 1f))
                                            change(s.copy(views = s.views + (photo to next)))
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                                end()
                                if (!moved && handle < 0) {
                                    tapCell(cells.indexOfFirst { it.contains(down.position.x, down.position.y) })
                                }
                            }
                        }) {
                            val s = state
                            val cells = collageCells(s.layout, size.width, size.height, gapFor(s.spacing, size.width), marginFor(s.margin, size.width))
                            cells.getOrNull(selected)?.let { r ->
                                drawRoundRect(Sapphire, Offset(r.left, r.top), Size(r.width(), r.height()),
                                    androidx.compose.ui.geometry.CornerRadius(s.radius * 0.08f * size.width),
                                    style = Stroke(3.dp.toPx()))
                                handlePoints(r).forEach { p ->
                                    drawCircle(Color.White, 7.dp.toPx(), p)
                                    drawCircle(Sapphire, 7.dp.toPx(), p, style = Stroke(2.dp.toPx()))
                                }
                            }
                        }
                    }
                }
                // Tool dock: the open tab's controls, then the five tabs
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().navBarSafe().padding(horizontal = 8.dp).padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 132.dp).glass(RoundedCornerShape(24.dp)).padding(12.dp), Alignment.Center) {
                        when (tab) {
                            CollageTab.Layout -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CollageLayout.entries.forEach { option ->
                                    LayoutChip(option, state.layout == option) { commit(state.copy(layout = option)); selected = -1 }
                                }
                            }
                            CollageTab.Border -> Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                                StudioSlider("Border", state.spacing, dpReadout(state.spacing, 0.04f), { change(state.copy(spacing = it)) }, { end() })
                                StudioSlider("Outer Margin", state.margin, dpReadout(state.margin, 0.08f), { change(state.copy(margin = it)) }, { end() })
                                StudioSlider("Corner Radius", state.radius, dpReadout(state.radius, 0.08f), { change(state.copy(radius = it)) }, { end() })
                            }
                            CollageTab.Ratio -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CollageAspect.entries.forEach { option ->
                                    ChoicePill(option.label, state.aspect == option, Modifier.weight(1f)) { commit(state.copy(aspect = option)) }
                                }
                            }
                            CollageTab.Background -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CollageFrame.entries.forEach { option ->
                                    val on = state.frame == option
                                    Column(Modifier.width(78.dp).clip(RoundedCornerShape(14.dp)).tactile { commit(state.copy(frame = option)) }.padding(vertical = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Box(Modifier.size(44.dp).clip(CircleShape).background(option.brush())
                                            .border(if (on) 3.dp else 1.dp, if (on) Sapphire else MaterialTheme.colorScheme.outlineVariant, CircleShape))
                                        Text(option.label, style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 2, lineHeight = 13.sp)
                                    }
                                }
                            }
                            CollageTab.Swap -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(if (selected < 0) "Tap two photos to swap them. You can also tap them on the canvas."
                                    else "Now tap the photo to swap with.", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    state.order.take(state.layout.slots).forEachIndexed { cell, photo ->
                                        val on = selected == cell
                                        Box(Modifier.size(60.dp).clip(RoundedCornerShape(12.dp))
                                            .border(if (on) 3.dp else 1.dp, if (on) Sapphire else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                            .tactile { tapCell(cell) }) {
                                            items.getOrNull(photo)?.let { ThumbImage(it, Modifier.fillMaxSize()) }
                                            Text("${cell + 1}", Modifier.align(Alignment.BottomStart).padding(4.dp).clip(CircleShape)
                                                .background(Color(0x9E000000)).padding(horizontal = 6.dp), color = Color.White,
                                                style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    LiquidGlassSurface(Modifier.fillMaxWidth(), CircleShape) {
                        Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            CollageTab.entries.forEach { option ->
                                val on = tab == option
                                val tint = if (on) Color.White else MaterialTheme.colorScheme.onSurface.copy(alpha = glassInk)
                                Column(Modifier.weight(1f).clip(CircleShape).background(if (on) Sapphire else Color.Transparent)
                                    .tactile { tab = option }.heightIn(min = 52.dp).padding(vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                    Icon(option.icon, null, Modifier.size(20.dp), tint = tint)
                                    Text(option.label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1, softWrap = false,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (discard) GlassDialog({ discard = false },
            confirmButton = { TextButton({ discard = false; motion.close(onClose) }) { Text("Discard", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            dismissButton = { TextButton({ discard = false }) { Text("Keep editing", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            title = { Text("Discard collage?") }, text = { Text("Your original photos stay as they are.") })
    }
}

@Composable
private fun StudioSlider(label: String, value: Float, readout: String, onChange: (Float) -> Unit, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(104.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Slider(value, onChange, Modifier.weight(1f).semantics { contentDescription = label; stateDescription = readout },
            valueRange = 0f..1f, onValueChangeFinished = onDone,
            colors = SliderDefaults.colors(thumbColor = Sapphire, activeTrackColor = Sapphire))
        Text(readout, Modifier.width(56.dp), style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.End,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** A ratio pill: solid Electric Sapphire with white text when active. */
@Composable
internal fun ChoicePill(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (on) Sapphire else MaterialTheme.colorScheme.surfaceContainerHigh)
        .border(1.dp, if (on) Sapphire else MaterialTheme.colorScheme.outlineVariant, CircleShape).tactile(onClick = onClick),
        Alignment.Center) {
        Text(label, color = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** A small drawing of the layout above its name, so "Vertical" and "Horizontal" are clear at a glance. */
@Composable
private fun LayoutChip(layout: CollageLayout, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val ink = if (on) Sapphire else MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.width(88.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .border(if (on) 2.dp else 1.dp, if (on) Sapphire else MaterialTheme.colorScheme.outlineVariant, shape)
        .tactile(onClick = onClick).padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ComposeCanvas(Modifier.size(40.dp)) {
            val inset = 1.5f.dp.toPx()
            layout.cells.forEach { c ->
                drawRect(ink, Offset(c[0] * size.width + inset, c[1] * size.height + inset),
                    Size((c[2] - c[0]) * size.width - 2 * inset, (c[3] - c[1]) * size.height - 2 * inset))
            }
        }
        Text(layout.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}
