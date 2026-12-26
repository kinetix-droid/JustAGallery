package com.justagallery.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import android.Manifest
import android.content.ContextWrapper
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.app.Activity
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.justagallery.app.data.Media
import com.justagallery.app.data.Thumb
import com.justagallery.app.data.gridThumbPx
import com.justagallery.app.data.thumbKey
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.imageLoader
import coil.memory.MemoryCache
import com.justagallery.app.ui.theme.LocalReducedMotion
import com.justagallery.app.ui.theme.Sapphire
import com.justagallery.app.ui.theme.LocalGlassConfig
import com.justagallery.app.ui.theme.SurfaceStyle
import android.content.ClipData

/** Height of the 3-button or gesture bar. Some Android 10 tablets report 0 to Compose, so the window is asked too. */
@Suppress("DEPRECATION")
@Composable
internal fun bottomBarInset(): Dp {
    val density = LocalDensity.current
    val view = LocalView.current
    val reported = WindowInsets.navigationBars.getBottom(density)
    val pixels = if (reported > 0 || Build.VERSION.SDK_INT >= 30) reported else view.rootWindowInsets?.stableInsetBottom ?: 0
    return with(density) { pixels.toDp() }
}

/** Keeps bottom controls clear of the navigation bar (and of a side bar in landscape). Use instead of navigationBarsPadding(). */
@Composable
internal fun Modifier.navBarSafe(): Modifier =
    windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal)).padding(bottom = bottomBarInset())

/** A 48 dp icon button that dips slightly under the finger. */
@Composable
fun Action(icon: ImageVector, label: String, tint: Color = LocalContentColor.current, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    IconButton(onClick, Modifier.pressScale(source), interactionSource = source) { Icon(icon, label, tint = tint) }
}

// ---------------------------------------------------------------------------------------------------------------
// Motion: one no-bounce spring for everything that floats, one short tween for everything that is pressed.

/** The one spring for sheets, floating pills, dialogs, tabs and selection bars: lively, with only a hint of settle. */
internal fun <T> flagshipSpring() = spring<T>(dampingRatio = 0.85f, stiffness = 400f)

/** Dips to [pressed] (98%) while the finger is down. Pass the same source to the clickable. */
@Composable
internal fun Modifier.pressScale(source: InteractionSource, pressed: Float = 0.98f): Modifier {
    val down by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) pressed else 1f,
        tween(120, easing = FastOutSlowInEasing), label = "tap")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Tap (and optional long-press) with the subtle press dip. For cards and rows. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.tactile(enabled: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    return pressScale(source).combinedClickable(source, LocalIndication.current, enabled = enabled,
        onLongClick = onLongClick, onClick = onClick)
}

/** Fades and scales in, without overshoot, the first time it is shown. */
@Composable
internal fun Modifier.springIn(from: Float = 0.96f): Modifier {
    val reduced = LocalReducedMotion.current
    val t = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reduced) t.animateTo(1f, flagshipSpring()) }
    return graphicsLayer {
        val v = t.value
        alpha = v.coerceIn(0f, 1f)
        val s = from + (1f - from) * v
        scaleX = s; scaleY = s
    }
}

/** Floats up from [rise] below and fades in with the flagship spring. For docks, bars and pills. */
@Composable
internal fun Modifier.riseIn(rise: Dp = 28.dp): Modifier {
    val reduced = LocalReducedMotion.current
    val t = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reduced) t.animateTo(1f, flagshipSpring()) }
    return graphicsLayer {
        val v = t.value
        alpha = v.coerceIn(0f, 1f)
        translationY = (1f - v) * rise.toPx()
    }
}

/** A filter chip with the press dip and a check mark when on. */
@Composable
fun TactileChip(selected: Boolean, label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    FilterChip(selected, onClick, { Text(label) }, Modifier.pressScale(source),
        leadingIcon = if (selected) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null,
        shape = RoundedCornerShape(12.dp), interactionSource = source)
}

/** A button (filled, or tonal) that is at least 48 dp tall and dips slightly when pressed. */
@Composable
fun TactileButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tonal: Boolean = false,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding, colors: ButtonColors? = null,
    content: @Composable RowScope.() -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val shaped = modifier.heightIn(min = 48.dp).pressScale(source)
    if (tonal) FilledTonalButton(onClick, shaped, enabled, shape = RoundedCornerShape(16.dp),
        colors = colors ?: ButtonDefaults.filledTonalButtonColors(), contentPadding = contentPadding,
        interactionSource = source, content = content)
    else Button(onClick, shaped, enabled, shape = RoundedCornerShape(16.dp),
        colors = colors ?: ButtonDefaults.buttonColors(containerColor = Sapphire, contentColor = Color.White,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant), contentPadding = contentPadding,
        interactionSource = source, content = content)
}

