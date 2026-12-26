// Copyright (c) 2026 Kinetix Droid — JustAGallery (MIT License)
@file:OptIn(ExperimentalMaterial3Api::class, androidx.media3.common.util.UnstableApi::class)
@file:Suppress("UnsafeOptInUsageError")
@file:android.annotation.SuppressLint("NewApi")

package com.justagallery.app.ui

import android.os.SystemClock
import androidx.compose.ui.text.style.TextOverflow
import androidx.media3.exoplayer.SeekParameters
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalView
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.filled.Pause
import android.view.LayoutInflater
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.common.PlaybackException
import com.justagallery.app.R
import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlinx.coroutines.delay
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.TransformOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.pager.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.viewinterop.AndroidView
import com.justagallery.app.data.Prefs
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.justagallery.app.data.*
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.coil.ZoomableAsyncImage
import java.util.Date
import androidx.compose.ui.graphics.asImageBitmap

@Composable
fun Viewer(
    items: List<Media>, start: Int, favorites: Set<String>, repo: MediaRepository, bin: Bin,
    vault: (List<Media>) -> Unit, rename: (List<Media>) -> Unit, onClose: () -> Unit
) {
    if (items.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(start) { items.size }
    var bars by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var slides by remember { mutableStateOf(emptyList<Media>()) }
    var editing by remember { mutableStateOf<Media?>(null) }
    var trimming by remember { mutableStateOf<Media?>(null) }
    var guest by remember { mutableStateOf(false) }
    var resizing by remember { mutableStateOf<Media?>(null) }
    val levels = rememberLevels()
    // Bumped after a rotation, so the page is decoded again instead of coming from the cache
    val revisions = remember { mutableStateMapOf<String, Int>() }
    val rotate = rememberRotator { revisions[it.uri] = (revisions[it.uri] ?: 0) + 1 }
    val savePdf = rememberPdfExporter()
    val printPhotos = rememberPrinter()
    val tick = rememberHapticTick()
    val current = items[pager.currentPage.coerceIn(items.indices)]

    // Rechecked when the Info sheet closes, so the badge goes once the location is stripped
    val hasLocation by produceState(false, current.uri, info) {
        value = false
        value = !current.isVideo && withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(originalUri(context, Uri.parse(current.uri)))?.use {
                    android.media.ExifInterface(it).getLatLong(FloatArray(2))
                } == true
            }.getOrDefault(false)
        }
    }
    // Pull-down distance. A plain state written straight from the finger, so there is no frame of lag
    var drag by remember { mutableFloatStateOf(0f) }
    var pivot by remember { mutableStateOf(TransformOrigin.Center) } // where the finger took hold
    var settle by remember { mutableStateOf<Job?>(null) }
    fun settleBack() {
        settle = scope.launch { animate(drag, 0f, animationSpec = silk()) { value, _ -> drag = value } }
    }
    // Fades and settles in from 96% at the centre, and leaves the same way
    val motion = rememberPageMotion()
    fun close() = motion.close(onClose)
    // The bars glide away and back instead of blinking. Read only while drawing, so the viewer doesn't recompose
    val barsAlpha = animateFloatAsState(if (bars && !guest) 1f else 0f, silk(), label = "bars")
    val barsShown by remember { derivedStateOf { barsAlpha.value > 0.01f } }
    BackHandler { if (!guest) close() } // Guest Mode swallows Back
    // The viewer is black in every theme: no light scrim behind the navigation buttons
    val view = LocalView.current
    DisposableEffect(view, info) {
        val window = context.findActivity()?.window
        if (window == null || info) return@DisposableEffect onDispose { }
        val bars = WindowCompat.getInsetsController(window, view)
        val status = bars.isAppearanceLightStatusBars
        val navigation = bars.isAppearanceLightNavigationBars
        val color = window.navigationBarColor
        val enforced = Build.VERSION.SDK_INT >= 29 && window.isNavigationBarContrastEnforced
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        onDispose {
            bars.isAppearanceLightStatusBars = status
            bars.isAppearanceLightNavigationBars = navigation
            window.navigationBarColor = color
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = enforced
        }
    }
    val video by rememberUpdatedState(current.isVideo) // read inside the long-lived drag detector
    Box(Modifier.fillMaxSize().pageMotion(motion).pointerInput(Unit) {}
        .drawBehind { drawRect(Color.Black, alpha = (1f - drag / 900f).coerceIn(0.3f, 1f)) }) {
        // Swipe down to close. On videos only, a swipe starting at the left or right edge sets brightness or volume.
        // Zoomed photos and videos use the gesture themselves, so this only starts when nobody else took it.
        // The gesture sits outside the moving layer, so it measures the finger in screen pixels: the photo follows 1:1
        Box(Modifier.fillMaxSize().pointerInput(guest) {
            if (guest) return@pointerInput
            var zone = 0
            var pulled = 0f // unclamped, so going up past the start and back down stays under the finger
            detectVerticalDragGestures(
                onDragStart = {
                    settle?.cancel()
                    pulled = drag
                    if (drag == 0f) pivot = TransformOrigin(it.x / size.width, it.y / size.height)
                    zone = when { !video -> 0; it.x < size.width * 0.12f -> 1; it.x > size.width * 0.88f -> 2; else -> 0 }
                },
                onDragEnd = {
                    when {
                        drag > 260f -> close()
                        // A deliberate swipe up opens the Info sheet (date, size, camera and EXIF), like the gallery apps people know
                        pulled < -170f && zone == 0 && !guest -> { info = true; settleBack() }
                        else -> settleBack()
                    }
                },
                onDragCancel = { settleBack() }
            ) { change, amount ->
                change.consume()
                when (zone) {
                    1 -> levels.brightness(-amount / size.height)
                    2 -> levels.volume(-amount / size.height)
                    else -> {
                        pulled += amount
                        drag = pulled.coerceAtLeast(0f)
                    }
                }
            }
        }.graphicsLayer {
            translationY = drag
            // The picture shrinks a little around the finger as it is pulled down, like letting go of a card
            val pull = 1f - (drag / 3600f).coerceIn(0f, 0.12f)
            scaleX = pull; scaleY = pull
            transformOrigin = pivot
        }) {
        HorizontalPager(pager, beyondViewportPageCount = 1, userScrollEnabled = !guest, key = { items[it].uri }) { page ->
            val m = items[page]
            when {
                // The player is released while trimming, so two decoders never compete on low-end chips
                m.isVideo -> {
                    // The player is built only once this page has settled and the pager is still. While flicking
                    // through videos only the cached cover is drawn, so no decoder starts and nothing stalls.
                    val armed = remember(m.uri) { booleanArrayOf(false) }
                    if (page != pager.settledPage) armed[0] = false
                    else if (!armed[0] && !pager.isScrollInProgress) armed[0] = true
                    if (armed[0] && trimming == null) Video(m, !pager.isScrollInProgress && !info && slides.isEmpty() && editing == null,
                        levels, guest, { more = false }) { bars = it }
                    else AsyncImage(remember(m.uri) { coverRequest(context, m) }, null, Modifier.fillMaxSize())
                }
                m.mimeType == "image/gif" || m.mimeType == "image/webp" ->
                    AsyncImage(Uri.parse(m.uri), m.name, Modifier.fillMaxSize().clickable { if (!guest) bars = !bars })
                else -> {
                val live = rememberMotion(m, page == pager.settledPage)
                Box(Modifier.fillMaxSize().motionHold(live.clip != null && !guest) { live.holding = it }) {
                    val revision = revisions[m.uri] ?: 0
                    // A just-saved file can still have no size in the media store, or fail to load: decode it directly
                    var failed by remember(m.uri, revision) { mutableStateOf(false) }
                    if (failed || ((m.width <= 0 || m.height <= 0) && revision == 0)) {
                        DirectPhoto(m, Modifier.fillMaxSize().clickable { if (!guest) bars = !bars })
                    } else key(revision) {
                        // Screen-sized decode right away; the full photo is added once this page has settled
                        val quick = remember {
                            ImageRequest.Builder(context).data(Uri.parse(m.uri)).size(1280)
                                .memoryCacheKey("view:${m.uri}:$revision").crossfade(true).build()
                        }
                        AsyncImage(quick, null, Modifier.fillMaxSize(), onError = { failed = true })
                        if (page == pager.settledPage) ZoomableAsyncImage(Uri.parse(m.uri), m.name,
                            Modifier.fillMaxSize(), onClick = { if (!guest) bars = !bars })
                    }
                    MotionPlayback(live, Modifier.fillMaxSize())
                    if (live.clip != null && page == pager.settledPage && !live.holding && barsShown && !guest)
                        Text("Motion photo • hold to play", Modifier.align(Alignment.BottomCenter).navBarSafe().padding(bottom = 132.dp)
                            .clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 12.dp, vertical = 5.dp)
                            .graphicsLayer { alpha = barsAlpha.value.coerceIn(0f, 1f) },
                            color = Color.White, style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                }
            }
        
        }
        }
        LevelLabel(levels, Modifier.align(Alignment.Center))
        if (barsShown) {
            Box(Modifier.fillMaxWidth().heightIn(min = 96.dp)
                .graphicsLayer { val a = barsAlpha.value.coerceIn(0f, 1f); alpha = a; translationY = -(1f - a) * 14.dp.toPx() }
                .background(Brush.verticalGradient(listOf(Color(0x8C000000), Color.Transparent)))
                .statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp), Alignment.TopCenter) {
              LiquidGlassSurface(Modifier.widthIn(max = 560.dp).fillMaxWidth(), CircleShape, forceDark = true) {
               Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Action(Icons.AutoMirrored.Filled.ArrowBack, "Back", Color.White) { close() }
                // Readable date and time ("20 Oct 2026 • 7:09 PM"). The file name and path are in the Info sheet.
                Text(remember(current.dateTaken) {
                    if (current.dateTaken <= 0) "" else java.text.SimpleDateFormat("d MMM yyyy • h:mm a", java.util.Locale.getDefault())
                        .format(Date(current.dateTaken))
                }, Modifier.weight(1f), color = Color.White, maxLines = 1, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
                Box {
                    Action(Icons.Default.MoreVert, "More", Color.White) { more = true }
                    AppDropdownMenu(more, { more = false }) {
                        DropdownMenuItem({ Text("Move to Vault") }, { more = false; vault(listOf(current)) })
                        DropdownMenuItem({ Text("Info") }, { more = false; info = true })
                        if (!current.isVideo && current.mimeType != "image/gif")
                            DropdownMenuItem({ Text("Compress / Resize") }, { more = false; resizing = current })
                        DropdownMenuItem({ Text("Rename") }, { more = false; rename(listOf(current)) })
                        DropdownMenuItem({ Text("Guest Mode") }, { more = false; bars = false; guest = true })
                        DropdownMenuItem({ Text("Slideshow") }, {
                            more = false
                            slides = items.drop(pager.currentPage).filter { !it.isVideo }
                        })
                        if (!current.isVideo) {
                            DropdownMenuItem({ Text("Save as PDF") }, { more = false; savePdf(listOf(current)) })
                            DropdownMenuItem({ Text("Print") }, { more = false; printPhotos(listOf(current)) })
                        }
                        if (!current.isVideo) DropdownMenuItem({ Text("Set as wallpaper") },
                            { more = false; openWith(context, current, Intent.ACTION_ATTACH_DATA) })
                        DropdownMenuItem({ Text("Open with…") }, { more = false; openWith(context, current, Intent.ACTION_VIEW) })
                        HorizontalDivider()
                        DropdownMenuItem({ Text("Delete permanently", color = MaterialTheme.colorScheme.error) },
                            { more = false; bin.delete(listOf(current)) })
                    }
                }
               }
              }
            }
            if (hasLocation && !guest) Box(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 76.dp)
                .graphicsLayer { alpha = barsAlpha.value.coerceIn(0f, 1f) }) {
                LiquidGlassSurface(Modifier.clickable { info = true }, CircleShape, forceDark = true) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.LocationOn, null, Modifier.size(16.dp), tint = Color.White)
                        Text("Location saved in photo", Modifier.padding(start = 6.dp), color = Color.White,
                            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            // Bottom scrim: black at 0.55 fading to clear over 96 dp, so the dock's icons read over any photo
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(96.dp + bottomBarInset())
                .graphicsLayer { alpha = barsAlpha.value.coerceIn(0f, 1f) }
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x8C000000)))))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .graphicsLayer { val a = barsAlpha.value.coerceIn(0f, 1f); alpha = a; translationY = (1f - a) * 18.dp.toPx() }
                .navBarSafe().padding(horizontal = 16.dp, vertical = 12.dp), Alignment.Center) {
                LiquidGlassSurface(Modifier.widthIn(max = 420.dp).fillMaxWidth(), CircleShape, forceDark = true) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        val liked = current.uri in favorites
                        Action(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            if (liked) "Remove from Favorites" else "Add to Favorites", Color.White) {
                            val uri = current.uri
                            tick()
                            scope.launch {
                                repo.setFavorite(uri, !liked)
                                Pill.show(if (liked) "Removed from Favorites" else "Added to Favorites")
                            }
                        }
                        if (canRotate(current)) Action(Icons.AutoMirrored.Filled.RotateRight, "Rotate 90°", Color.White) {
                            rotate(current)
                        }
                        if (current.isVideo) Action(Icons.Default.ContentCut, "Trim", Color.White) { trimming = current }
                        else Action(Icons.Default.Edit, "Edit", Color.White) { editing = current }
                        Action(Icons.Default.Share, "Share", Color.White) { share(context, listOf(current)) }
                        Action(Icons.Default.Delete, "Move to Bin", Color.White) { bin.toBin(listOf(current)) }
                    }
                }
            }
        }
        if (guest) {
            SecureWhile() // Guest Mode: nothing of the photo may leak into the recent-apps thumbnail
            GuestLock { guest = false; bars = true }
        }
    }
    if (info) DetailsSheet(current) { info = false }
    resizing?.let { ResizeDialog(it) { resizing = null } }
    editing?.let { EditorScreen(it) { editing = null } }
    trimming?.let { TrimScreen(it) { trimming = null } }
    if (slides.isNotEmpty()) Slideshow(slides) { slides = emptyList() }
}

