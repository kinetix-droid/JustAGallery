// Copyright (c) 2026 Kinetix Droid — JustAGallery (MIT License)
package com.justagallery.app.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.horizontalScroll
import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.justagallery.app.data.Media
import com.justagallery.app.data.Thumb
import com.justagallery.app.ui.theme.DarkContainerHigh
import com.justagallery.app.ui.theme.DarkOnBackground
import com.justagallery.app.ui.theme.DarkOnPrimary
import com.justagallery.app.ui.theme.Sapphire
import com.justagallery.app.ui.theme.SapphireBright
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.Brush as Shade

/** The photo canvas is pure black in every theme, so colours are judged against true black. */
private val EditorCanvas = Color.Black
/** Fill of active tools and the Save Copy pill: white sits on it (4.65:1). */
private val Accent = Sapphire
/** The same blue lifted for text, lines and outlines on the black canvas (8:1). */
private val AccentText = SapphireBright
private val Dim = Color.White.copy(alpha = 0.62f)
private const val PreviewEdge = 1440

private enum class EditTool(val label: String) {
    Crop("Crop"), Adjust("Adjust"), Filters("Filters"), Markup("Markup"), Tools("Tools")
}

private fun EditTool.icon() = when (this) {
    EditTool.Adjust -> Icons.Rounded.Tune
    EditTool.Filters -> Icons.Rounded.AutoAwesome
    EditTool.Crop -> Icons.Rounded.Crop
    EditTool.Markup -> Icons.Rounded.Brush
    EditTool.Tools -> Icons.Rounded.Build
}

private fun Adjustment.icon() = when (this) {
    Adjustment.Exposure -> Icons.Rounded.Exposure
    Adjustment.Brightness -> Icons.Rounded.WbSunny
    Adjustment.Contrast -> Icons.Rounded.Contrast
    Adjustment.Highlights -> Icons.Rounded.Brightness7
    Adjustment.Shadows -> Icons.Rounded.Brightness3
    Adjustment.Saturation -> Icons.Rounded.Palette
    Adjustment.Vibrance -> Icons.Rounded.Opacity
    Adjustment.Warmth -> Icons.Rounded.Thermostat
    Adjustment.Tint -> Icons.Rounded.Colorize
    Adjustment.Sharpness -> Icons.Rounded.Details
    Adjustment.Vignette -> Icons.Rounded.Vignette
    Adjustment.Blacks -> Icons.Rounded.Tonality
    Adjustment.Whites -> Icons.Rounded.LensBlur
    Adjustment.Midtones -> Icons.Rounded.Gradient
    Adjustment.Grain -> Icons.Rounded.Grain
    Adjustment.TiltH -> Icons.Rounded.SwapHoriz
    Adjustment.TiltV -> Icons.Rounded.SwapVert
}

/** Pinch zoom and pan of the canvas. A view setting, so it is not part of the undo history. */
@Stable
private class ViewZoom {
    var scale by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var pinched = false // true once a second finger joins the current touch, so it never paints

    fun reset() { scale = 1f; pan = Offset.Zero }

    /** Zooms about the point between the fingers and keeps the picture from leaving the canvas. */
    fun move(centroid: Offset, drag: Offset, factor: Float, size: IntSize) {
        val next = (scale * factor).coerceIn(1f, 6f)
        val from = centroid - Offset(size.width / 2f, size.height / 2f)
        val moved = from - (from - pan) * (next / scale) + drag
        val maxX = (next - 1f) * size.width / 2
        val maxY = (next - 1f) * size.height / 2
        scale = next
        pan = Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY))
    }
}