/** The same top bar on every sub-screen: 64 dp, a 48 dp back arrow, a clear title, and 48 dp actions on the right. */
@Composable
fun ScreenBar(
    title: String, onBack: () -> Unit, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Action(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint, onBack)
        Text(title, Modifier.weight(1f).padding(horizontal = 4.dp), color = tint,
            style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun systemRequest(onDone: () -> Unit): (PendingIntent) -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) onDone()
    }
    return { launcher.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
}

fun share(context: Context, items: List<Media>) {
    if (items.isEmpty()) return
    val uris = ArrayList(items.map { Uri.parse(it.uri) })
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).setType(items[0].mimeType).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    intent.clipData = ClipData.newRawUri("", uris[0]).apply {
        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Share"))
}

/**
 * Android 11+ only. Reads the same fields as the main scan (date, size, length, shown size), so a trashed item
 * gets the same thumbnail key as before and its picture comes straight from the cache.
 */
@android.annotation.SuppressLint("NewApi")
fun loadBin(context: Context): List<Media> {
    val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }
    return listOf(false, true).flatMap { video ->
        val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val columns = mutableListOf("_id", "_display_name", "mime_type", "_size", "_data", "datetaken", "date_added", "width", "height")
        columns += if (video) "duration" else "orientation"
        runCatching {
            context.contentResolver.query(base, columns.toTypedArray(), args, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val mime = c.getString(2).orEmpty()
                        val turned = !video && c.getInt(9) % 180 != 0
                        add(Media(ContentUris.withAppendedId(base, id).toString(), id, c.getString(4).orEmpty(),
                            c.getString(1).orEmpty(), mime, video || mime.startsWith("video"),
                            c.getLong(5).takeIf { it > 0 } ?: (c.getLong(6) * 1000),
                            if (video) c.getLong(9) else 0, c.getLong(3), 0, "Bin",
                            if (turned) c.getInt(8) else c.getInt(7), if (turned) c.getInt(7) else c.getInt(8)))
                    }
                }
            }
        }.getOrNull().orEmpty()
    }.sortedByDescending { it.dateTaken }
}

fun itemCount(n: Int) = if (n == 1) "1 item" else "$n items"
/**
 * Grid thumbnail. On its very first composition frame it looks the picture up in the memory cache and, when it is
 * there, uses it as the placeholder, so a tile that scrolls back into view never flashes grey.
 */
@Composable
fun ThumbImage(media: Media, modifier: Modifier = Modifier, px: Int = gridThumbPx(com.justagallery.app.data.Prefs.columns),
    scale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val cached = remember(media.uri, media.size, media.dateTaken, media.width, media.height, px) {
        context.imageLoader.memoryCache?.get(MemoryCache.Key(thumbKey(media, px)))?.bitmap
    }
    val request = remember(media.uri, media.size, media.dateTaken, media.width, media.height, px) {
        thumbRequest(context, media, px)
    }
    val fallback = MaterialTheme.colorScheme.surfaceContainerHigh
    val placeholder: Painter = remember(cached, fallback) {
        cached?.let { BitmapPainter(it.asImageBitmap()) } ?: ColorPainter(fallback)
    }
    // During a fast fling only tiles already in memory are drawn; the rest stay plain until the grid slows down
    val fast = LocalScrollPace.current
    val decoding = remember(media.uri, media.size, media.dateTaken, media.width, media.height, px) { booleanArrayOf(false) }
    if (!decoding[0] && (cached != null || !fast.value)) decoding[0] = true
    if (decoding[0]) AsyncImage(request, media.name, modifier, placeholder = placeholder, contentScale = scale)
    else androidx.compose.foundation.Image(placeholder, null, modifier, contentScale = scale)
}

fun thumbRequest(context: Context, media: Media, px: Int = gridThumbPx(com.justagallery.app.data.Prefs.columns)): ImageRequest =
    ImageRequest.Builder(context).data(Thumb(media, px)).size(px).allowHardware(true).crossfade(false).build()

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Removes originals once their copies are verified. Android 11+: the system asks you to confirm.
 * Android 10: asks for storage permission, then deletes. If anything is refused the originals stay.
 */
