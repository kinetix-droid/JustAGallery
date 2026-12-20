@file:OptIn(ExperimentalMaterial3Api::class)

package com.justagallery.app.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import android.net.Uri
import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.justagallery.app.R
import com.justagallery.app.data.Prefs
import com.justagallery.app.ui.theme.Cobalt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SortDialog(onClose: () -> Unit) {
    GlassDialog(onClose, confirmButton = { TextButton(onClose) { Text("Done", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        title = { Text("Sort & group") },
        text = {
            Column {
                listOf("newest" to "Date, newest first", "oldest" to "Date, oldest first",
                    "az" to "Name A–Z", "za" to "Name Z–A",
                    "large" to "Size, largest first", "small" to "Size, smallest first").forEach { (key, label) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { Prefs.chooseSort(key); onClose() },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(Prefs.sortMode == key, { Prefs.chooseSort(key); onClose() })
                        Text(label)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("Group by", style = MaterialTheme.typography.labelLarge)
                listOf("month" to "Date (month)", "day" to "Date (day)", "type" to "File type", "none" to "No grouping").forEach { (key, label) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { Prefs.chooseGroup(key) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(Prefs.groupMode == key, { Prefs.chooseGroup(key) })
                        Text(label)
                    }
                }
            }
        })
}

@Composable
fun MoreMenu(
    onSlideshow: () -> Unit, onSettings: () -> Unit, onBin: (() -> Unit)? = null, onHide: (() -> Unit)? = null,
    onSelect: () -> Unit = {}, hasItems: Boolean = true, onViewType: () -> Unit = {}, excludedToggle: Boolean = false
) {
    var sort by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    Box {
        Action(Icons.Default.MoreVert, "More") { menu = true }
        // Opens just below the app bar icons instead of on top of the Search and menu buttons
        AppDropdownMenu(menu, { menu = false }) {
            if (hasItems) {
                DropdownMenuItem({ Text("Select") }, { menu = false; onSelect() })
                DropdownMenuItem({ Text("Slideshow") }, { menu = false; onSlideshow() })
                DropdownMenuItem({ Text("Sort & group") }, { menu = false; sort = true })
            }
            DropdownMenuItem({ Text("View as grid or list") }, { menu = false; onViewType() })
            if (excludedToggle) DropdownMenuItem({ Text("Show excluded folders") },
                { menu = false; Prefs.chooseShowHidden(!Prefs.showHidden) },
                trailingIcon = { if (Prefs.showHidden) Icon(Icons.Default.Check, "On") })
            if (onHide != null) DropdownMenuItem({ Text("Exclude folder") }, { menu = false; onHide() })
            if (onBin != null) DropdownMenuItem({ Text("Bin") }, { menu = false; onBin() })
            DropdownMenuItem({ Text("Settings") }, { menu = false; onSettings() })
        }
    }
    if (sort) SortDialog { sort = false }
}

@Composable
fun ViewTypeDialog(isList: Boolean, onPick: (Boolean) -> Unit, onClose: () -> Unit) {
    GlassDialog(onClose, confirmButton = { TextButton(onClose) { Text("Close", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        title = { Text("View as") },
        text = {
            Column {
                listOf(false to "Grid", true to "List").forEach { (list, label) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(list); onClose() },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(isList == list, { onPick(list); onClose() })
                        Text(label)
                    }
                }
            }
        })
}

/** A Liquid Glass settings card: rim-lit glass, a round icon badge, a title and one line of explanation. */
@Composable
private fun Group(icon: ImageVector, title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().cardSurface(RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Badge(icon)
            Column(Modifier.padding(start = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        content()
    }
}

@Composable
private fun Badge(icon: ImageVector) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer)
        .border(0.8.dp, Color.White.copy(alpha = 0.25f), CircleShape), Alignment.Center) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun Segmented(label: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Text(label, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        options.forEachIndexed { i, text ->
            SegmentedButton(selected == i, { onPick(i) }, SegmentedButtonDefaults.itemShape(i, options.size),
                modifier = Modifier.heightIn(min = 48.dp),
                colors = SegmentedButtonDefaults.colors(activeContainerColor = Cobalt, activeContentColor = Color.White,
                    activeBorderColor = Cobalt),
                icon = {}) { // no tick: the fill shows the choice and the label keeps its full width
                Text(text, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** A switch row at least 56 dp tall; the whole row is the touch target. The note is one short line. */
@Composable
private fun ToggleRow(
    icon: ImageVector?, label: String, on: Boolean, enabled: Boolean = true, note: String? = null, onChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp))
        .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Switch(on, null, enabled = enabled, colors = appSwitchColors())
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector, title: String, subtitle: String, onLongClick: (() -> Unit)? = null, onClick: () -> Unit
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp))
        .tactile(onLongClick = onLongClick, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SettingsScreen(onClose: () -> Unit, onOpenVault: () -> Unit, onOpenBin: () -> Unit) {
    val typeIcons = mapOf("Images" to Icons.Default.Image, "Videos" to Icons.Default.Videocam,
        "GIFs" to Icons.Default.Gif, "RAW" to Icons.Default.Camera, "Screenshots" to Icons.Default.Smartphone)
    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    FullScreen(close, motion = motion) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxSize().systemBarsPadding()) {
                ScreenBar("Settings", close)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Group(Icons.Default.Palette, "Appearance", "Theme mode and surface style") {
                    val themes = listOf("system", "light", "dark", "oled")
                    Text("Theme mode", style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        themes.zip(listOf("System", "Light", "Dark", "OLED")).forEach { (key, label) ->
                            val on = Prefs.theme == key
                            val source = remember { MutableInteractionSource() }
                            val fill by animateColorAsState(if (on) Cobalt else MaterialTheme.colorScheme.surfaceContainerHighest,
                                flagshipSpring(), label = "themeFill")
                            Surface({ Prefs.chooseTheme(key) }, Modifier.weight(1f).heightIn(min = 48.dp).pressScale(source),
                                shape = CircleShape, color = fill, interactionSource = source,
                                contentColor = if (on) Color.White else MaterialTheme.colorScheme.onSurface) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                    val modern = Build.VERSION.SDK_INT >= 31
                    ToggleRow(null, "Wallpaper colors", Prefs.dynamic && modern, modern,
                        if (modern) "Match your wallpaper" else "Needs Android 12 or newer") { Prefs.chooseDynamic(it) }
                    val styles = listOf("solid", "frost", "liquid")
                    Segmented("Surface style", listOf("Solid", "Frosted", "Liquid"), styles.indexOf(Prefs.glassStyle).coerceAtLeast(0)) {
                        Prefs.chooseGlassStyle(styles[it])
                    }
                    Text("Frosted and Liquid Glass shape only floating bars, nav capsules, editor docks and sheets.",
                        Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Group(Icons.Default.GridView, "Grid & Thumbnails", "How your library is laid out") {
                    val columns = listOf(0, 2, 3, 4, 5, 6)
                    Segmented("Grid columns", columns.map { if (it == 0) "Auto" else "$it" }, columns.indexOf(Prefs.columns)) {
                        Prefs.chooseColumns(columns[it])
                    }
                    Segmented("Albums layout", listOf("Grid", "List"), if (Prefs.listView) 1 else 0) { Prefs.chooseList(it == 1) }
                    Segmented("Photos layout", listOf("Grid", "List"), if (Prefs.photosList) 1 else 0) { Prefs.choosePhotosList(it == 1) }
                    ToggleRow(null, "Square thumbnails", Prefs.squareCrop, note = "Off keeps each photo's shape") { Prefs.chooseSquareCrop(it) }
                    ToggleRow(null, "Animate GIFs in grid", Prefs.animateGifs, note = "Off scrolls smoother") { Prefs.chooseAnimateGifs(it) }
                    ToggleRow(null, "Quick filters", Prefs.chips, note = "Selfies, Documents, Videos and more") { Prefs.chooseChips(it) }
                    ToggleRow(null, "On This Day memories", Prefs.memories, note = "Photos from past years above Photos") { Prefs.chooseMemories(it) }
                    ToggleRow(null, "Group burst photos", Prefs.groupBursts, note = "One tile per burst, with a Best Shot picker") { Prefs.chooseGroupBursts(it) }
                    ToggleRow(null, "Show WhatsApp Statuses", Prefs.showWhatsApp, note = "Adds a card on Albums to view and save statuses") { Prefs.chooseShowWhatsApp(it) }
                    val seconds = listOf(3, 5, 10)
                    Segmented("Slideshow speed", seconds.map { "${it}s" }, seconds.indexOf(Prefs.seconds)) {
                        Prefs.chooseSeconds(seconds[it])
                    }
                    Text("Show in library", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                    Prefs.types.forEach { type ->
                        ToggleRow(typeIcons[type], type, type !in Prefs.hiddenTypes) { Prefs.toggleType(type) }
                    }
                }
                Group(Icons.Default.Vibration, "Haptics", "Subtle system vibration, no sounds") {
                    val tick = rememberHapticTick()
                    ToggleRow(Icons.Default.Vibration, "Haptic feedback", Prefs.haptics,
                        note = "PIN keys, editor ruler, selection and favorites") {
                        Prefs.chooseHaptics(it)
                        if (it) tick()
                    }
                }
                Group(Icons.Default.Lock, "Privacy & Vault", "Shortcuts and excluded folders") {
                    ToggleRow(null, "Private Vault on Albums", Prefs.showVaultCard, note = "Shortcut on the Albums page") { Prefs.chooseShowVaultCard(it) }
                    if (!Prefs.showVaultCard) ActionRow(Icons.Default.Lock, "Open Private Vault", "PIN protected", onClick = onOpenVault)
                    ToggleRow(null, "Bin on Albums", Prefs.showBinCard, note = "Shortcut on the Albums page") { Prefs.chooseShowBinCard(it) }
                    val binChoices = listOf(0, 15, 30, 90)
                    Segmented("Bin auto-delete", listOf("Off", "15 days", "30 days", "90 days"), binChoices.indexOf(Prefs.binDays).coerceAtLeast(0)) {
                        Prefs.chooseBinDays(binChoices[it])
                    }
                    Text(if (Prefs.binDays == 0) "Items stay in the Bin until you delete them."
                        else "Items are deleted for good after ${Prefs.binDays} days. Android may ask you to confirm.",
                        Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!Prefs.showBinCard) ActionRow(Icons.Default.Delete, "Open Bin", "Deleted photos and videos") { motion.close(onOpenBin) }
                    var manage by remember { mutableStateOf(false) }
                    ActionRow(Icons.Default.FolderOff, "Excluded folders",
                        if (Prefs.hiddenFolders.isEmpty()) "None. Excluding never deletes files" else "${Prefs.hiddenFolders.size} excluded. Files are never deleted") { manage = true }
                    if (manage) GlassDialog({ manage = false },
                        confirmButton = { TextButton({ manage = false }) { Text("Done", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                        title = { Text("Excluded folders") },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                if (Prefs.hiddenFolders.isEmpty()) Text("Nothing is excluded. Long-press an album and choose Exclude folder.")
                                Prefs.hiddenFolders.sortedBy { it.substringAfter('|') }.forEach { entry ->
                                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(entry.substringAfter('|'), Modifier.weight(1f))
                                        TextButton({ Prefs.unhide(entry) }) { Text("Include", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    }
                                }
                            }
                        })
                }
                AboutCard()
                }
            }
          }
        }
    }
}

@Composable
private fun AboutCard() {
    val context = LocalContext.current
    var licenses by remember { mutableStateOf(false) }
    var storage by remember { mutableStateOf(false) }
    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
    Column(Modifier.fillMaxWidth().cardSurface(RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("About & Storage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The adaptive icon is drawn 108 dp wide with a 66 dp safe zone; scaling it up fills the badge with the emblem
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))) {
                Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.3f; scaleY = 1.3f })
            }
            Column(Modifier.padding(start = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("JustAGallery", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("v$version", Modifier.padding(start = 8.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 10.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Text("Developed by Kinetix Droid", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text("100% Offline • Zero Ads • Zero Tracking", Modifier.clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 14.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
        ActionRow(Icons.Default.Description, "Open-source licenses", "Libraries used by this app") { licenses = true }
        ActionRow(Icons.Default.Storage, "Storage & cache", "See and clear temporary files") { storage = true }
        LinkRow(Icons.Default.Code, "GitHub repository", RepoUrl)
        LinkRow(Icons.Default.PrivacyTip, "Privacy policy", "$RepoUrl/blob/main/PRIVACY.md")
    }
    if (licenses) GlassDialog({ licenses = false }, confirmButton = { TextButton({ licenses = false }) { Text("Close", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        title = { Text("Open-source licenses") },
        text = {
            Text("Apache License 2.0:\nJetpack Compose and AndroidX, Coil, Media3 (ExoPlayer), Room, Telephoto.")
        })
    if (storage) StorageDialog { storage = false }
}

private const val RepoUrl = "https://github.com/kinetix-droid/JustAGallery"

/** Opens [url] in the browser, which does the networking: the app itself needs no internet access. Hold to copy. */
@Composable
private fun LinkRow(icon: ImageVector, title: String, url: String) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    fun copy(message: String) {
        clipboard.setText(AnnotatedString(url))
        Pill.show(message)
    }
    ActionRow(icon, title, "Tap to open, hold to copy", onLongClick = { copy("Link copied") }) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { copy("No browser found. Link copied") }
    }
}

@Composable
private fun StorageDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val sizes by produceState("Checking…", refresh) {
        value = withContext(Dispatchers.IO) {
            val cache = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            val index = context.getDatabasePath("gallery.db").length()
            "Temporary files: ${android.text.format.Formatter.formatShortFileSize(context, cache)}\n" +
                "Photo index: ${android.text.format.Formatter.formatShortFileSize(context, index)}"
        }
    }
    GlassDialog(onClose, title = { Text("Storage & cache") }, text = { Text(sizes) },
        confirmButton = { TextButton(onClose) { Text("Close", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        dismissButton = {
            TextButton({
                context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                refresh++
            }) { Text("Clear temporary files") }
        })
}