/** Fallback picture for a file Coil or the media store cannot describe yet: decoded from its address, then its path. */
@Composable
private fun DirectPhoto(m: Media, modifier: Modifier) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, m.uri) {
        value = withContext(Dispatchers.IO) {
            decodeUpright(context, Uri.parse(m.uri), 2560)
                ?: m.path.takeIf { it.isNotEmpty() }?.let { decodeUpright(context, Uri.fromFile(java.io.File(it)), 2560) }
        }
    }
    Box(modifier, Alignment.Center) {
        bitmap?.let {
            androidx.compose.foundation.Image(it.asImageBitmap(), m.name, Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        } ?: CircularProgressIndicator(color = Color.White)
    }
}

private fun openWith(context: android.content.Context, m: Media, action: String) {
    val intent = Intent(action).setDataAndType(Uri.parse(m.uri), m.mimeType)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(intent, null)) }
}

/** 0.5x, 0.75x, 1.0x, 1.25x, 1.5x, 2.0x */
private fun speedLabel(s: Float) = (if (s == s.toInt().toFloat()) "${s.toInt()}.0" else "$s") + "x"

internal fun clock(ms: Long): String {
    val seconds = ms / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

/** [software] puts software decoders first, for chips whose hardware decoder shows no picture. */
private fun buildPlayer(context: Context, uri: String, software: Boolean): ExoPlayer {
    val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
    if (software) renderers.setMediaCodecSelector { mime, secure, tunneling ->
        MediaCodecUtil.getDecoderInfos(mime, secure, tunneling).sortedBy { it.hardwareAccelerated }
    }
    return ExoPlayer.Builder(context, renderers).build().apply {
        setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)
        setMediaItem(MediaItem.fromUri(uri))
        prepare()
    }
}

