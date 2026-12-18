@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.justagallery.app.ui

import kotlinx.coroutines.flow.combine
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.justagallery.app.data.relativeDir
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import coil.request.Disposable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.ui.text.style.TextAlign
import android.os.Build
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.*
import coil.imageLoader
import com.justagallery.app.data.*
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

private val dateSorts = setOf("newest", "oldest")

// Read-ahead has its own single lane, so it can never jump in front of the tiles that are on screen
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val prefetchLane = Dispatchers.IO.limitedParallelism(1)

/** Which page is showing: a tab, an open folder, or search. */
private data class PageId(val tab: Int, val folder: String?, val searching: Boolean) {
    /** Position in the bottom pill: Photos, Albums, Search. */
    val order get() = if (searching) 2 else tab
}

private class Grouped(val id: PageId?, val source: List<Media>, val groups: Map<String, List<Media>>)

/** Everything a page draws from the list, frozen together so a leaving page keeps its own picture. */
private class Page(
    val id: PageId, val shown: List<Media>, val groups: Map<String, List<Media>>, val chip: String, val search: String?
)

@Composable
fun GalleryScreen(repo: MediaRepository, model: com.justagallery.app.GalleryViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val media by repo.media.collectAsStateWithLifecycle()
    val favoriteList by repo.favorites.collectAsStateWithLifecycle(emptyList())
    val favorites = remember(favoriteList) { favoriteList.toSet() }
    var tab by remember { mutableIntStateOf(0) }
    var folder by remember { mutableStateOf<String?>(null) }
    var chip by remember { mutableStateOf("All") }
    var folderName by remember { mutableStateOf("") } // kept so an emptied folder still shows its own name
    var query by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var selectMode by remember { mutableStateOf(false) }
    var sortDialog by remember { mutableStateOf(false) }
    var showVault by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var folderMode by remember { mutableStateOf<Boolean?>(null) }
    var viewer by remember { mutableStateOf<Pair<List<Media>, Int>?>(null) }
    var trashed by remember { mutableStateOf(emptyList<Media>()) }
    var slides by remember { mutableStateOf(emptyList<Media>()) }
    var binView by remember { mutableStateOf<Int?>(null) }
    var cleanup by remember { mutableStateOf(false) }
    var albumPick by remember { mutableStateOf<Set<String>?>(null) }
    var bubble by remember { mutableStateOf<ScrubBubble?>(null) }
    val listView = Prefs.listView // read here so a change in Settings redraws this screen
    val photosList = Prefs.photosList
    var viewType by remember { mutableStateOf(false) }
    // Scroll positions live in the ViewModel, so coming back from a photo, the editor, Settings or the Vault restores them
    val photoState = model.photoState
    val folderState = model.folderState(folder ?: "")
    val albumState = model.albumState
    val gridState = when { query != null -> model.searchState; folder == null -> photoState; else -> folderState }
    val loaded by repo.loaded.collectAsStateWithLifecycle()
    val cameras by repo.cameras.collectAsStateWithLifecycle()
    val selecting = selectMode || picked.isNotEmpty()
    fun clear() { picked = emptySet(); selectMode = false }
    fun openFolder(id: String) { folder = id }

    // Crop off: a staggered masonry layout with each photo in its natural shape (never in list view)
    val masonry = !Prefs.squareCrop && !Prefs.photosList
    val stagState = when {
        query != null -> model.searchStaggered
        folder == null -> model.photoStaggered
        else -> model.staggeredFolderState(folder ?: "")
    }
    val tick = rememberHapticTick()
    val pace = rememberScrollPace()
    // A new search starts at the top
    LaunchedEffect(query != null) {
        if (query != null) {
            launch { model.searchState.scrollToItem(0) }
            launch { model.searchStaggered.scrollToItem(0) }
        }
    }

    fun refresh() {
        scope.launch {
            repo.sync()
            if (Build.VERSION.SDK_INT >= 30 && repo.hasAccess())
                trashed = withContext(Dispatchers.IO) { loadBin(context) }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }
    LaunchedEffect(Unit) { repo.missingPermissions().let { if (it.isNotEmpty()) ask.launch(it) } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { delay(300); refresh() } }
    val bin = rememberBin({ clear(); viewer = null; binView = null; refresh() }) { uris -> repo.forget(uris) }
    val rename = rememberRenamer { done ->
        clear()
        scope.launch {
            if (Build.VERSION.SDK_INT < 30 && done.isNotEmpty()) {
                delay(1500) // the media scanner needs a moment to list the new names
                repo.sync()
                delay(300)
                done.forEach { (old, path) ->
                    val fresh = repo.media.value.firstOrNull { it.path == path } ?: return@forEach
                    if (fresh.uri != old.uri) {
                        if (old.uri in favorites) repo.setFavorite(fresh.uri, true)
                        Prefs.replaceInAlbums(old.uri, fresh.uri)
                    }
                }
            }
            refresh()
        }
    }
    val moveToVault = rememberVaultMover { clear(); viewer = null; refresh() }
    if (showVault) VaultScreen { showVault = false; refresh() }
    fun openBin() { settings = false; clear(); query = null; tab = 1; folder = "bin" }
    if (settings) SettingsScreen({ settings = false }, onOpenVault = { showVault = true }, onOpenBin = { openBin() })

    if (slides.isNotEmpty()) Slideshow(slides) { slides = emptyList() }
    val open = viewer

    // Sorting and grouping run off the main thread, so the first frame never waits for them
    // The cached list is already newest-first, so the first frame can use it without waiting for a sort
    val firstLive = remember {
        if (Prefs.sortMode == "newest") media.filter { it.uri !in bin.hidden && Prefs.visible(it) } else emptyList()
    }
    val live by produceState(firstLive, media, bin.hidden, Prefs.hiddenTypes,
        Prefs.hiddenFolders, Prefs.showHidden, Prefs.sortMode) {
        value = withContext(Dispatchers.Default) {
            Prefs.sorted(media.filter { it.uri !in bin.hidden && Prefs.visible(it) })
        }
    }
    val albums = remember(live) { live.groupBy { it.bucketId.toString() } }
    val binItems = remember(trashed, media, bin.hidden) {
        if (Build.VERSION.SDK_INT >= 30) trashed else media.filter { it.uri in bin.hidden }
    }
    val search = query
    // Searching runs against a prebuilt index (name, folder, date, type, resolution, camera), off the main thread
    val index by produceState<SearchIndex?>(null, live, cameras, search != null) {
        value = if (search == null) null else withContext(Dispatchers.Default) { buildSearchIndex(live, cameras) }
    }
    val activeChip = if (Prefs.chips) chip else "All"
    val shown = remember(live, albums, binItems, favorites, search, index, folder, tab, activeChip, Prefs.virtualAlbums) {
        when {
            search != null -> index?.find(search).orEmpty()
            folder == "bin" -> binItems
            folder == "fav" -> live.filter { it.uri in favorites }
            folder?.startsWith("v:") == true -> {
                val members = Prefs.virtualAlbums[folder.orEmpty().removePrefix("v:")].orEmpty()
                live.filter { it.uri in members }
            }
            folder != null -> albums[folder].orEmpty()
            tab == 1 -> emptyList()
            activeChip == "Screenshots" -> live.filter { it.bucketName.contains("screenshot", true) }
            activeChip == "Videos" -> live.filter { it.isVideo }
            activeChip == "Recently Added" -> {
                val since = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
                live.filter { it.dateTaken >= since }
            }
            activeChip == "Large files" -> live.filter { it.size >= 50_000_000L }
            else -> live
        }
    }
    // Date sorts group by month in strict time order. Other sorts show one flat list.
    val pageId = PageId(tab, folder, search != null)
    val grouped by produceState(Grouped(null, emptyList(), emptyMap()), pageId, shown, Prefs.sortMode, Prefs.groupMode) {
        value = withContext(Dispatchers.Default) {
            val dated = { pattern: String ->
                val format = SimpleDateFormat(pattern, Locale.getDefault())
                shown.groupBy { if (it.dateTaken == 0L) "Items" else format.format(Date(it.dateTaken)) }
            }
            val groups = when {
                Prefs.groupMode == "none" -> mapOf("All items" to shown)
                Prefs.groupMode == "type" -> shown.groupBy {
                    when { it.isVideo -> "Videos"; it.mimeType == "image/gif" -> "GIFs"; else -> "Images" }
                }
                Prefs.sortMode !in dateSorts -> mapOf("Sorted list" to shown)
                Prefs.groupMode == "day" -> dated("EEE, d MMM yyyy")
                else -> dated("MMMM yyyy")
            }
            Grouped(pageId, shown, groups)
        }
    }
    // The next page is only handed to the transition once its groups are ready, so it never slides in empty
    val lastPage = remember { arrayOfNulls<Page>(1) }
    val page = remember(pageId, shown, grouped, activeChip, search) {
        val ready = grouped.id == pageId && grouped.source == shown
        val held = lastPage[0]
        if (ready || held == null) Page(pageId, shown, grouped.groups, activeChip, search).also { lastPage[0] = it }
        else held
    }
    val slots = remember {
        arrayOf(PageId(0, null, false) to null, PageId(1, null, false) to null, PageId(0, null, true) to "")
            .map { (id, text) -> Page(id, emptyList(), emptyMap(), "All", text) }.toTypedArray()
    }
    val albumList = remember(albums, live, Prefs.sortMode, Prefs.pinned, Prefs.virtualAlbums) {
        val all = albums.map { AlbumEntry(it.key, it.value[0].bucketName, it.value) } +
            Prefs.virtualAlbums.map { (name, uris) -> AlbumEntry("v:$name", name, live.filter { it.uri in uris }) }
        // Two folders can share a name (Pictures/JustAGallery and Movies/JustAGallery), so say which is which
        val repeated = all.groupingBy { it.name }.eachCount()
        val named = all.map { e ->
            val top = e.items.firstOrNull()?.let { relativeDir(it.path).substringBefore('/') }.orEmpty()
            if ((repeated[e.name] ?: 0) > 1 && !e.id.startsWith("v:") && top.isNotEmpty()) AlbumEntry(e.id, "${e.name} ($top)", e.items) else e
        }
        val ordered = when (Prefs.sortMode) {
            "az" -> named.sortedBy { it.name.lowercase() }
            "za" -> named.sortedByDescending { it.name.lowercase() }
            "large" -> named.sortedByDescending { e -> e.items.sumOf { it.size } }
            "small" -> named.sortedBy { e -> e.items.sumOf { it.size } }
            "oldest" -> named.sortedBy { e -> e.items.maxOfOrNull { it.dateTaken } ?: 0L }
            else -> named.sortedByDescending { e -> e.items.maxOfOrNull { it.dateTaken } ?: 0L }
        }
        ordered.sortedByDescending { it.id in Prefs.pinned }
    }
    val chosen = remember(shown, picked) { shown.filter { it.uri in picked } }
    // Items that leave the list (moved, deleted, restored, vaulted) are dropped from the selection at once
    LaunchedEffect(shown) {
        val present = shown.mapTo(HashSet()) { it.uri }
        if (picked.any { it !in present }) picked = picked.filterTo(HashSet()) { it in present }
    }
    // Keeps rows decoded on both sides of the screen, so scrolling either way finds thumbnails ready. It waits 90 ms,
    // so a fast fling never queues work it will skip past. Visible tiles always go first (newest request first).
    val loader = context.imageLoader
    LaunchedEffect(gridState, stagState, shown, masonry) {
        val jobs = HashMap<String, Disposable>()
        try {
            snapshotFlow {
                if (masonry) {
                    val v = stagState.layoutInfo.visibleItemsInfo
                    Triple(v.minByOrNull { it.index }?.key as? String, v.maxByOrNull { it.index }?.key as? String,
                        v.maxOfOrNull { it.lane + 1 } ?: 3)
                } else {
                    val v = gridState.layoutInfo.visibleItemsInfo
                    Triple(v.firstOrNull()?.key as? String, v.lastOrNull()?.key as? String, v.maxOfOrNull { it.column + 1 } ?: 3)
                }
            }.combine(snapshotFlow { pace.fast.value }) { window, paused -> if (paused) Triple(null, null, 0) else window }
                .collect { (firstKey, lastKey, columns) ->
                if (lastKey == null) return@collect
                val last = shown.indexOfFirst { it.uri == lastKey }
                val first = if (firstKey == null) -1 else shown.indexOfFirst { it.uri == firstKey }
                if (last < 0) return@collect
                val wanted = shown.subList(last + 1, minOf(shown.size, last + 1 + columns * 5)) +
                    (if (first > 0) shown.subList(maxOf(0, first - columns * 3), first).asReversed() else emptyList())
                // Only the difference changes, so a fling never cancels work that is still ahead of it
                val keep = wanted.mapTo(HashSet()) { it.uri }
                jobs.keys.filter { it !in keep }.forEach { jobs.remove(it)?.dispose() }
                wanted.forEach {
                    if (it.uri !in jobs) jobs[it.uri] = loader.enqueue(thumbRequest(context, it).newBuilder()
                        .data(Thumb(it, gridThumbPx(Prefs.columns), ahead = true)).fetcherDispatcher(prefetchLane).build())
                }
            }
        } finally { jobs.values.forEach { it.dispose() } }
    }
    var columnBadge by remember { mutableStateOf(false) }
    var firstColumns by remember { mutableStateOf(true) }
    LaunchedEffect(Prefs.columns) {
        if (firstColumns) { firstColumns = false; return@LaunchedEffect }
        columnBadge = true; delay(900); columnBadge = false
    }
    if (columnBadge) androidx.compose.ui.window.Popup(alignment = Alignment.BottomCenter,
        offset = androidx.compose.ui.unit.IntOffset(0,
            with(androidx.compose.ui.platform.LocalDensity.current) { -110.dp.roundToPx() })) {
        Text("${if (Prefs.columns == 0) 4 else Prefs.columns} columns", Modifier.glass(CircleShape)
            .padding(horizontal = 18.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
    }
    val cells = if (photosList) GridCells.Fixed(1) else if (Prefs.columns == 0) GridCells.Adaptive(110.dp) else GridCells.Fixed(Prefs.columns)

    BackHandler(selecting || search != null || folder != null || tab == 1) {
        when {
            selecting -> clear()
            search != null -> query = null
            folder != null -> folder = null
            else -> tab = 0
        }
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    when {
                        selecting -> Action(Icons.Default.Close, "Cancel selection") { clear() }
                        search != null -> Action(Icons.AutoMirrored.Filled.ArrowBack, "Back") { query = null }
                        folder != null -> Action(Icons.AutoMirrored.Filled.ArrowBack, "Back") { folder = null }
                    }
                },
                title = {
                    val title = when {
                        selecting -> if (chosen.isEmpty()) "Select items" else "${chosen.size} selected"
                        folder == "bin" -> "Bin"
                        folder == "fav" -> "Favorites"
                        folder != null -> folderName.ifEmpty { albums[folder]?.firstOrNull()?.bucketName ?: "Album" }
                        tab == 0 -> "Photos"
                        else -> "Albums"
                    }
                    if (search != null && !selecting) TextField(search, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
                        placeholder = { Text("Search photos, folders, dates…") })
                    else Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                actions = {
                    if (selecting) {
                        val everything = shown.isNotEmpty() && chosen.size == shown.size
                        Action(Icons.Default.SelectAll, if (everything) "Deselect all" else "Select all") {
                            picked = if (everything) emptySet() else shown.map { it.uri }.toSet()
                        }
                        if (folder != "bin") {
                            Action(Icons.Default.Favorite, "Favorite selected") {
                                // Removes only when everything picked is already a favorite
                                val items = chosen
                                tick()
                                clear() // leave selection first, so a second tap cannot queue another toggle
                                if (items.isNotEmpty()) scope.launch {
                                    val add = items.any { it.uri !in favorites }
                                                                        items.forEach { repo.setFavorite(it.uri, add) }
                                    Pill.show(if (add) "Added to Favorites" else "Removed from Favorites")
                                }
                            }
                            var overflow by remember { mutableStateOf(false) }
                            Box {
                                Action(Icons.Default.MoreVert, "More") { overflow = true }
                                DropdownMenu(overflow, { overflow = false }) {
                                    fun close(then: () -> Unit) { overflow = false; then() }
                                    DropdownMenuItem({ Text("Rename") }, { close { rename(chosen) } }, enabled = chosen.isNotEmpty())
                                    if (Build.VERSION.SDK_INT >= 29) DropdownMenuItem({ Text("Copy to") },
                                        { close { folderMode = false } }, enabled = chosen.isNotEmpty())
                                    DropdownMenuItem({ Text("Move to Vault") }, { close { moveToVault(chosen) } },
                                        enabled = chosen.isNotEmpty())
                                    DropdownMenuItem({ Text("Add to album") }, { close { albumPick = picked } },
                                        enabled = picked.isNotEmpty())
                                    if (folder?.startsWith("v:") == true) DropdownMenuItem({ Text("Remove from album") },
                                        { close { Prefs.removeFromAlbum(folder.orEmpty().removePrefix("v:"), picked); clear() } })
                                }
                            }
                        }
                        FolderActions(chosen, live, folderMode, { folderMode = null }) { folderMode = null; clear(); refresh() }
                    } else if (folder != "bin") {
                        if (folder == null && search == null) Action(Icons.Outlined.PhotoCamera, "Camera") {
                            runCatching {
                                context.startActivity(android.content.Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                            }.onFailure { Pill.show("No camera app found") }
                        }
                        MoreMenu(
                            onSlideshow = { slides = (if (shown.isEmpty()) live else shown).filter { !it.isVideo } },
                            onSettings = { settings = true },
                            onBin = if (Prefs.showBinCard) null else ({ openBin() }),
                            onHide = albums[folder]?.firstOrNull()?.let { first ->
                                { Prefs.hide("${first.bucketId}|${first.bucketName}"); folder = null; Pill.show("Excluded '${first.bucketName}'") }
                            },
                            onSelect = { selectMode = true },
                            hasItems = shown.isNotEmpty(),
                            onViewType = { viewType = true },
                            excludedToggle = tab == 1 && folder == null && search == null
                        )
                        Action(if (search == null) Icons.Default.Search else Icons.Default.Close, "Search") {
                            query = if (search == null) "" else null
                        }
                    } else if (binItems.isNotEmpty()) {
                        TextButton({ bin.empty(binItems) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Text("Empty Bin", maxLines = 1)
                        }
                        TextButton({ selectMode = true }) { Text("Select") }
                    }
                }
            )
        },
        bottomBar = {
            AnimatedVisibility(selecting && chosen.isNotEmpty(), enter = EnterTransition.None,
                exit = slideOutVertically(silk()) { it } + fadeOut(silk())) {
              ActionBar(
                if (folder == "bin") listOf(
                    BarAction(Icons.Default.Refresh, "Restore") { bin.restore(chosen) },
                    BarAction(Icons.Default.Delete, "Delete permanently") { bin.delete(chosen) }
                ) else buildList {
                    add(BarAction(Icons.Default.Share, "Share") { share(context, chosen) })
                    if (Build.VERSION.SDK_INT >= 29)
                        add(BarAction(Icons.AutoMirrored.Filled.DriveFileMove, "Move") { folderMode = true })
                    add(BarAction(Icons.Default.Delete, "Bin") { bin.toBin(chosen) })
                }.map { action -> BarAction(action.icon, action.label) { if (chosen.isNotEmpty()) action.onClick() } }
              )
            }
        }
    ) { padding ->
        val pageContent: @Composable (Page) -> Unit = { current ->
        // These names shadow the live ones on purpose: a page only ever draws its own tab, folder and list
        val tab = current.id.tab
        val folder = current.id.folder
        val search = current.search
        val shown = current.shown
        val groups = current.groups
        val gridState = when { current.id.searching -> model.searchState; folder == null -> model.photoState
            else -> model.folderState(folder) }
        val stagState = when { current.id.searching -> model.searchStaggered; folder == null -> model.photoStaggered
            else -> model.staggeredFolderState(folder) }
        val timeline = remember(groups) {
            var next = 0
            groups.map { (title, list) -> (next to title).also { next += 1 + list.size } }
        }
        val timelineTotal = remember(groups) { groups.values.sumOf { it.size + 1 } }
        Column(Modifier.fillMaxSize()) {
            if (!repo.hasAccess()) TactileButton({ ask.launch(repo.missingPermissions()) }, Modifier.padding(horizontal = 16.dp), tonal = true) { Text("Allow access to photos") }
            val albumPage = tab == 1 && folder == null && search == null
            if (tab == 0 && folder == null && search == null && Prefs.chips) LazyRow(
                contentPadding = PaddingValues(start = 16.dp, end = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(listOf("All", "Screenshots", "Videos", "Recently Added", "Large files")) {
                    TactileChip(chip == it, it) { chip = it; clear(); scope.launch { photoState.scrollToItem(0); model.photoStaggered.scrollToItem(0) } }
                }
            }
            if (albumPage) {
                val favoriteCount = remember(live, favorites) { live.count { it.uri in favorites } }
                // Two cards per row on phones, all four in one row on tablets
                val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
                val cards = buildList<@Composable (Modifier) -> Unit> {
                    add { m -> QuickCard("Favorites", itemCount(favoriteCount), Icons.Default.Favorite, MaterialTheme.colorScheme.tertiaryContainer, m) { openFolder("fav") } }
                    if (Prefs.showBinCard) add { m -> QuickCard("Bin", itemCount(binItems.size), Icons.Default.Delete, MaterialTheme.colorScheme.errorContainer, m) { clear(); openFolder("bin") } }
                    if (Prefs.showVaultCard) add { m -> QuickCard("Private Vault", "PIN protected", Icons.Default.Lock, MaterialTheme.colorScheme.secondaryContainer, m, tag = true) { showVault = true } }
                    add { m -> QuickCard("Cleanup", "Free up space", Icons.Default.CleaningServices, MaterialTheme.colorScheme.primaryContainer, m) { cleanup = true } }
                }
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cards.chunked(if (wide) 4 else 2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { it(Modifier.weight(1f)) }
                            if (row.size == 1) Spacer(Modifier.weight(1f)) // a lone card keeps half width
                        }
                    }
                }
                if (sortDialog) SortDialog { sortDialog = false }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Albums", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ albumPick = emptySet() }) { Text("New album") }
                        AssistChip({ sortDialog = true }, { Text("${Prefs.sortLabel()} ↓↑") }, shape = CircleShape)
                    }
                }
                AlbumsBody(albumList, listView, model.albumListState, albumState) { folderName = it.name; openFolder(it.id) }
            } else if (shown.isEmpty() && folder != null) {
                when (folder) {
                    "bin" -> EmptyState(Icons.Outlined.DeleteOutline, "Bin is empty", "Deleted photos and videos wait here until you restore or remove them")
                    "fav" -> EmptyState(Icons.Default.Favorite, "No favorites yet", "Tap the heart on any photo to keep it here")
                    else -> EmptyState(Icons.Outlined.FolderOpen, "This folder is empty", "Photos and videos you add will appear here")
                }
            } else if (shown.isEmpty()) {
                // Until the saved list is read there is nothing to say yet, so show nothing rather than "empty"
                if (loaded) emptyFor(current.chip, search).let { (icon, title, subtitle) -> EmptyState(icon, title, subtitle) }
            } else if (folder == "bin" && search == null) {
                BinGrid(shown, picked, selecting, gridState, cells, photosList,
                    onToggle = { uri -> picked = if (uri in picked) picked - uri else picked + uri },
                    onOpen = { binView = it })
            } else if (masonry) {
                LazyVerticalStaggeredGrid(
                    if (Prefs.columns == 0) StaggeredGridCells.Adaptive(110.dp) else StaggeredGridCells.Fixed(Prefs.columns),
                    Modifier.pinchColumns(Prefs.columns) { Prefs.chooseColumns(it) }
                        .timelineScrubber(stagState, timeline, timelineTotal) { bubble = it },
                    state = stagState,
                    contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 100.dp),
                    verticalItemSpacing = 4.dp,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    groups.forEach { (title, list) ->
                        item(key = title, span = StaggeredGridItemSpan.FullLine, contentType = "header") {
                            GroupHeader(title, list.size, selecting, list.all { it.uri in picked }) { on ->
                                val ids = list.map { it.uri }
                                picked = if (on) picked + ids else picked - ids.toSet()
                            }
                        }
                        items(list, key = { it.uri }, contentType = { it.isVideo }) { m ->
                            fun toggle() { picked = if (m.uri in picked) picked - m.uri else picked + m.uri }
                            MediaTile(m, m.uri in picked, selecting, false, onToggle = { toggle() },
                                onClick = { if (selecting) toggle() else viewer = shown to shown.indexOf(m) },
                                aspect = tileAspect(m))
                        }
                    }
                }
            } else {
                LazyVerticalGrid(cells,
                    Modifier
                        .then(if (photosList) Modifier else Modifier.pinchColumns(Prefs.columns) { Prefs.chooseColumns(it) })
                        .timelineScrubber(gridState, timeline, timelineTotal) { bubble = it }, state = gridState,
                    contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 100.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    groups.forEach { (title, list) ->
                        item(key = title, span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                            GroupHeader(title, list.size, selecting, list.all { it.uri in picked }) { on ->
                                val ids = list.map { it.uri }
                                picked = if (on) picked + ids else picked - ids.toSet()
                            }
                        }
                        items(list, key = { it.uri }, contentType = { it.isVideo }) { m ->
                            fun toggle() { picked = if (m.uri in picked) picked - m.uri else picked + m.uri }
                            MediaTile(m, m.uri in picked, selecting, photosList, onToggle = { toggle() }) {
                                if (selecting) toggle() else viewer = shown to shown.indexOf(m)
                            }
                        }
                    }
                }
            }
        }
        }
        // Photos, Albums and Search stay mounted; switching only moves their layers. Folders open on top.
        val inFolder = page.id.folder != null
        if (!inFolder) slots[page.id.order] = page
        CompositionLocalProvider(LocalScrollPace provides pace.fast) {
        Box(Modifier.fillMaxSize().padding(padding).nestedScroll(pace.connection)) {
            slots.forEachIndexed { i, slot ->
                key(i) {
                    val active = !inFolder && page.id.order == i
                    val shownness = animateFloatAsState(if (active) 1f else 0f,
                        tween(160, easing = FastOutSlowInEasing), label = "tab")
                    Box(Modifier.fillMaxSize().zIndex(if (active) 1f else 0f).graphicsLayer {
                        val v = shownness.value
                        alpha = v
                        // A hidden tab is parked off screen, out of reach of fingers
                        val side = if (i < page.id.order) -1 else 1
                        translationX = if (v == 0f) size.width * 2 else side * (1f - v) * size.width * 0.06f
                    }.ignoreTouches(!active)) { pageContent(slot) }
                }
            }
            AnimatedContent(
                targetState = page.takeIf { inFolder }, modifier = Modifier.fillMaxSize().zIndex(2f),
                contentKey = { it?.id }, label = "folder",
                transitionSpec = {
                    (fadeIn(silk()) + scaleIn(silk(), initialScale = 0.96f)) togetherWith
                        (fadeOut(silk()) + scaleOut(silk(), targetScale = 0.96f))
                }
            ) { if (it != null) pageContent(it) else Box(Modifier.fillMaxSize()) }
        }
        }
    }
    AnimatedVisibility(!selecting && folder == null,
        Modifier.align(Alignment.BottomCenter).navBarSafe().padding(bottom = 12.dp),
        enter = EnterTransition.None, exit = slideOutVertically(silk()) { it } + fadeOut(silk())) {
        GlassNavPill(selected = if (search != null) 2 else tab, modifier = Modifier) { index ->
            when (index) {
                2 -> { tab = 0; folder = null; clear(); query = "" }
                else -> { tab = index; folder = null; query = null; clear() }
            }
        }
    }
    bubble?.let { b ->
        LiquidGlassSurface(Modifier.align(Alignment.TopEnd).padding(end = 28.dp)
            .offset { androidx.compose.ui.unit.IntOffset(0, (b.y - 20.dp.toPx()).toInt().coerceAtLeast(0)) }, CircleShape) {
            Text(b.label, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface)
        }
    }
    open?.let { Viewer(it.first, it.second, favorites, repo, bin, moveToVault) { viewer = null } }
    binView?.let { BinViewer(binItems, it, bin) { binView = null } }
    if (cleanup) CleanupScreen(live, bin) { cleanup = false }
    if (viewType) {
        val albumsPage = tab == 1 && folder == null && search == null
        ViewTypeDialog(if (albumsPage) listView else photosList,
            { if (albumsPage) Prefs.chooseList(it) else Prefs.choosePhotosList(it) }) { viewType = false }
    }
    albumPick?.let { uris -> AlbumPicker(uris, { albumPick = null }) { albumPick = null; clear() } }
    }
}