/** Two fingers zoom and pan. With [oneFinger] a single finger also pans once zoomed in. */
private fun Modifier.zoomGestures(view: ViewZoom, enabled: Boolean, oneFinger: Boolean): Modifier =
    if (!enabled) this else pointerInput(view, oneFinger) {
        awaitEachGesture {
            // Watched before the brush sees the touch, so a pinch is never painted
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            view.pinched = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val fingers = event.changes.count { it.pressed }
                if (fingers >= 2) view.pinched = true
                if (fingers >= 2 || (oneFinger && !view.pinched && fingers == 1 && view.scale > 1f)) {
                    val centroid = event.calculateCentroid(useCurrent = false)
                    if (centroid != Offset.Unspecified)
                        view.move(centroid, event.calculatePan(), event.calculateZoom(), size)
                }
                if (view.pinched) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }

@Composable
private fun ZoomReset(view: ViewZoom, modifier: Modifier) {
    if (view.scale > 1.01f) Box(modifier.height(48.dp).pressable { view.reset() }.liquidGlassPill()
        .padding(horizontal = 14.dp), Alignment.Center) {
        Text("${"%.1f".format(view.scale)}×  •  Reset zoom", fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

/** Decodes the photo, upright, with its long edge at most about [edge] pixels. */
internal suspend fun decodePhoto(context: Context, uri: String, edge: Int): Bitmap? {
    val request = ImageRequest.Builder(context).data(Uri.parse(uri))
        .size(edge).allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()
    return (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap
}

private fun EditorModel.detail() = Detail(value(Adjustment.Highlights), value(Adjustment.Shadows),
    value(Adjustment.Sharpness), value(Adjustment.Blacks), value(Adjustment.Whites), value(Adjustment.Midtones),
    value(Adjustment.Vibrance))

@Composable
fun EditorScreen(media: Media, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = remember { EditorModel() }
    var saving by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val source by produceState<Bitmap?>(null, media.uri) { value = decodePhoto(context, media.uri, 2560) }

    val motion = rememberPageMotion()
    fun requestClose() {
        if (saving) return
        if (model.hasChanges) confirm = true else motion.close(onClose)
    }

    fun doSave() {
        val bitmap = source ?: return
        val state = model.snapshot()
        saving = true
        scope.launch {
            val png = media.mimeType == "image/png"
            val ok = withContext(Dispatchers.IO) {
                // A sharper copy than the editing bitmap; if the device runs out of memory, save that one instead
                runCatching {
                    saveEdit(context, checkNotNull(decodePhoto(context, media.uri, 4096)), state, png, Uri.parse(media.uri))
                }.isSuccess || runCatching { saveEdit(context, bitmap, state, png, Uri.parse(media.uri)) }.isSuccess
            }
            Toast.makeText(context, if (ok) "Saved a copy to Pictures/JustAGallery" else "Couldn't save the copy",
                Toast.LENGTH_SHORT).show()
            // Stays "saving" while the page fades out, so Save can't be tapped twice
            if (ok) motion.close(onClose) else saving = false
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) doSave()
    }

    FullScreen({ requestClose() }, motion = motion) {
        MaterialTheme(colorScheme = darkColorScheme(primary = AccentText, onPrimary = DarkOnPrimary,
            background = EditorCanvas, surface = EditorCanvas, surfaceContainerHigh = DarkContainerHigh,
            onBackground = DarkOnBackground, onSurface = DarkOnBackground),
            typography = MaterialTheme.typography) {
            Surface(Modifier.fillMaxSize(), color = EditorCanvas, contentColor = Color.White) {
                LightSystemIcons()
                EditorLayout(media, model, source, saving, ::requestClose) {
                    if (Build.VERSION.SDK_INT < 29) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    else doSave()
                }
            }
            if (confirm) GlassDialog(
                onDismissRequest = { confirm = false },
                confirmButton = { TextButton({ confirm = false; motion.close(onClose) }) { Text("Discard", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                dismissButton = { TextButton({ confirm = false }) { Text("Keep editing", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                title = { Text("Discard edits?") },
                text = { Text("Your original photo stays as it is.") })
        }
    }
}

/** The editor is always dark, so the status and navigation icons must be light while it is open. */
@Composable
internal fun LightSystemIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        val status = bars?.isAppearanceLightStatusBars
        val navigation = bars?.isAppearanceLightNavigationBars
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            if (status != null) bars?.isAppearanceLightStatusBars = status
            if (navigation != null) bars?.isAppearanceLightNavigationBars = navigation
        }
    }
}

@Composable
private fun EditorLayout(
    media: Media, model: EditorModel, source: Bitmap?, saving: Boolean, onClose: () -> Unit, onSave: () -> Unit
) {
    val context = LocalContext.current
    var tool by remember { mutableStateOf(EditTool.Adjust) }
    var adjustment by remember { mutableStateOf(Adjustment.Exposure) }
    val comparing = remember { mutableStateOf(false) }
    val view = remember { ViewZoom() }
    var textDialog by remember { mutableStateOf<Boolean?>(null) } // null closed, false new text, true edit chosen text
    LaunchedEffect(tool) { if (tool == EditTool.Crop) view.reset() } // cropping always shows the whole picture

    // Marks live in the original photo's coordinates, so rotate, flip and crop never move them
    val marks = model.marks
    val turns = model.turns
    val flip = model.flip
    val marked by produceState<Bitmap?>(null, source, marks) {
        value = source?.let { withContext(Dispatchers.Default) { applyMarks(it, marks) } }
    }
    val preview by produceState<Bitmap?>(null, marked, turns, flip) {
        value = marked?.let { withContext(Dispatchers.Default) { orient(it, turns, flip, PreviewEdge) } }
    }
    val original by produceState<Bitmap?>(null, source, turns, flip) {
        value = source?.let { withContext(Dispatchers.Default) { orient(it, turns, flip, PreviewEdge) } }
    }

    // Pixel adjustments run off the main thread into two reused buffers; only the newest value is processed.
    // Nothing is recycled by hand, because the screen may still be drawing it.
    val tuned = remember { mutableStateOf<Pair<Bitmap, Bitmap>?>(null) }
    LaunchedEffect(preview) {
        val base = preview ?: return@LaunchedEffect
        val w = base.width
        val h = base.height
        var input: IntArray? = null
        var output: IntArray? = null
        val buffers = arrayOfNulls<Bitmap>(2)
        var next = 0
        snapshotFlow { model.detail() }.conflate().collect { detail ->
            if (detail.isNeutral) {
                tuned.value = null
                return@collect
            }
            val result = withContext(Dispatchers.Default) {
                val from = input ?: IntArray(w * h).also { base.getPixels(it, 0, w, 0, 0, w, h); input = it }
                val to = output ?: IntArray(w * h).also { output = it }
                applyDetail(from, to, w, h, detail, sharpenStep(maxOf(w, h)))
                val target = buffers[next] ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    .also { buffers[next] = it }
                target.setHasAlpha(base.hasAlpha())
                target.setPixels(to, 0, w, 0, 0, w, h)
                target
            }
            tuned.value = base to result
            next = 1 - next
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopBar(model, comparing, enabled = preview != null, saving, onClose, onSave)

            Box(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.fillMaxSize().background(EditorCanvas).clipToBounds()
                    .padding(start = 16.dp, end = 16.dp, top = 40.dp, bottom = 12.dp)
                    .zoomGestures(view, enabled = tool != EditTool.Crop, oneFinger = tool != EditTool.Markup)) {
                  // Scaling the whole layer also maps touches, so brush points stay exact at any zoom
                  Box(Modifier.fillMaxSize().graphicsLayer {
                    scaleX = view.scale
                    scaleY = view.scale
                    translationX = view.pan.x
                    translationY = view.pan.y
                  }) {
                    val base = preview
                    if (base == null) AsyncImage(Thumb(media), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    else {
                        PhotoCanvas(model, cropping = tool == EditTool.Crop, original,
                            shown = { tuned.value?.takeIf { it.first === base }?.second ?: base },
                            comparing = { comparing.value })
                        if (tool == EditTool.Crop) CropOverlay(model, base.width, base.height)
                        if (tool == EditTool.Markup && model.brush == "text") TextOverlay(model, base.width, base.height) { textDialog = true }
                        else if (tool == EditTool.Markup) MarkupOverlay(model, view, base.width, base.height, version = base)
                    }
                  }
                }
                ZoomReset(view, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp))
                ResetButton(model, Modifier.align(Alignment.TopStart).padding(start = 12.dp))
            }

            // Thumb zone: the active tool's controls on top, the five tools underneath
            Column(Modifier.navBarSafe().padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LiquidGlassPanel(RoundedCornerShape(26.dp), Modifier.fillMaxWidth()) {
                    AnimatedContent(tool, Modifier.fillMaxWidth().height(134.dp), transitionSpec = {
                        val side = if (targetState.ordinal > initialState.ordinal) 1 else -1
                        val slide = silk<IntOffset>()
                        (slideInHorizontally(slide) { side * it / 8 } + fadeIn(silk())) togetherWith
                            (slideOutHorizontally(slide) { -side * it / 8 } + fadeOut(silk()))
                    }, label = "tool") { current ->
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            when (current) {
                                EditTool.Adjust -> AdjustPanel(model, adjustment, preview) { adjustment = it }
                                EditTool.Filters -> FilterPanel(model, preview)
                                EditTool.Crop -> CropPanel(model, preview)
                                EditTool.Markup -> MarkupPanel(model) { textDialog = false }
                                EditTool.Tools -> ToolsPanel(model)
                            }
                        }
                    }
                }
                LiquidGlassPanel(CircleShape, Modifier.fillMaxWidth()) {
                    ToolBar(tool) {
                        if (it != tool) {
                            model.commit()
                            tool = it
                        }
                    }
                }
            }
        }
        textDialog?.let { editing -> TextEntryDialog(model, editing) { textDialog = null } }
    }
}

@Composable
private fun TextEntryDialog(model: EditorModel, editing: Boolean, onClose: () -> Unit) {
    var draft by remember { mutableStateOf(if (editing) model.texts.getOrNull(model.selectedText)?.text.orEmpty() else "") }
    GlassDialog(onClose,
        title = { Text(if (editing) "Edit text" else "Add text") },
        text = { TextField(draft, { draft = it }, Modifier.fillMaxWidth(), placeholder = { Text("Your text or watermark") },
            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent)) },
        confirmButton = { TextButton({
            val clean = draft.trim()
            if (clean.isNotEmpty()) { if (editing) model.editSelectedText(clean) else model.addText(clean) }
            onClose()
        }) { Text(if (editing) "Done" else "Add") } },
        dismissButton = { TextButton(onClose) { Text("Cancel", maxLines = 1, overflow = TextOverflow.Ellipsis) } })
}

@Composable
private fun GlassIcon(
    icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit
) {
    Box(modifier.size(48.dp).pressable(onClick = onClick).liquidGlassPill(), Alignment.Center) {
        Icon(icon, label, Modifier.size(22.dp))
    }
}

@Composable
private fun BarIcon(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).pressable(enabled, onClick), Alignment.Center) {
        Icon(icon, label, Modifier.size(22.dp), tint = Color.White.copy(alpha = if (enabled) 1f else 0.3f))
    }
}

@Composable
private fun TopBar(
    model: EditorModel, comparing: MutableState<Boolean>,
    enabled: Boolean, saving: Boolean, onClose: () -> Unit, onSave: () -> Unit
) {
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp).height(52.dp)) {
        GlassIcon(Icons.Rounded.Close, "Close", Modifier.align(Alignment.CenterStart), onClick = onClose)
        LiquidGlassPanel(CircleShape, Modifier.align(Alignment.Center)) {
            Row {
                BarIcon(Icons.AutoMirrored.Rounded.Undo, "Undo", model.canUndo) { model.undo() }
                BarIcon(Icons.AutoMirrored.Rounded.Redo, "Redo", model.canRedo) { model.redo() }
                Box(Modifier.size(48.dp).pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        comparing.value = true
                        tryAwaitRelease()
                        comparing.value = false
                    })
                }, Alignment.Center) {
                    Icon(Icons.Rounded.Compare, "Hold to compare", Modifier.size(22.dp),
                        tint = if (comparing.value) AccentText else Color.White)
                }
            }
        }
        val active = enabled && !saving && model.hasChanges
        Box(Modifier.align(Alignment.CenterEnd).height(48.dp)
            .pressable(active, onSave).clip(CircleShape)
            .background(if (active || saving) Accent else Color.White.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp), Alignment.Center) {
            if (saving) CircularProgressIndicator(Modifier.size(20.dp), Color.White, strokeWidth = 2.dp)
            else Text("Save Copy", color = if (active) Color.White else Dim, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun ResetButton(model: EditorModel, modifier: Modifier) {
    if (model.hasChanges) Box(modifier.height(48.dp).pressable { model.reset() }
        .liquidGlassPill().padding(horizontal = 14.dp), Alignment.Center) {
        Text("Reset", fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PhotoCanvas(
    model: EditorModel, cropping: Boolean, original: Bitmap?, shown: () -> Bitmap, comparing: () -> Boolean
) {
    // Everything is read in the draw phase, so slider movement never recomposes
    Canvas(Modifier.fillMaxSize()) {
        val before = comparing()
        val bitmap = if (before && original != null) original else shown()
        val crop = model.crop
        val region = if (cropping) FullCrop else crop
        val to = shownRect(size, region.width * bitmap.width, region.height * bitmap.height)
        // Where the whole frame would sit; only the part inside [to] is drawn
        val fullW = to.width / region.width
        val fullH = to.height / region.height
        val left = to.left - region.left * fullW
        val top = to.top - region.top * fullH
        val centre = Offset(left + fullW / 2, top + fullH / 2)
        val degrees = model.straighten
        val grow = straightenScale(degrees, bitmap.width, bitmap.height)
        val tint = if (before) null
        else ColorFilter.colorMatrix(ColorMatrix(colorMatrixFor(model.filter, model::value)))
        val tiltH = if (before) 0f else model.value(Adjustment.TiltH)
        val tiltV = if (before) 0f else model.value(Adjustment.TiltV)
        clipRect(to.left, to.top, to.right, to.bottom) {
            withTransform({
                rotate(degrees, centre)
                scale(grow, grow, centre)
            }) {
                if (tiltH == 0f && tiltV == 0f) {
                    drawImage(bitmap.asImageBitmap(), dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                        dstSize = IntSize(fullW.roundToInt(), fullH.roundToInt()), colorFilter = tint)
                } else drawIntoCanvas { c ->
                    // Perspective needs the platform canvas: it takes a full 3 x 3 matrix
                    val n = c.nativeCanvas
                    val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                    if (tint != null) paint.colorFilter = android.graphics.ColorMatrixColorFilter(colorMatrixFor(model.filter, model::value))
                    n.save()
                    n.concat(keystoneMatrix(tiltH, tiltV, left, top, fullW, fullH))
                    n.drawBitmap(bitmap, null, android.graphics.RectF(left, top, left + fullW, top + fullH), paint)
                    n.restore()
                }
            }
        }

        val vignette = model.value(Adjustment.Vignette)
        if (!before && vignette > 0f) {
            val area = if (!cropping) to else Rect(to.left + crop.left * to.width, to.top + crop.top * to.height,
                to.left + crop.right * to.width, to.top + crop.bottom * to.height)
            drawRect(Shade.radialGradient(
                0f to Color.Transparent, VignetteStart to Color.Transparent,
                1f to Color.Black.copy(alpha = vignette * VignetteMaxAlpha),
                center = area.center, radius = hypot(area.width / 2, area.height / 2).coerceAtLeast(1f)
            ), area.topLeft, area.size)
        }
        val grain = model.value(Adjustment.Grain)
        if (!before && grain > 0f) {
            val area = if (!cropping) to else Rect(to.left + crop.left * to.width, to.top + crop.top * to.height,
                to.left + crop.right * to.width, to.top + crop.bottom * to.height)
            drawIntoCanvas {
                drawGrain(it.nativeCanvas, area.left, area.top, area.right, area.bottom, grain, maxOf(fullW, fullH) / GrainDivisor, false)
            }
        }
        // Text overlays sit on top of everything and are hidden while comparing or cropping
        if (!before && !cropping && model.texts.isNotEmpty()) drawIntoCanvas {
            drawTexts(it.nativeCanvas, model.texts, to.left, to.top, to.width, to.height)
        }
    }
}

@Composable
private fun CropOverlay(model: EditorModel, imageW: Int, imageH: Int) {
    val ratio = lockRatio(model.aspect, imageW, imageH)?.let { it * imageH / imageW }
    Canvas(Modifier.fillMaxSize().pointerInput(imageW, imageH, ratio) {
        var corner = -1
        var moving = false
        fun image() = shownRect(Size(size.width.toFloat(), size.height.toFloat()), imageW.toFloat(), imageH.toFloat())
        detectDragGestures(
            onDragStart = { start ->
                val img = image()
                val r = model.crop
                val box = Rect(img.left + r.left * img.width, img.top + r.top * img.height,
                    img.left + r.right * img.width, img.top + r.bottom * img.height)
                val corners = listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight)
                val nearest = corners.indices.minBy { (corners[it] - start).getDistance() }
                corner = if ((corners[nearest] - start).getDistance() < 56.dp.toPx()) nearest else -1
                moving = corner < 0 && box.contains(start)
            },
            onDrag = { pointer, drag ->
                pointer.consume()
                val img = image()
                val r = model.crop
                if (corner >= 0) {
                    model.crop = resize(r, corner, Offset((pointer.position.x - img.left) / img.width,
                        (pointer.position.y - img.top) / img.height), ratio)
                } else if (moving) {
                    val x = (r.left + drag.x / img.width).coerceIn(0f, (1f - r.width).coerceAtLeast(0f))
                    val y = (r.top + drag.y / img.height).coerceIn(0f, (1f - r.height).coerceAtLeast(0f))
                    model.crop = Rect(x, y, x + r.width, y + r.height)
                }
            },
            onDragEnd = { model.commit() },
            onDragCancel = { model.commit() }
        )
    }) {
        val img = shownRect(size, imageW.toFloat(), imageH.toFloat())
        val crop = model.crop
        val box = Rect(img.left + crop.left * img.width, img.top + crop.top * img.height,
            img.left + crop.right * img.width, img.top + crop.bottom * img.height)
        val shade = Color(0x99000000)
        drawRect(shade, img.topLeft, Size(img.width, box.top - img.top))
        drawRect(shade, Offset(img.left, box.bottom), Size(img.width, img.bottom - box.bottom))
        drawRect(shade, Offset(img.left, box.top), Size(box.left - img.left, box.height))
        drawRect(shade, Offset(box.right, box.top), Size(img.right - box.right, box.height))
        val line = Color.White.copy(alpha = 0.5f)
        for (i in 1..2) {
            val gx = box.left + box.width * i / 3
            val gy = box.top + box.height * i / 3
            drawLine(line, Offset(gx, box.top), Offset(gx, box.bottom), 1.dp.toPx())
            drawLine(line, Offset(box.left, gy), Offset(box.right, gy), 1.dp.toPx())
        }
        drawRect(Color.White, box.topLeft, box.size, style = Stroke(1.5.dp.toPx()))
        val arm = 20.dp.toPx()
        listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight).forEach { c ->
            val dx = if (c.x == box.left) arm else -arm
            val dy = if (c.y == box.top) arm else -arm
            drawLine(Color.White, c, Offset(c.x + dx, c.y), 4.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White, c, Offset(c.x, c.y + dy), 4.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
private fun MarkupOverlay(model: EditorModel, view: ViewZoom, imageW: Int, imageH: Int, version: Any) {
    var live by remember { mutableStateOf(emptyList<Offset>()) }
    LaunchedEffect(version) { live = emptyList() } // the finished stroke is now part of the picture
    fun target(box: Size): Rect = model.crop.let { shownRect(box, it.width * imageW, it.height * imageH) }
    Canvas(Modifier.fillMaxSize().pointerInput(imageW, imageH) {
        // No touch slop: a stroke starts exactly under the finger, even when zoomed far in
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var points = listOf(down.position)
            var moved = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null || view.pinched || event.changes.count { it.pressed } > 1) {
                    live = emptyList()
                    return@awaitEachGesture
                }
                if (!change.pressed) break
                if (change.position != points.last()) {
                    points = points + change.position
                    // A plain tap (or the first finger of a pinch) leaves no dot
                    if ((change.position - down.position).getDistance() * view.scale > 4.dp.toPx()) moved = true
                    if (moved) live = points
                    change.consume()
                }
            }
            if (!moved || model.brush == "eraser") live = emptyList()
            if (moved) {
                val to = target(Size(size.width.toFloat(), size.height.toFloat()))
                val crop = model.crop
                model.addMark(points.map {
                    val framed = Offset(
                        crop.left + ((it.x - to.left) / to.width).coerceIn(0f, 1f) * crop.width,
                        crop.top + ((it.y - to.top) / to.height).coerceIn(0f, 1f) * crop.height)
                    toSource(unkeystone(unstraighten(framed, model.straighten, imageW, imageH),
                        model.value(Adjustment.TiltH), model.value(Adjustment.TiltV)), model.turns, model.flip)
                })
            }
        }
    }) {
        if (live.size < 2) return@Canvas
        val to = target(size)
        val unit = minOf(imageW, imageH) * to.width / (model.crop.width * imageW) *
            straightenScale(model.straighten, imageW, imageH)
        val path = Path().apply {
            moveTo(live[0].x, live[0].y)
            for (i in 1 until live.size) lineTo(live[i].x, live[i].y)
        }
        val tint = when (model.brush) {
            "pen" -> model.penColor
            "highlight" -> model.penColor.copy(alpha = 0.4f)
            "eraser" -> Color(0x55FFFFFF)
            else -> Color(0x88FFFFFF)
        }
        val width = if (model.brush == "pen") penWidth(unit, model.brushSize)
        else if (model.brush == "highlight") penWidth(unit, model.brushSize) * 3
        else privacyRadius(unit, model.brushSize) * 2
        drawPath(path, tint, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun ToolBar(selected: EditTool, onSelect: (EditTool) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(52.dp).padding(4.dp)) {
        val slot = this.maxWidth / EditTool.entries.size
        val x = animateDpAsState(slot * selected.ordinal, silk(), label = "tab")
        val density = LocalDensity.current
        Box(Modifier.width(slot).fillMaxHeight()
            .graphicsLayer { translationX = with(density) { x.value.toPx() } }
            .clip(CircleShape)
            .background(Accent))
        Row(Modifier.fillMaxSize()) {
            EditTool.entries.forEach { tool ->
                val tint = if (tool == selected) Color.White else Dim
                Column(Modifier.weight(1f).fillMaxHeight().pressable { onSelect(tool) },
                    Arrangement.Center, Alignment.CenterHorizontally) {
                    Icon(tool.icon(), null, Modifier.size(20.dp), tint = tint)
                    Text(tool.label, color = tint, fontSize = 11.sp, lineHeight = 13.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun AdjustPanel(model: EditorModel, selected: Adjustment, photo: Bitmap?, onSelect: (Adjustment) -> Unit) {
    val blur = rememberMotionBlurState()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp).scrollVelocityMotionBlur(blur)
            .horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            // 1-tap Auto-Enhance: reads the photo's brightness spread and sets gentle values; one undo step
            Column(Modifier.width(68.dp).fillMaxHeight().pressable(photo != null) {
                val source = photo ?: return@pressable
                scope.launch {
                    val fix = withContext(Dispatchers.Default) { autoEnhance(source) }
                    fix.forEach { (adjustment, value) -> model.set(adjustment, value) }
                    model.commit()
                }
            }, Arrangement.Center, Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(20.dp), tint = if (photo != null) AccentText else Dim)
                Text("Auto", color = if (photo != null) AccentText else Dim, fontSize = 11.sp, lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1)
            }
            Adjustment.entries.forEach { item ->
                val changed by remember(item) { derivedStateOf { model.value(item) != 0f } }
                val tint = if (item == selected) Color.White else if (changed) Color.White else Dim
                Column(Modifier.width(68.dp).fillMaxHeight().pressable {
                    model.commit(); onSelect(item)
                }.clip(RoundedCornerShape(14.dp)).background(if (item == selected) Accent else Color.Transparent),
                    Arrangement.Center, Alignment.CenterHorizontally) {
                    Icon(item.icon(), null, Modifier.size(20.dp), tint = tint)
                    Text(if (changed) "• ${item.label}" else item.label, color = tint, fontSize = 11.sp,
                        lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
        key(selected) {
            Dial(selected.min, 100, current = { model.value(selected) * 100 }, onChange = { model.set(selected, it / 100f) },
                onDone = { model.commit() }, description = selected.label,
                label = when (selected) {
                    Adjustment.TiltH, Adjustment.TiltV -> { n: Int ->
                        (if (selected == Adjustment.TiltH) "Horizontal tilt " else "Vertical tilt ") + (if (n > 0) "+$n" else "$n")
                    }
                    else -> { n: Int -> if (n > 0) "+$n" else "$n" }
                })
        }
    }
}

/** A ruler dial. Drag or flick to change, double-tap for 0. All values are in whole dial units. */
@Composable
private fun Dial(
    min: Int, max: Int, current: () -> Float, onChange: (Int) -> Unit, onDone: () -> Unit,
    spacing: Dp = 3.dp, every: Int = 5, major: Int = 25, detent: Float = 2f,
    label: (Int) -> String = { if (it > 0) "+$it" else "$it" },
    description: String = "Adjustment"
) {
    val scope = rememberCoroutineScope()
    val tick = rememberHapticTick()
    val blur = rememberMotionBlurState()
    val unitPx = with(LocalDensity.current) { spacing.toPx() }
    var raw by remember { mutableFloatStateOf(0f) }
    var fling by remember { mutableStateOf<Job?>(null) }

    fun send(next: Float) {
        raw = next.coerceIn(min.toFloat(), max.toFloat())
        val number = if (abs(raw) < detent) 0 else raw.roundToInt() // small detent at the centre
        val old = current().roundToInt()
        if (number == old) return
        if (number == 0 || number.floorDiv(10) != old.floorDiv(10)) tick()
        onChange(number)
    }
    val drag = rememberDraggableState { delta ->
        blur.push(delta)
        send(raw - delta / unitPx)
    }

    Readout(current, label)
    Canvas(Modifier.fillMaxWidth().height(48.dp).scrollVelocityMotionBlur(blur)
        // TalkBack: this behaves like a slider, so volume keys or swipe up and down change the value
        .semantics {
            contentDescription = description
            stateDescription = label(current().roundToInt())
            progressBarRangeInfo = ProgressBarRangeInfo(current(), min.toFloat()..max.toFloat())
            setProgress { target -> send(target); onDone(); true }
        }
        .draggable(drag, Orientation.Horizontal,
            onDragStarted = { fling?.cancel(); raw = current() },
            onDragStopped = { velocity ->
                fling = scope.launch {
                    var previous = raw
                    var expected = current()
                    AnimationState(raw, -velocity / unitPx)
                        .animateDecay(exponentialDecay(frictionMultiplier = 1.8f)) {
                            // Undo or reset during a fling wins
                            if (current() != expected) cancelAnimation()
                            else {
                                blur.push((value - previous) * unitPx)
                                previous = value
                                send(value)
                                expected = current()
                                if (value <= min || value >= max) cancelAnimation()
                            }
                        }
                    onDone()
                }
            })
        .pointerInput(Unit) {
            detectTapGestures(
                onPress = { fling?.let { if (it.isActive) { it.cancel(); onDone() } } },
                onDoubleTap = { onChange(0); tick(); onDone() })
        }) {
        val value = current()
        val middle = size.width / 2
        for (tick in min..max step every) {
            val x = middle + (tick - value) * unitPx
            if (x < 0f || x > size.width) continue
            val big = tick % major == 0
            val fade = 1f - abs(x - middle) / middle
            val tall = if (big) 18.dp.toPx() else 10.dp.toPx()
            drawLine(if (tick == 0) AccentText else Color.White.copy(alpha = fade * if (big) 0.9f else 0.45f),
                Offset(x, (size.height - tall) / 2), Offset(x, (size.height + tall) / 2), 1.5.dp.toPx(), StrokeCap.Round)
        }
        drawLine(AccentText, Offset(middle, 3.dp.toPx()), Offset(middle, size.height - 3.dp.toPx()),
            3.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
private fun Readout(current: () -> Float, label: (Int) -> String) {
    val number = current().roundToInt()
    Text(label(number), Modifier.fillMaxWidth().height(20.dp),
        color = if (number == 0) Dim else AccentText, fontSize = 13.sp, lineHeight = 18.sp,
        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
}

@Composable
private fun FilterPanel(model: EditorModel, preview: Bitmap?) {
    val blur = rememberMotionBlurState()
    val thumb by produceState<Bitmap?>(null, preview) {
        value = preview?.let {
            withContext(Dispatchers.Default) {
                Bitmap.createScaledBitmap(it, 128, (128f * it.height / it.width).toInt().coerceAtLeast(1), true)
            }
        }
    }
    Row(Modifier.fillMaxWidth().scrollVelocityMotionBlur(blur).horizontalScroll(rememberScrollState())
        .padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp)) {
        EditorFilters.forEachIndexed { index, (name, values) ->
            val selected = model.filter == index
            Column(Modifier.pressable { model.filter = index; model.commit() },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(62.dp).border(2.dp, if (selected) AccentText else Color.Transparent,
                    RoundedCornerShape(16.dp)).padding(3.dp).clip(RoundedCornerShape(13.dp))) {
                    thumb?.let {
                        Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.colorMatrix(ColorMatrix(values)))
                    }
                }
                Text(name, color = if (selected) AccentText else Dim, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun Chip(
    label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit
) {
    val tint = Color.White
    Row(modifier.heightIn(min = 48.dp).pressable(onClick = onClick).clip(CircleShape)
        .background(if (selected) Accent else Color.White.copy(alpha = 0.09f)).padding(horizontal = 10.dp),
        Arrangement.Center, Alignment.CenterVertically) {
        Text(label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CropPanel(model: EditorModel, preview: Bitmap?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            GlassIcon(Icons.AutoMirrored.Rounded.RotateRight, "Rotate 90°") { model.rotate() }
            GlassIcon(Icons.Rounded.Flip, "Flip") { model.mirror() }
            listOf("Free", "Original", "1:1", "4:5", "3:4", "16:9").forEach { name ->
                Chip(name, model.aspect == name) {
                    val bitmap = preview ?: return@Chip
                    model.aspect = name
                    if (name != "Free") model.crop = fitRect(lockRatio(name, bitmap.width, bitmap.height),
                        bitmap.width, bitmap.height)
                    model.commit()
                }
            }
        }
        // Straighten: a curved dial from -45° to +45°
        AngleDial(model.straighten, { model.straighten = it }, { model.commit() })
    }
}

/** A curved degree dial. Drag sideways to tilt the photo; double-tap for 0°. Whole degrees tick, half degrees count. */
@Composable
private fun AngleDial(degrees: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val tick = rememberHapticTick()
    val latest by rememberUpdatedState(degrees)
    val radius = with(LocalDensity.current) { 260.dp.toPx() }
    val arcPerDegree = 1.5f // degrees of arc per degree of tilt
    val perDegreePx = radius * arcPerDegree * (Math.PI.toFloat() / 180f)
    var raw by remember { mutableFloatStateOf(degrees) }
    val drag = rememberDraggableState { delta ->
        raw = (raw - delta / perDegreePx).coerceIn(-45f, 45f)
        val snapped = if (abs(raw) < 0.5f) 0f else (raw * 2f).roundToInt() / 2f
        if (snapped != latest) {
            if (snapped == 0f || snapped.toInt() != latest.toInt()) tick()
            onChange(snapped)
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (degrees == 0f) "0°" else "%+.1f°".format(degrees), Modifier.height(22.dp), color = if (degrees == 0f) Dim else AccentText,
            fontSize = 13.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
        Canvas(Modifier.fillMaxWidth().height(48.dp)
            .semantics {
                contentDescription = "Straighten angle"
                stateDescription = "%+.1f degrees".format(degrees)
                progressBarRangeInfo = ProgressBarRangeInfo(degrees, -45f..45f)
                setProgress { target -> onChange((target.coerceIn(-45f, 45f) * 2f).roundToInt() / 2f); onDone(); true }
            }
            .draggable(drag, Orientation.Horizontal, onDragStarted = { raw = latest }, onDragStopped = { onDone() })
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { raw = 0f; onChange(0f); tick(); onDone() }) }) {
            val centre = Offset(size.width / 2f, 14.dp.toPx() + radius)
            for (t in -45..45) {
                val theta = (t - degrees) * arcPerDegree * (Math.PI.toFloat() / 180f)
                val direction = Offset(kotlin.math.sin(theta), -kotlin.math.cos(theta))
                val outer = centre + direction * radius
                if (outer.x < 0f || outer.x > size.width) continue
                val big = t % 5 == 0
                val length = if (big) 16.dp.toPx() else 9.dp.toPx()
                val fade = (1f - abs(outer.x - size.width / 2f) / (size.width / 2f)).coerceIn(0f, 1f)
                drawLine(if (t == 0) AccentText else Color.White.copy(alpha = fade * if (big) 0.9f else 0.45f),
                    outer, centre + direction * (radius - length), 1.5.dp.toPx(), StrokeCap.Round)
            }
            drawLine(AccentText, Offset(size.width / 2f, 4.dp.toPx()), Offset(size.width / 2f, 26.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
private fun MarkupPanel(model: EditorModel, onAddText: () -> Unit) {
    Column(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
            listOf("pixelate" to "Pixelate", "blur" to "Blur", "pen" to "Pen", "highlight" to "Highlight", "eraser" to "Eraser", "text" to "Text")
                .forEach { (key, label) ->
                    Chip(label, model.brush == key, Modifier.widthIn(min = 76.dp)) { model.brush = key }
                }
        }
        Row(Modifier.height(48.dp), Arrangement.spacedBy(0.dp), Alignment.CenterVertically) {
            when (model.brush) {
                "text" -> {
                    Chip("Add text", false, Modifier.widthIn(min = 64.dp)) { onAddText() }
                    listOf(Color.White, Color.Black, Color(0xFFFFB84D), Color(0xFFFF5E7E), Color(0xFF4F8BFF)).forEach { swatch ->
                        // 48 dp touch target around a 26 dp swatch
                        Box(Modifier.size(48.dp).pressable {
                            model.textColor = swatch; model.styleSelectedText(); model.commit()
                        }.padding(11.dp).clip(CircleShape).background(swatch).border(if (swatch == model.textColor) 3.dp else 1.dp,
                            if (swatch == model.textColor) AccentText else Dim, CircleShape))
                    }
                    Slider(model.textSize, { model.textSize = it; model.styleSelectedText() }, Modifier.weight(1f).semantics { contentDescription = "Text size" },
                        valueRange = 0f..1f, onValueChangeFinished = { model.commit() })
                }
                "pen", "highlight" -> {
                    listOf(Color.Red, Color.Yellow, Color.White, Color.Black).forEach { swatch ->
                        Box(Modifier.size(48.dp).pressable { model.penColor = swatch }.padding(10.dp).clip(CircleShape)
                            .background(swatch).border(if (swatch == model.penColor) 3.dp else 1.dp,
                                if (swatch == model.penColor) AccentText else Dim, CircleShape))
                    }
                    SizeSlider(model, Modifier.weight(1f))
                }
                else -> {
                    Text("Size", color = Dim, fontSize = 12.sp)
                    SizeSlider(model, Modifier.weight(1f))
                }
            }
        }
    }
}

/** Touch layer for text: tap a text to choose it, tap it again to edit, drag it anywhere to position it. */
@Composable
private fun TextOverlay(model: EditorModel, imageW: Int, imageH: Int, onEdit: () -> Unit) {
    fun area(box: Size) = model.crop.let { shownRect(box, it.width * imageW, it.height * imageH) }
    fun hit(at: Offset, box: Size, slop: Float): Int {
        val to = area(box)
        return model.texts.indexOfLast {
            it.visible && textBounds(it, to.left, to.top, to.width, to.height).let { r ->
                at.x in (r.left - slop)..(r.right + slop) && at.y in (r.top - slop)..(r.bottom + slop)
            }
        }
    }
    Canvas(Modifier.fillMaxSize()
        .pointerInput(imageW, imageH) {
            detectTapGestures { at ->
                val found = hit(at, Size(size.width.toFloat(), size.height.toFloat()), 12.dp.toPx())
                if (found >= 0 && found == model.selectedText) onEdit() else model.selectedText = found
            }
        }
        .pointerInput(imageW, imageH) {
            var moved = false
            detectDragGestures(
                onDragStart = { start ->
                    moved = false
                    model.selectedText = hit(start, Size(size.width.toFloat(), size.height.toFloat()), 16.dp.toPx())
                },
                onDrag = { pointer, drag ->
                    val i = model.selectedText
                    if (i in model.texts.indices) {
                        pointer.consume()
                        moved = true
                        val to = area(Size(size.width.toFloat(), size.height.toFloat()))
                        val t = model.texts[i]
                        model.texts = model.texts.toMutableList().also {
                            it[i] = t.copy(x = (t.x + drag.x / to.width).coerceIn(0f, 1f), y = (t.y + drag.y / to.height).coerceIn(0f, 1f))
                        }
                    }
                },
                onDragEnd = { if (moved) model.commit() },
                onDragCancel = { if (moved) model.commit() }
            )
        }) {
        val i = model.selectedText
        val t = model.texts.getOrNull(i) ?: return@Canvas
        val to = area(size)
        val r = textBounds(t, to.left, to.top, to.width, to.height)
        drawRect(AccentText, Offset(r.left - 6.dp.toPx(), r.top - 4.dp.toPx()),
            Size(r.width() + 12.dp.toPx(), r.height() + 8.dp.toPx()), style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
private fun SizeSlider(model: EditorModel, modifier: Modifier) {
    Slider(model.brushSize, { model.brushSize = it }, modifier.semantics { contentDescription = "Brush size" }, valueRange = 0.1f..1f)
}

/** Quick tools (rotate, flip, reset) on the left, then the layers: every markup stroke and every text. */
@Composable
private fun ToolsPanel(model: EditorModel) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            GlassIcon(Icons.AutoMirrored.Rounded.RotateRight, "Rotate 90°") { model.rotate() }
            GlassIcon(Icons.Rounded.Flip, "Flip") { model.mirror() }
            Chip("Reset all", false, Modifier.widthIn(min = 84.dp)) { model.reset() }
            Text("Layers", color = Dim, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
        }
        Box(Modifier.fillMaxWidth().height(80.dp), Alignment.Center) { LayersPanel(model) }
    }
}

/** Every markup stroke and every text is a layer. Texts come first (they sit on top), then strokes, newest on the left. */
@Composable
private fun LayersPanel(model: EditorModel) {
    val marks = model.marks
    val texts = model.texts
    if (marks.isEmpty() && texts.isEmpty()) {
        Text("Strokes and text you add in Markup appear here", color = Dim, fontSize = 12.sp)
        return
    }
    fun change(next: List<Mark>) { model.marks = next; model.commit() }
    fun changeTexts(next: List<TextLayer>) { model.texts = next; model.commit() }
    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(texts.asReversed(), key = { _, t -> "t${t.id}" }) { position, t ->
            val index = texts.lastIndex - position
            Column(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.08f))
                .padding(horizontal = 4.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Text: " + t.text.take(8).replace('\n', ' '), fontSize = 11.sp, fontWeight = FontWeight.Medium,
                    color = if (t.visible) Color.White else Dim, maxLines = 1)
                Row {
                    BarIcon(if (t.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        if (t.visible) "Hide" else "Show", true) {
                        changeTexts(texts.toMutableList().also { it[index] = t.copy(visible = !t.visible) })
                    }
                    BarIcon(Icons.Rounded.DeleteOutline, "Delete", true) { changeTexts(texts.filter { it.id != t.id }) }
                }
            }
        }
        itemsIndexed(marks.asReversed(), key = { _, mark -> "m${mark.id}" }) { position, mark ->
            val index = marks.lastIndex - position
            Column(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.08f))
                .padding(horizontal = 4.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${mark.kind.replaceFirstChar { it.uppercase() }} ${index + 1}", fontSize = 11.sp,
                    fontWeight = FontWeight.Medium, color = if (mark.visible) Color.White else Dim)
                Row {
                    BarIcon(if (mark.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        if (mark.visible) "Hide" else "Show", true) {
                        change(marks.toMutableList().also { it[index] = mark.copy(visible = !mark.visible) })
                    }
                    BarIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Move up", index < marks.lastIndex) {
                        change(marks.toMutableList().also { it[index] = it[index + 1]; it[index + 1] = mark })
                    }
                    BarIcon(Icons.Rounded.DeleteOutline, "Delete", true) { change(marks.filter { it.id != mark.id }) }
                }
            }
        }
    }
}