private fun coverRequest(context: android.content.Context, media: Media) =
    ImageRequest.Builder(context).data(Thumb(media, 720)).crossfade(false)
        .placeholderMemoryCacheKey(thumbKey(media, gridThumbPx(Prefs.columns))).build()

@Composable
private fun Video(
    media: Media, active: Boolean, levels: Levels,
    locked: Boolean, onTap: () -> Unit, onControls: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var firstFrame by remember(media.uri) { mutableStateOf(false) }
    var controls by remember(media.uri) { mutableStateOf(true) }
    var touches by remember { mutableIntStateOf(0) } // restarts the hide timer whenever a control is used
    var playing by remember(media.uri) { mutableStateOf(false) }
    var position by remember(media.uri) { mutableLongStateOf(0L) }
    var duration by remember(media.uri) { mutableLongStateOf(media.duration) }
    var scrubbing by remember(media.uri) { mutableStateOf<Float?>(null) }
    var software by remember(media.uri) { mutableStateOf(false) }
    var failed by remember(media.uri) { mutableStateOf(false) }
    var speed by remember(media.uri) { mutableFloatStateOf(1f) }
    var speedMenu by remember { mutableStateOf(false) }
    val lastSeek = remember { longArrayOf(0L) }
    val chosenSpeed by rememberUpdatedState(speed) // where hold-for-2x returns to
    val player = remember(media.uri, software) { buildPlayer(context, media.uri, software) }
    LaunchedEffect(player, speed) { player.setPlaybackSpeed(speed) }
    val latest by rememberUpdatedState(player) // the touch listener outlives a player rebuild
    // Sound but no picture after 2.5 s: try again with a software decoder
    LaunchedEffect(player, playing) {
        if (playing && !software && !firstFrame) {
            delay(2500)
            if (!firstFrame && player.videoFormat != null) software = true
        }
    }
    // Pauses the moment a swipe starts or the page changes
    LaunchedEffect(player, active) { player.playWhenReady = active }
    // Any open menu closes the moment playback starts
    LaunchedEffect(playing) { if (playing) onTap() }
    // While the video plays, the controls fade out 2.5 s after the last touch. A tap on the picture brings them back.
    LaunchedEffect(controls, playing, touches, speedMenu) { if (controls && playing && !speedMenu) { delay(2500); controls = false } }
    LaunchedEffect(controls, active) { if (active) onControls(controls) }
    LaunchedEffect(player, controls) { while (controls) { position = player.currentPosition; delay(250) } }
    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { firstFrame = true }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) { duration = player.duration.takeIf { it > 0 } ?: media.duration }
            override fun onPlayerError(error: PlaybackException) { if (!software) software = true else failed = true }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) player.pause()
        }
        player.addListener(listener)
        lifecycle.addObserver(observer)
        onDispose {
            player.removeListener(listener)
            lifecycle.removeObserver(observer)
            player.release()
        }
    }
    val area = Modifier.fillMaxSize()
    // A rotated screen gets a freshly measured video view; the seek redraws the frame if paused
    val orientation = androidx.compose.ui.platform.LocalConfiguration.current.orientation
    LaunchedEffect(orientation) { player.seekTo(player.currentPosition) }
    val fade by animateFloatAsState(if (firstFrame) 0f else 1f, tween(120), label = "cover")
    // The same request the waiting page shows, so the cover is already in memory when the player appears
    val cover = remember(media.uri) { coverRequest(context, media) }
    Box(Modifier.fillMaxSize()) {
        key(orientation) { AndroidView({
            (LayoutInflater.from(it).inflate(R.layout.player_texture, null) as PlayerView).apply {
                setKeepContentOnPlayerReset(true)
                // Tap shows or hides the controls. Vertical drag: left half = brightness, right half = volume.
                val detector = GestureDetector(it, object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDown(e: MotionEvent) = true
                    override fun onSingleTapConfirmed(e: MotionEvent): Boolean { onTap(); controls = !controls; return true }
                    // Press and hold plays at 2x; lifting the finger goes straight back to 1x
                    override fun onLongPress(e: MotionEvent) { latest.setPlaybackSpeed(2f); levels.label = "2× speed" }
                    // Double-tap the left third to go back 10 s, the right third to skip 10 s
                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        onTap()
                        when {
                            e.x < width / 3f -> { latest.seekTo((latest.currentPosition - 10_000).coerceAtLeast(0)); levels.label = "−10 s" }
                            e.x > width * 2f / 3f -> { latest.seekTo((latest.currentPosition + 10_000).coerceAtMost(duration.coerceAtLeast(1))); levels.label = "+10 s" }
                            else -> if (latest.isPlaying) latest.pause() else latest.play()
                        }
                        return true
                    }
                    override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                        val start = e1 ?: return false
                        if (abs(dy) <= abs(dx) || start.y > height * 0.8f) return false
                        if (start.x < width / 2f) levels.brightness(dy / height) else levels.volume(dy / height)
                        return true
                    }
                })
                setOnTouchListener { _, event ->
                    val lifted = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
                    if (lifted) latest.setPlaybackSpeed(chosenSpeed)
                    detector.onTouchEvent(event)
                    true
                }
            }
        }, area, update = { it.player = player }, onRelease = { it.player = null }) }
        // The thumbnail covers the black frame until the first video frame is drawn
        if (fade > 0f) AsyncImage(cover, null, area.alpha(fade))
        // Slim glass dock above the action dock: play/pause, time, seek bar, length
        AnimatedVisibility(controls && !locked, Modifier.align(Alignment.BottomCenter), enter = fadeIn(silk()), exit = fadeOut(silk())) {
            Box(Modifier.fillMaxWidth().navBarSafe().padding(start = 16.dp, end = 16.dp, bottom = 84.dp), Alignment.Center) {
                LiquidGlassSurface(Modifier.widthIn(max = 560.dp).fillMaxWidth(), RoundedCornerShape(24.dp), forceDark = true) {
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ if (playing) player.pause() else player.play(); touches++ }) {
                            Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                if (playing) "Pause" else "Play", tint = Color.White)
                        }
                        Text(clock(position), color = Color.White, style = MaterialTheme.typography.labelMedium)
                        Slider(scrubbing ?: if (duration > 0) position.toFloat() / duration else 0f,
                            {
                                if (scrubbing == null) player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                                scrubbing = it; touches++
                                val now = SystemClock.uptimeMillis()
                                if (now - lastSeek[0] >= 60L) { lastSeek[0] = now; player.seekTo((it * duration).toLong()) }
                            }, Modifier.weight(1f).padding(horizontal = 6.dp).semantics { contentDescription = "Seek" },
                            onValueChangeFinished = {
                                player.setSeekParameters(SeekParameters.EXACT)
                                scrubbing?.let { player.seekTo((it * duration).toLong()) }; scrubbing = null
                            })
                        Text(clock(duration), color = Color.White, style = MaterialTheme.typography.labelMedium)
                        // The menu is anchored to this pill and opens upward, clear of the control bar
                        Box {
                            Box(Modifier.widthIn(min = 52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f))
                                .clickable { speedMenu = true; touches++ }.padding(horizontal = 12.dp, vertical = 6.dp),
                                Alignment.Center) {
                                Text(speedLabel(speed), color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                            }
                            AppDropdownMenu(speedMenu, { speedMenu = false }, offset = DpOffset(0.dp, (-8).dp)) {
                                listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { option ->
                                    DropdownMenuItem({ Text(speedLabel(option)) }, { speed = option; speedMenu = false; touches++ },
                                        trailingIcon = { if (option == speed) Icon(Icons.Default.Check, "Selected") })
                                }
                            }
                        }
                    }
                }
            }
        }
        if (failed) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("This device can't play this video", color = Color.White)
            TextButton({ openWith(context, media, Intent.ACTION_VIEW) }) { Text("Open with…", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/**
 * Shows a photo or video handed over by another app. It touches nothing in the library, so any address is safe,
 * including FileProvider ones that are not in MediaStore.
 */
@Composable
fun ExternalViewer(uri: Uri, typeHint: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    val type = remember(uri) { context.contentResolver.getType(uri) ?: typeHint.orEmpty() }
    val media = remember(uri) {
        Media(uri.toString(), 0L, uri.path.orEmpty(), uri.lastPathSegment.orEmpty(), type, type.startsWith("video"),
            0L, 0L, 0L, 0L, "")
    }
    val levels = rememberLevels()
    FullScreen(close, motion = motion) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (media.isVideo) Video(media, true, levels, false, {}, {})
            else ZoomableAsyncImage(uri, media.name, Modifier.fillMaxSize())
            IconButton(close, Modifier.statusBarsPadding().padding(4.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
            }
        }
    }
}