@android.annotation.SuppressLint("NewApi")
@Composable
fun rememberRemoveOriginals(
    onDone: () -> Unit,
    kept: String = "Copies saved. The originals were kept."
): (List<Media>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf(emptyList<Media>()) }
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    val systemDelete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode != Activity.RESULT_OK) say(kept)
        onDone()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        scope.launch {
            if (ok) {
                val failed = withContext(Dispatchers.IO) {
                    waiting.count {
                        runCatching { context.contentResolver.delete(Uri.parse(it.uri), null, null) }.getOrDefault(0) == 0
                    }
                }
                say(if (failed == 0) "Moved ${waiting.size}" else "$failed original(s) could not be removed")
            } else say("Storage permission is needed to remove originals. $kept")
            onDone()
        }
    }
    return { items ->
        waiting = items
        if (Build.VERSION.SDK_INT >= 30) systemDelete.launch(IntentSenderRequest.Builder(
            MediaStore.createDeleteRequest(context.contentResolver, items.map { Uri.parse(it.uri) }).intentSender).build())
        else permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
}

/**
 * The same high-contrast switch everywhere. Explicit colours, so an off switch never melts into a Dark or OLED card:
 * white thumb on a sapphire track when on (champagne gold inside the Vault), a light thumb on a slate track with a
 * visible border when off. Light mode keeps the sapphire "on" and uses a soft slate for "off".
 */
@Composable
fun appSwitchColors(vault: Boolean = false): SwitchColors {
    val dark = MaterialTheme.colorScheme.background.luminance() <= 0.5f
    val on = if (vault) Color(0xFF4F8EF7) else Sapphire
    return if (dark) SwitchDefaults.colors(
        checkedThumbColor = Color(0xFFFFFFFF), checkedTrackColor = on, checkedBorderColor = on,
        uncheckedThumbColor = Color(0xFFCBD5E1), uncheckedTrackColor = Color(0xFF273244), uncheckedBorderColor = Color(0xFF64748B))
    else SwitchDefaults.colors(
        checkedThumbColor = Color(0xFFFFFFFF), checkedTrackColor = on, checkedBorderColor = on,
        uncheckedThumbColor = Color(0xFF64748B), uncheckedTrackColor = Color(0xFFE1E7F1), uncheckedBorderColor = Color(0xFF94A3B8))
}

class BarAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/** Same as [AlertDialog] with a glass look. */
@Composable
fun GlassDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(24.dp)
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    // Capped width: on tablets and in landscape a dialog should not stretch across the screen
    AlertDialog(onDismissRequest, { GlassWindowBlur(); confirmButton() },
        modifier.springIn().widthIn(max = 420.dp).border(if (light) 1.dp else 0.8.dp,
            if (light) Brush.verticalGradient(listOf(Color.White, Color(0xFFCBD2E2)))
            else Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.07f))), shape),
        dismissButton, title = title, text = text, shape = shape,
        containerColor = when {
            LocalGlassConfig.current.style == SurfaceStyle.Solid -> MaterialTheme.colorScheme.surfaceContainerHigh
            light -> Color.White.copy(alpha = 0.96f)
            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
        })
}

/**
 * Floating dock of labelled icon buttons (the multi-select action bar), drawn in the chosen Surface Style. It sits
 * above the system navigation bar and never stretches wider than 560 dp, so it stays a pill on tablets too.
 */
@Composable
fun ActionBar(actions: List<BarAction>, vault: Boolean = false) {
    val shape = RoundedCornerShape(24.dp)
    Box(Modifier.fillMaxWidth().riseIn().navBarSafe().padding(horizontal = 16.dp, vertical = 10.dp), Alignment.Center) {
        LiquidGlassSurface(Modifier.widthIn(max = 560.dp).fillMaxWidth(), shape, forceDark = vault) { ActionBarRow(actions) }
    }
}

@Composable
private fun ActionBarRow(actions: List<BarAction>) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.SpaceEvenly) {
        actions.forEach { action ->
            // Equal shares, so six actions still fit a narrow phone; 56 dp tall, well above the 48 dp minimum
            Column(Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).tactile(onClick = action.onClick)
                .padding(horizontal = 2.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Icon(action.icon, action.label)
                Text(action.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * A centered Liquid Glass card in its own dialog window, 290-400 dp wide and exactly as tall as its content. Unlike
 * an AlertDialog it never measures its content by intrinsic size, so rows of weighted text fields lay out normally.
 */
@Composable
fun GlassSheetDialog(onDismissRequest: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp), Alignment.Center) {
            GlassWindowBlur()
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                Column(modifier.springIn().widthIn(min = 290.dp, max = 400.dp).wrapContentHeight()
                    .glass(RoundedCornerShape(24.dp), strong = true), content = content)
            }
        }
    }
}