/** Floating Liquid Glass pill: Photos | Albums | Search. It floats up on the flagship spring and every item bounces. */
@Composable
private fun GlassNavPill(selected: Int, modifier: Modifier, onPick: (Int) -> Unit) {
    val items = listOf("Photos" to Icons.Default.Home, "Albums" to Icons.Default.Menu, "Search" to Icons.Default.Search)
    LiquidGlassSurface(modifier.riseIn(), CircleShape) {
        Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items.forEachIndexed { i, (label, icon) ->
                val on = selected == i
                val source = remember { MutableInteractionSource() }
                val tint by animateColorAsState(if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    flagshipSpring(), label = "navTint")
                val fill by animateColorAsState(MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (on) 0.88f else 0f),
                    flagshipSpring(), label = "navFill")
                Row(Modifier.pressScale(source).clip(CircleShape).background(fill)
                    .clickable(source, LocalIndication.current) { onPick(i) }
                    .heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(icon, null, Modifier.size(20.dp), tint = tint)
                    Text(label, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1)
                }
            }
        }
    }
}

/** Icon, title and explanation for a list that has nothing to show, so no screen is ever blank. */
private fun emptyFor(chip: String, search: String?): Triple<ImageVector, String, String> = when {
    search != null && search.isBlank() -> Triple(Icons.Default.Search, "Search your library",
        "Try a name, folder, month like Oct 2026, file type like .dng, camera or resolution")
    search != null -> Triple(Icons.Default.Search, "No results for \"${search.trim()}\"",
        "Check the spelling, or try a month, folder or file type")
    chip == "Large files" -> Triple(Icons.Default.Storage, "No large files",
        "Photos and videos of 50 MB or more appear here")
    chip == "Videos" -> Triple(Icons.Default.Videocam, "No videos yet", "Videos on this device appear here")
    chip == "Screenshots" -> Triple(Icons.Default.Smartphone, "No screenshots yet", "Screenshots you take appear here")
    chip == "Recently Added" -> Triple(Icons.Default.Schedule, "Nothing new this week",
        "Photos and videos from the last 7 days appear here")
    else -> Triple(Icons.Default.Image, "No photos or videos yet", "Photos and videos on this device appear here")
}

@Composable
private fun EmptyState(icon: ImageVector, title: String, subtitle: String) {
    Column(Modifier.fillMaxSize().padding(32.dp).widthIn(max = 420.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
            Alignment.Center) {
            Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text(title, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
    }
}

/** A month (or day, or type) title with its item count; in selection mode a checkbox selects the whole group. */
@Composable
private fun GroupHeader(title: String, count: Int, selecting: Boolean, allPicked: Boolean, onAll: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (selecting) {
            Checkbox(allPicked, onAll)
            Spacer(Modifier.width(10.dp))
        }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(itemCount(count), Modifier.clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .padding(horizontal = 11.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun QuickCard(
    title: String, subtitle: String, icon: ImageVector, badge: Color, modifier: Modifier, tag: Boolean = false,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    Card(onClick, modifier.height(60.dp).pressScale(source), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), interactionSource = source) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(badge), Alignment.Center) {
                Icon(icon, null, Modifier.size(19.dp))
            }
            Column(Modifier.padding(start = 10.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (tag) Text(subtitle, Modifier.padding(top = 2.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f))
                    .padding(horizontal = 8.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1)
                else Text(subtitle, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}