/**
 * Writes [bitmap] as a JPEG into Pictures/JustAGallery and lists it in the gallery. Android 10+ uses MediaStore;
 * older versions write the file and ask the media scanner to list it (they need storage permission first).
 * Returns the saved address, or throws.
 */
@Suppress("DEPRECATION")
internal fun saveJpegToGallery(context: Context, bitmap: android.graphics.Bitmap, prefix: String, quality: Int = 95): Uri {
    val name = "${prefix}_${System.currentTimeMillis()}.jpg"
    if (Build.VERSION.SDK_INT >= 29) {
        val resolver = context.contentResolver
        val values = android.content.ContentValues().apply {
            put("_display_name", name)
            put("mime_type", "image/jpeg")
            put("relative_path", "Pictures/JustAGallery")
            put("width", bitmap.width)
            put("height", bitmap.height)
            put("is_pending", 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, it)) }
            resolver.update(uri, android.content.ContentValues().apply { put("is_pending", 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
        val path = resolver.query(uri, arrayOf("_data"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        scanAndWait(context, path.orEmpty(), "image/jpeg")
        return uri
    }
    val file = java.io.File(galleryFolder(), name)
    try {
        file.outputStream().use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, it)) }
    } catch (e: Throwable) {
        file.delete()
        throw e
    }
    scanAndWait(context, file.path, "image/jpeg")
    return Uri.fromFile(file)
}

/**
 * Runs an action that writes into the shared Pictures or Movies folders. Android 10+ needs no permission, older
 * versions ask for storage access first and run the action once it is granted.
 */
@Composable
internal fun rememberWriteGate(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val action = waiting
        waiting = null
        if (ok) action?.invoke() else Toast.makeText(context, "Storage permission is needed to save", Toast.LENGTH_LONG).show()
    }
    return { action ->
        if (Build.VERSION.SDK_INT >= 29 ||
            androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) action()
        else { waiting = action; ask.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
    }
}

/**
 * A solid pill call-to-action: Save, Export, Restore, Delete Permanently. [color] is Electric Sapphire for every
 * primary action and #EF4444 for destructive ones; the label and icon are always white. Disabled pills turn neutral.
 */
@Composable
fun CtaPill(
    label: String, modifier: Modifier = Modifier, color: Color = Sapphire, icon: ImageVector? = null,
    enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val ink = if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.heightIn(min = 48.dp).pressScale(source).clip(CircleShape)
        .background(if (enabled) color else MaterialTheme.colorScheme.surfaceContainerHighest)
        .clickable(source, LocalIndication.current, enabled = enabled && !busy, onClick = onClick)
        .padding(horizontal = 18.dp), Arrangement.Center, Alignment.CenterVertically) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), Color.White, strokeWidth = 2.dp)
        else {
            if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = ink)
            Text(label, Modifier.padding(start = if (icon != null) 6.dp else 0.dp), color = ink,
                style = MaterialTheme.typography.labelLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis) // wraps to a second line at large font sizes
        }
    }
}

/** The app's own folder in the public [type] directory (Pictures by default), created if it is missing. */
internal fun galleryFolder(type: String = android.os.Environment.DIRECTORY_PICTURES, sub: String = ""): java.io.File {
    val base = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(type), "JustAGallery")
    return (if (sub.isEmpty()) base else java.io.File(base, sub)).apply { mkdirs() }
}

/** Tells the media store about a file just written, so it shows in Photos at once. */
internal fun scanIntoGallery(context: android.content.Context, file: java.io.File, mime: String) {
    android.media.MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf(mime), null)
}

/** Like [scanIntoGallery], but returns only once the media store has indexed the file. Call off the main thread. */
internal fun scanAndWait(context: android.content.Context, path: String, mime: String) {
    if (path.isEmpty()) return
    val done = java.util.concurrent.CountDownLatch(1)
    android.media.MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(mime)) { _, _ -> done.countDown() }
    done.await(4, java.util.concurrent.TimeUnit.SECONDS)
}
