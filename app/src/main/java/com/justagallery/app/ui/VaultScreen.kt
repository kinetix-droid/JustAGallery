// Copyright (c) 2026 Kinetix Droid — JustAGallery (MIT License)
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@file:Suppress("UnsafeOptInUsageError")

package com.justagallery.app.ui

import android.Manifest
import androidx.compose.ui.text.style.TextOverflow
import android.content.pm.PackageManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import com.justagallery.app.data.IntruderCamera
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.ui.graphics.Brush
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.justagallery.app.data.Media
import com.justagallery.app.data.Prefs
import com.justagallery.app.data.Vault
import com.justagallery.app.data.VaultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.io.File
import me.saket.telephoto.zoomable.coil.ZoomableAsyncImage

private const val WARNING = "Warning: Your Private Vault is 100% offline with zero cloud backup. If you forget your PIN " +
    "or uninstall JustAGallery, all hidden photos and videos will be permanently deleted and cannot be recovered. " +
    "Use \"Export encrypted backup\" in the Vault menu to keep a password-protected copy."
private const val BIOMETRIC = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.BIOMETRIC_STRONG

@Composable
private fun CountdownWarning(label: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var left by remember { mutableIntStateOf(3) }
    LaunchedEffect(Unit) { while (left > 0) { delay(1000); left-- } }
    GlassDialog(onDismissRequest = onDismiss, title = { Text("Warning") }, text = { Text(WARNING) },
        confirmButton = { TextButton(onConfirm, enabled = left == 0) { Text(if (left > 0) "$label (${left}s)" else label) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", maxLines = 1, overflow = TextOverflow.Ellipsis) } })
}

@Composable
private fun PadKey(onClick: () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val tick = rememberHapticTick()
    Surface({ tick(); onClick() }, Modifier.size(76.dp).pressScale(source), shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh, interactionSource = source,
        border = BorderStroke(1.dp, Brush.verticalGradient(listOf(Color(0x664F8EF7), Color(0x144F8EF7))))) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { content() }
    }
}

/** Round keypad. With a known [autoLength] it submits by itself the moment that many digits are entered. */
@Composable
internal fun PinPad(
    title: String, error: String?, autoLength: Int, onSubmit: (String) -> Unit,
    footer: @Composable ColumnScope.() -> Unit = {}
) {
    var pin by remember { mutableStateOf("") }
    fun press(digit: Char) {
        if (pin.length >= 6) return
        pin += digit
        if (autoLength > 0 && pin.length == autoLength) { onSubmit(pin); pin = "" }
    }
    LiquidGlassSurface(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        RoundedCornerShape(24.dp)) {
    Column(Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), CircleShape), Alignment.Center) {
            Icon(Icons.Default.Shield, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary)
            Icon(Icons.Default.Lock, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "PIN, ${pin.length} digits entered" },
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(if (autoLength > 0) autoLength else 6) { i ->
                val dot by animateColorAsState(
                    // Empty dots are 3:1 against the card, so the entered count is readable at a glance
                    if (i < pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    flagshipSpring(), label = "pinDot")
                Box(Modifier.size(14.dp).clip(CircleShape).background(dot))
            }
        }
        Text(error ?: " ", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        listOf("123", "456", "789").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                row.forEach { d -> PadKey({ press(d) }) { Text(d.toString(), style = MaterialTheme.typography.headlineSmall) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            PadKey({ pin = pin.dropLast(1) }) { Icon(Icons.AutoMirrored.Filled.Backspace, "Delete digit") }
            PadKey({ press('0') }) { Text("0", style = MaterialTheme.typography.headlineSmall) }
            if (autoLength == 0) PadKey({ if (pin.length in 4..6) { onSubmit(pin); pin = "" } }) {
                Icon(Icons.Default.Check, "Confirm")
            } else Spacer(Modifier.size(76.dp))
        }
        footer()
    }
    }
}

/** Warning first (with a 3 second lock), then choose and confirm a PIN. */
@Composable
private fun PinSetup(onCreated: (Int) -> Unit, onCancel: () -> Unit, warn: Boolean = true) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(if (warn) 0 else 1) }
    var first by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    if (step == 0) CountdownWarning("I Understand", { step = 1 }, onCancel)
    else PinPad(if (step == 1) "Create a Vault PIN" else "Confirm your PIN", error, if (step == 1) 0 else first.length, { pin ->
        val gaps = pin.zipWithNext { a, b -> b - a }
        // 0000, 1234 and 4321 are the first guesses anyone makes
        if (step == 1 && gaps.distinct().size == 1 && gaps[0] in -1..1) error = "Too easy to guess. Try another PIN."
        else if (step == 1) { first = pin; error = null; step = 2 }
        else if (pin == first) scope.launch {
            withContext(Dispatchers.IO) { Vault.setPin(context, pin) }
            onCreated(pin.length)
        } else { error = "The PINs did not match"; step = 1 }
    }) { TextButton(onCancel) { Text("Cancel", maxLines = 1, overflow = TextOverflow.Ellipsis) } }
}

@Composable
fun VaultScreen(onClose: () -> Unit) {
    SecureWhile() // PIN pad, hidden photos and backups never reach screenshots or the recent-apps thumbnail
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var setUp by remember { mutableStateOf<Boolean?>(null) }
    var pinLength by remember { mutableIntStateOf(0) }
    var unlocked by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var resetting by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf(false) }
    var decoy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val length = withContext(Dispatchers.IO) { if (Vault.isSetUp(context)) Vault.pinLength(context) else -1 }
        pinLength = length.coerceAtLeast(0)
        setUp = length >= 0
    }
    DisposableEffect(Unit) { onDispose { Vault.clearTemp(context) } }
    // Home, Recents or screen off locks the Vault at once. The one exception is our own backup file picker.
    var picking by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (!picking && Prefs.vaultLockOnMinimize) {
            unlocked = false
            decoy = false
            changing = false
            Vault.clearTemp(context)
        }
    }
    // FLAG_SECURE (no Recents preview, screenshots or screen recordings) is handled by SecureWhile() above and MainActivity

    val activity = context.findActivity() as? FragmentActivity
    // Off by default: Android can only offer the fingerprints enrolled for the lock screen
    val fingerprint = Prefs.vaultFingerprint && activity != null && BiometricManager.from(context).canAuthenticate(BIOMETRIC) == BiometricManager.BIOMETRIC_SUCCESS
    fun askFingerprint() {
        val host = activity ?: return
        BiometricPrompt(host, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { decoy = false; unlocked = true }
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Private Vault")
            .setNegativeButtonText("Use PIN").setAllowedAuthenticators(BIOMETRIC).build())
    }
    // The PIN screen is drawn first, so the system dialog never sits over an empty window
    LaunchedEffect(setUp) { if (setUp == true && !unlocked && fingerprint) { delay(350); askFingerprint() } }

    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    FullScreen(close, motion = motion) {
        VaultTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when {
                setUp == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                setUp == false -> Column(
                    Modifier.systemBarsPadding().navigationBarsPadding().fillMaxSize().padding(bottom = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    PinSetup({ pinLength = it; setUp = true; unlocked = true }, close)
                }
                !unlocked -> Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = { ScreenBar("Private Vault", close, Modifier.statusBarsPadding()) }
                ) { padding ->
                    // The scaffold padding already holds the navigation bar, so only its top is taken: no double gap
                    Box(Modifier.padding(top = padding.calculateTopPadding()).navigationBarsPadding().fillMaxSize()) {
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f), Color.Transparent))))
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        PinPad("Enter your PIN", error, pinLength, { pin ->
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { Vault.checkPin(context, pin) }
                                when {
                                    result == 0 -> { error = null; decoy = false; unlocked = true }
                                    result == -2 -> { error = null; decoy = true; unlocked = true }
                                    result == -3 -> { error = "Too many wrong PINs. The Vault was erased."; setUp = false; pinLength = 0 }
                                    result > 0 -> error = "Too many attempts. Try again in ${result}s"
                                    else -> {
                                        error = "Wrong PIN"
                                        // Optional Intruder Selfie: silent, front camera, kept encrypted inside the Vault
                                        val after = Prefs.vaultIntruder
                                        if (after > 0 && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                            val tries = withContext(Dispatchers.IO) { Vault.security(context).fails }
                                            if (tries >= after) {
                                                val jpeg = IntruderCamera.capture(context)
                                                if (jpeg != null && withContext(Dispatchers.IO) { Vault.items(context).count { it.name.startsWith("Intruder_") } } < 10)
                                                    Vault.addIntruder(context, jpeg, System.currentTimeMillis())
                                            }
                                        }
                                    }
                                }
                            }
                        }) {
                            if (fingerprint) Surface({ askFingerprint() }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Fingerprint, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                                    Column(Modifier.padding(start = 12.dp)) {
                                        Text("Unlock with biometrics", style = MaterialTheme.typography.titleSmall)
                                        Text("Face or fingerprint. Your PIN always works.", style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            TextButton({ resetting = true }) { Text("Forgot PIN? Reset Vault", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    }
                }
                changing -> Column(Modifier.systemBarsPadding().fillMaxSize().padding(bottom = 32.dp),
                    Arrangement.Bottom, Alignment.CenterHorizontally) {
                    PinSetup({ pinLength = it; changing = false; Pill.show("PIN changed") }, { changing = false },
                        warn = false)
                }
                else -> VaultContent(decoy = decoy, onLock = { unlocked = false; decoy = false }, onClose = close, onChangePin = { changing = true }, onPicking = { picking = it })
            }
        }
    
        }
    }
    if (resetting) CountdownWarning("I Understand", {
        Vault.reset(context)
        resetting = false
        unlocked = false
        setUp = false
    }, { resetting = false })
}

@Composable
private fun VaultContent(decoy: Boolean, onChangePin: () -> Unit, onLock: () -> Unit, onClose: () -> Unit, onPicking: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    PanicLocks(Prefs.vaultFlipLock, Prefs.vaultShakeLock, onLock)
    var settings by remember { mutableStateOf(false) }
    var decoySetup by remember { mutableStateOf(false) }
    var secVersion by remember { mutableIntStateOf(0) }
    var realPinLength by remember { mutableIntStateOf(0) }
    val sec by produceState(Vault.Security(false, false, 0L, 0, 0), secVersion, decoy) {
        value = if (decoy) Vault.Security(false, false, 0L, 0, 0) else withContext(Dispatchers.IO) { Vault.security(context) }
    }
    LaunchedEffect(Unit) { realPinLength = withContext(Dispatchers.IO) { runCatching { Vault.pinLength(context) }.getOrDefault(0) } }
    var items by remember { mutableStateOf<List<VaultItem>?>(null) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var viewing by remember { mutableStateOf<Int?>(null) }
    var askDelete by remember { mutableStateOf<List<VaultItem>?>(null) }
    var askShare by remember { mutableStateOf<List<VaultItem>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var menu by remember { mutableStateOf(false) }
    var backupMode by remember { mutableStateOf<String?>(null) } // "export" or "import"
    var backupFile by remember { mutableStateOf<Uri?>(null) }
    var exportPassword by remember { mutableStateOf<CharArray?>(null) }
    // null = export everything; otherwise only these item ids ("Select items to backup")
    var exportIds by remember { mutableStateOf<Set<String>?>(null) }
    var pendingIds by remember { mutableStateOf<Set<String>?>(null) }
    var pickMode by remember { mutableStateOf(false) }
    suspend fun load() { items = if (decoy) emptyList() else withContext(Dispatchers.IO) { Vault.items(context) } }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { clearVaultShares(context) }; load() }
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    fun work(block: suspend () -> Unit) {
        job = scope.launch { try { block() } finally { job = null } }
    }
    fun export(file: Uri, chars: CharArray, only: Set<String>?) = work {
        var saved = false
        try {
            val n = context.contentResolver.openOutputStream(file)?.use { Vault.exportBackup(context, it, chars, only) }
                ?: error("Could not open the file")
            saved = true
            say("Saved $n item(s) to the encrypted backup")
            if (only == null) { Vault.recordBackup(context, n); secVersion++ }
            if (only != null) { picked = emptySet(); pickMode = false }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            say(e.message ?: "The backup failed")
        } finally {
            // A failed or cancelled export must not leave an empty .jgv behind
            if (!saved) runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, file) }
        }
    }
    // The password is asked first, so cancelling never creates a file
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        onPicking(false)
        val chars = exportPassword
        val only = pendingIds
        exportPassword = null
        pendingIds = null
        if (it != null && chars != null) export(it, chars, only)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        onPicking(false)
        if (it != null) { backupFile = it; backupMode = "import" }
    }
    fun restore(list: List<VaultItem>) = work {
        var done = 0
        var problem: String? = null
        for (item in list) { val result = Vault.restore(context, item); if (result == null) done++ else problem = result }
        say(if (problem == null) "Restored $done to their original folders" else "Restored $done. Could not restore the rest: $problem")
        picked = emptySet()
        pickMode = false
        viewing = null
        load()
    }
    fun delete(list: List<VaultItem>) = work {
        Vault.removeMany(context, list)
        picked = emptySet()
        pickMode = false
        viewing = null
        load()
    }

    val tick = rememberHapticTick()
    val list = items ?: emptyList()
    val selecting = picked.isNotEmpty() || pickMode
    BackHandler(selecting) { picked = emptySet(); pickMode = false }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (selecting) TopAppBar(
                title = { Text(if (picked.isEmpty()) "Select items to back up" else "${picked.size} selected") },
                navigationIcon = { IconButton({ picked = emptySet(); pickMode = false }) { Icon(Icons.Default.Close, "Cancel") } },
                actions = {
                    val all = picked.size == list.size
                    TextButton({ picked = if (all) emptySet() else list.map { it.id }.toSet() }) {
                        Text(if (all) "Deselect all" else "Select all")
                    }
                })
            else ScreenBar("Private Vault", onClose, Modifier.statusBarsPadding()) {
                    Action(Icons.Default.Lock, "Lock Vault") { onLock() }
                    if (!decoy) Box {
                        Action(Icons.Default.MoreVert, "More") { menu = true }
                        AppDropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Change PIN") }, { menu = false; onChangePin() })
                            DropdownMenuItem({ Text("Export backup") }, {
                                menu = false
                                exportIds = null
                                backupMode = "export"
                            }, enabled = list.isNotEmpty())
                            DropdownMenuItem({ Text("Select items to back up") }, {
                                menu = false
                                pickMode = true
                            }, enabled = list.isNotEmpty())
                            DropdownMenuItem({ Text("Import backup") }, { menu = false; onPicking(true); open.launch(arrayOf("*/*")) })
                            DropdownMenuItem({ Text("Vault settings") }, { menu = false; settings = true },
                                leadingIcon = { Icon(Icons.Default.Settings, null) })
                        }
                    }
            }
        },
        bottomBar = {
            if (picked.isNotEmpty()) ActionBar(vault = true, actions = listOf(
                BarAction(Icons.Default.Restore, "Restore") { restore(list.filter { it.id in picked }) },
                BarAction(Icons.Default.Share, "Share") { askShare = list.filter { it.id in picked } },
                BarAction(Icons.Default.Archive, "Export selected") { exportIds = picked; backupMode = "export" },
                BarAction(Icons.Default.Delete, "Delete") { askDelete = list.filter { it.id in picked } }
            ))
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                items == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                list.isEmpty() -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    VaultGauge(list, sec, { settings = true }, decoy, Modifier.padding(16.dp).widthIn(max = 560.dp))
                    Column(Modifier.padding(horizontal = 32.dp, vertical = 16.dp).widthIn(max = 420.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Lock, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("Your Vault is empty", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
                    Text("Select photos in the gallery and tap Vault to hide them here",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                else -> Column(Modifier.fillMaxSize()) {
                  Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Hidden items", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(itemCount(list.size), Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape).padding(horizontal = 11.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                  LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.weight(1f), contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 100.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item(key = "gauge", span = { GridItemSpan(maxLineSpan) }, contentType = "gauge") {
                        VaultGauge(list, sec, { settings = true }, decoy, Modifier.padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 560.dp))
                    }
                    items(list, key = { it.id }, contentType = { "vault" }) { item ->
                        val bitmap by produceState<Bitmap?>(null, item.id) {
                            value = withContext(Dispatchers.Default) { Vault.thumb(context, item) }
                        }
                        val on = item.id in picked
                        fun toggle() { picked = if (on) picked - item.id else picked + item.id }
                        Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .combinedClickable(onLongClick = { tick(); toggle() }) {
                                if (selecting) toggle() else viewing = list.indexOf(item)
                            }) {
                            bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            if (item.video) Icon(Icons.Default.PlayArrow, null, Modifier.align(Alignment.Center), tint = Color.White)
                            if (on) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                Alignment.TopStart) {
                                Icon(Icons.Default.Check, "Selected", Modifier.padding(6.dp).size(22.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary).padding(3.dp), tint = Color.White)
                            }
                        }
                    }
                  }
                }
            }
        }
    }
    if (settings) VaultSettingsDialog(sec, decoy, { settings = false }, { secVersion++ }, { settings = false; decoySetup = true })
    if (decoySetup && realPinLength > 0) DecoySetup(realPinLength, { decoySetup = false; secVersion++; Pill.show("Decoy PIN set") }, { decoySetup = false })
    viewing?.let { start ->
        if (start in list.indices) VaultPager(list, start, { viewing = null }, { restore(listOf(it)) }, { askShare = listOf(it) }, { askDelete = listOf(it) })
    }
    backupMode?.let { mode ->
        var password by remember { mutableStateOf("") }
        var again by remember { mutableStateOf("") }
        val export = mode == "export"
        // How much will go into the backup: everything, or only the selected items
        val target = exportIds?.let { ids -> list.filter { it.id in ids } } ?: list
        val summary = "${itemCount(target.size)} • ${Formatter.formatShortFileSize(context, target.sumOf { it.size })}"
        GlassDialog({ backupMode = null }, title = { Text(if (export) "Export encrypted backup" else "Import backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (export) Text(if (exportIds == null) "Backing up the whole Vault: $summary" else "Backing up only the selected items: $summary",
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Text(if (export) "Choose a password (at least 8 characters). Without it the backup cannot be opened, and it cannot be recovered."
                        else "Enter the password you chose when you made this backup.")
                    OutlinedTextField(password, { password = it }, singleLine = true, label = { Text("Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    if (export) OutlinedTextField(again, { again = it }, singleLine = true, label = { Text("Repeat password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
            },
            confirmButton = {
                TextButton({
                    val file = backupFile
                    val chars = password.toCharArray()
                    backupMode = null
                    if (export) {
                        exportPassword = chars
                        pendingIds = exportIds
                        onPicking(true)
                        create.launch("JustAGallery-vault-" + (if (exportIds != null) "selected-" else "") + java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(Date()) + ".jgv")
                    } else if (file != null) work {
                        try {
                                val r = context.contentResolver.openInputStream(file)?.use { Vault.importBackup(context, it, chars) }
                                    ?: error("Could not open the file")
                                say("Imported ${r.added} item(s)" + if (r.skipped > 0) ", ${r.skipped} were already in the Vault" else "")
                                load()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            say(e.message ?: "The backup failed")
                        }
                    }
                }, enabled = password.length >= 8 && (!export || (password == again && target.isNotEmpty()))) {
                    Text(if (export) (if (exportIds != null) "Export selected" else "Export") else "Import")
                }
            },
            dismissButton = { TextButton({ backupMode = null; exportIds = null }) { Text("Cancel", maxLines = 1, overflow = TextOverflow.Ellipsis) } })
    }
    askShare?.let { target ->
        GlassDialog({ askShare = null }, title = { Text("Share outside the Vault?") },
            text = { Text("The app you pick receives a decrypted copy of ${itemCount(target.size)}. The temporary copy here is deleted the next time the Vault or app opens.") },
            confirmButton = { TextButton({
                askShare = null
                work {
                    runCatching { shareFromVault(context, target) }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else say("Couldn't share these items") }
                }
            }) { Text("Share") } },
            dismissButton = { TextButton({ askShare = null }) { Text("Cancel") } })
    }
    // The question is cleared the moment you answer, so it can never appear twice
    askDelete?.let { target ->
        GlassDialog({ askDelete = null }, title = { Text("Delete permanently?") },
            text = { Text("${itemCount(target.size)} will be erased from the Vault and cannot be recovered.") },
            confirmButton = { TextButton({ askDelete = null; delete(target) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete permanently") } },
            dismissButton = { TextButton({ askDelete = null }) { Text("Cancel", maxLines = 1, overflow = TextOverflow.Ellipsis) } })
    }
    if (job != null) GlassDialog({}, title = { Text("Working…") }, text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
        confirmButton = { TextButton({ job?.cancel() }) { Text("Cancel", maxLines = 1, overflow = TextOverflow.Ellipsis) } })
}

@Composable
private fun VaultPager(
    items: List<VaultItem>, start: Int, onClose: () -> Unit, onRestore: (VaultItem) -> Unit,
    onShare: (VaultItem) -> Unit, onDelete: (VaultItem) -> Unit
) {
    val context = LocalContext.current
    val pager = rememberPagerState(start) { items.size }
    var info by remember { mutableStateOf(false) }
    val current = items[pager.currentPage.coerceIn(items.indices)]
    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    FullScreen(close, motion = motion) {
        VaultTheme {
        Scaffold(
            containerColor = Color.Black,
            topBar = {
                TopAppBar(title = { Text(current.name, maxLines = 1) },
                    navigationIcon = { IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
            },
            bottomBar = {
                ActionBar(vault = true, actions = listOf(
                    BarAction(Icons.Default.Restore, "Restore") { onRestore(current) },
                    BarAction(Icons.Default.Share, "Share") { onShare(current) },
                    BarAction(Icons.Default.Delete, "Delete") { onDelete(current) },
                    BarAction(Icons.Default.Info, "Info") { info = true }
                ))
            }
        ) { padding ->
            HorizontalPager(pager, Modifier.fillMaxSize().padding(padding), beyondViewportPageCount = 1,
                key = { items[it].id }) { page ->
                val item = items[page]
                // Videos are only decrypted for the page you are on. Leaving the page cancels the work.
                val active = !item.video || page == pager.settledPage
                val file by produceState<File?>(null, item.id, active) {
                    value = if (active) runCatching { Vault.openTemp(context, item) }.getOrNull() else null
                }
                val f = file
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    when {
                        f == null -> CircularProgressIndicator()
                        item.video -> SimpleVideo(Uri.fromFile(f))
                        else -> ZoomableAsyncImage(f, item.name, Modifier.fillMaxSize())
                    }
                }
            }
        }
    
        }
    }
    if (info) GlassDialog({ info = false }, confirmButton = { TextButton({ info = false }) { Text("Close", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        title = { Text("Details") }, text = {
            Text("${current.name}\n${current.mime}\n${Formatter.formatFileSize(context, current.size)}\n" +
                DateFormat.getDateTimeInstance().format(Date(current.date)))
        })
}

/**
 * Returns a function that moves items into the Vault. Each file is encrypted and verified first; only
 * the verified ones are then removed from the public gallery (the system asks you to confirm that).
 */
@Composable
fun rememberVaultMover(onDone: () -> Unit): (List<Media>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<List<Media>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val removeOriginals = rememberRemoveOriginals(onDone, "The encrypted copies are in the Vault. The originals were kept.")
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    fun start(items: List<Media>) {
        job = scope.launch {
            try {
                val secured = items.filter { Vault.add(context, it) != null }
                job = null
                if (secured.isEmpty()) { say("Could not move to the Vault. Nothing was removed."); onDone() }
                else {
                    if (secured.size < items.size) say("Only ${secured.size} of ${items.size} were secured; the rest stay in the gallery")
                    removeOriginals(secured)
                }
            } finally {
                job = null
            }
        }
    }
    pending?.let { items ->
        val motion = rememberPageMotion()
        val cancel = { motion.close { pending = null } }
        FullScreen(cancel, motion = motion) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(
                    Modifier.systemBarsPadding().navigationBarsPadding().fillMaxSize().padding(bottom = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    PinSetup({ pending = null; start(items) }, cancel)
                }
            }
        }
    }
    if (job != null) GlassDialog({}, title = { Text("Securing your files…") },
        text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
        confirmButton = { TextButton({ job?.cancel(); say("Cancelled. The originals were not touched.") }) { Text("Cancel", maxLines = 1, overflow = TextOverflow.Ellipsis) } })
    return { items ->
        if (items.isNotEmpty()) scope.launch {
            if (withContext(Dispatchers.IO) { Vault.isSetUp(context) }) start(items) else pending = items
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Sapphire on true OLED black
// ---------------------------------------------------------------------------------------------------------------

private val VaultBlack = Color(0xFF000000)
private val VaultBlue = Color(0xFF4F8EF7)
private val VaultSky = Color(0xFF7FB0FF)

private val VaultScheme = darkColorScheme(
    primary = VaultBlue, onPrimary = Color.White,
    primaryContainer = Color(0xFF12305F), onPrimaryContainer = Color(0xFFDCE8FF),
    secondary = VaultSky, onSecondary = Color(0xFF04152F),
    secondaryContainer = Color(0xFF132444), onSecondaryContainer = Color(0xFFDCE8FF),
    tertiary = Color(0xFF2F6FE4), onTertiary = Color.White,
    background = VaultBlack, onBackground = Color(0xFFF1F5FD),
    surface = VaultBlack, onSurface = Color(0xFFF1F5FD),
    surfaceVariant = Color(0xFF1A2233), onSurfaceVariant = Color(0xFFAFBBD1),
    outline = Color(0xFF6C7891), outlineVariant = Color(0xFF263047),
    surfaceContainerLowest = VaultBlack, surfaceContainerLow = Color(0xFF070A10),
    surfaceContainer = Color(0xFF0C111B), surfaceContainerHigh = Color(0xFF121927),
    surfaceContainerHighest = Color(0xFF1A2334),
    error = Color(0xFFFF8A80), onError = Color(0xFF3B0A06)
)

/** The Vault always wears this look, in light and dark mode. */
@Composable
private fun VaultTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = VaultScheme, typography = MaterialTheme.typography) {
        Surface(Modifier.fillMaxSize(), color = VaultBlack, contentColor = MaterialTheme.colorScheme.onBackground) {
            LightSystemIcons()
            content()
        }
    }
}

@Composable
private fun LegendLine(color: Color, title: String, detail: String) {
    Row(Modifier.padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A ring of encrypted storage (photos and videos) with the .jgv backup status beside it. */
@Composable
private fun VaultGauge(list: List<VaultItem>, sec: Vault.Security, onSettings: () -> Unit, decoy: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val photos = list.filter { !it.video }
    val videos = list.filter { it.video }
    val photoBytes = photos.sumOf { it.size }
    val videoBytes = videos.sumOf { it.size }
    val total = (photoBytes + videoBytes).coerceAtLeast(1L)
    val photoSweep by animateFloatAsState(if (list.isEmpty()) 0f else 360f * photoBytes / total, tween(700), label = "photoArc")
    val videoSweep by animateFloatAsState(if (list.isEmpty()) 0f else 360f * videoBytes / total, tween(700), label = "videoArc")
    val track = MaterialTheme.colorScheme.outlineVariant
    val backedUp = sec.backupAt > 0L
    val missing = (list.size - sec.backupCount).coerceAtLeast(0)
    val current = backedUp && missing == 0
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, Brush.linearGradient(listOf(VaultSky.copy(alpha = 0.7f), VaultBlue.copy(alpha = 0.12f))))) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(128.dp), Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 14.dp.toPx()
                    val box = Size(size.width - stroke, size.height - stroke)
                    val corner = Offset(stroke / 2, stroke / 2)
                    drawArc(track, 0f, 360f, false, corner, box, style = Stroke(stroke))
                    val gap = if (photoSweep > 1f && videoSweep > 1f) 6f else 0f
                    if (photoSweep > 1f) drawArc(VaultBlue, -90f, (photoSweep - gap).coerceAtLeast(1f), false, corner, box,
                        style = Stroke(stroke, cap = StrokeCap.Round))
                    if (videoSweep > 1f) drawArc(VaultSky, -90f + photoSweep, (videoSweep - gap).coerceAtLeast(1f), false, corner, box,
                        style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Formatter.formatShortFileSize(context, photoBytes + videoBytes), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold, color = VaultBlue)
                    Text("Encrypted", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                LegendLine(VaultBlue, "Photos", "${photos.size} • ${Formatter.formatShortFileSize(context, photoBytes)}")
                LegendLine(VaultSky, "Videos", "${videos.size} • ${Formatter.formatShortFileSize(context, videoBytes)}")
                LegendLine(if (current) VaultBlue else Color(0xFFFF9E57), ".jgv backup", when {
                    decoy || !backedUp -> "Not backed up yet"
                    current -> "Up to date, " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(sec.backupAt))
                    else -> "$missing new item${if (missing == 1) "" else "s"} since " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(sec.backupAt))
                })
                if (!decoy) TextButton(onSettings, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Icon(Icons.Default.Settings, null, Modifier.size(18.dp))
                    Text("Vault settings", Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun VaultToggle(title: String, note: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(note, style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange, enabled = enabled, colors = appSwitchColors(vault = true))
    }
}

@Composable
private fun VaultSettingsDialog(sec: Vault.Security, decoy: Boolean, onClose: () -> Unit, onChanged: () -> Unit, onSetDecoy: () -> Unit) {
    val context = LocalContext.current
    var confirmWipe by remember { mutableStateOf(false) }
    val enrolled = BiometricManager.from(context).canAuthenticate(BIOMETRIC) == BiometricManager.BIOMETRIC_SUCCESS
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) Prefs.chooseVaultIntruder(2) else Toast.makeText(context, "Camera permission is needed for Intruder Selfie", Toast.LENGTH_LONG).show()
    }
    GlassSheetDialog(onClose) {
        // 10 dp between rows; every section header adds 4 dp on top of that, so the gap before it is 14 dp
        Column(Modifier.padding(16.dp).heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.8f).dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Vault settings", style = MaterialTheme.typography.titleLarge, color = VaultBlue)
            Text("Unlock", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            VaultToggle("Face & Fingerprint unlock",
                if (enrolled) "Uses the face or fingerprint set up in your phone's lock screen settings. The PIN always works too."
                else "Set up a face or fingerprint in your phone's settings first.",
                Prefs.vaultFingerprint && enrolled, enrolled) { Prefs.chooseVaultFingerprint(it) }
            Text("Quick lock", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            VaultToggle("Flip to lock", "Locks the Vault when the phone is put face down", Prefs.vaultFlipLock) { Prefs.chooseVaultFlipLock(it) }
            VaultToggle("Shake to lock", "Locks the Vault when the phone is shaken hard", Prefs.vaultShakeLock) { Prefs.chooseVaultShakeLock(it) }
            VaultToggle("Lock when minimized", "Locks the moment you leave the app", Prefs.vaultLockOnMinimize) { Prefs.chooseVaultLockOnMinimize(it) }
            Text("Intruder Selfie", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Takes a silent front-camera photo after wrong PINs and keeps it encrypted in the Vault. Android shows its camera dot while it does.",
                style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val choices = listOf(0, 2, 3)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("Off", "After 2", "After 3").forEachIndexed { i, label ->
                    SegmentedButton(Prefs.vaultIntruder == choices[i], {
                        if (choices[i] == 0) Prefs.chooseVaultIntruder(0)
                        else if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) Prefs.chooseVaultIntruder(choices[i])
                        else camera.launch(Manifest.permission.CAMERA)
                    }, SegmentedButtonDefaults.itemShape(i, 3), modifier = Modifier.heightIn(min = 48.dp)) { Text(label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                }
            }
            Text("Decoy Vault & Self-destruct", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Decoy PIN", style = MaterialTheme.typography.bodyLarge)
                    Text(if (sec.decoy) "Set. Typing it opens an empty Vault." else "A second PIN that opens an empty Vault, for when you are made to unlock it.",
                        style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton({ onSetDecoy() }) { Text(if (sec.decoy) "Change" else "Set") }
                if (sec.decoy) TextButton({ Vault.setDecoyPin(context, null); onChanged() }) { Text("Remove", maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            VaultToggle("Erase after 10 wrong PINs", "Deletes everything in the Vault for good after 10 wrong PINs in a row", sec.wipe) {
                if (it) confirmWipe = true else { Vault.setWipe(context, false); onChanged() }
            }
            TextButton(onClose, Modifier.align(Alignment.End)) { Text("Done", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    if (confirmWipe) GlassDialog({ confirmWipe = false }, title = { Text("Turn on self-destruct?") },
        text = { Text("After 10 wrong PINs in a row, every item in the Vault and its key are erased and cannot be recovered. Export a .jgv backup first.") },
        confirmButton = {
            TextButton({ Vault.setWipe(context, true); confirmWipe = false; onChanged() },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Turn on") }
        },
        dismissButton = { TextButton({ confirmWipe = false }) { Text("Cancel", maxLines = 1, overflow = TextOverflow.Ellipsis) } })
}

@Composable
private fun DecoySetup(length: Int, onDone: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val motion = rememberPageMotion()
    val cancel = { motion.close(onCancel) }
    FullScreen(cancel, motion = motion) {
        VaultTheme {
            Column(Modifier.systemBarsPadding().fillMaxSize().padding(bottom = 32.dp), Arrangement.Bottom, Alignment.CenterHorizontally) {
                PinPad("Choose a decoy PIN ($length digits)", error, length, { pin ->
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { Vault.setDecoyPin(context, pin) }
                        if (ok) motion.close(onDone) else error = "Use a different PIN of $length digits"
                    }
                }) { TextButton(cancel) { Text("Cancel", maxLines = 1, overflow = TextOverflow.Ellipsis) } }
            }
        }
    }
}

private fun shareDir(context: android.content.Context) = File(context.cacheDir, "vault_share")

internal fun clearVaultShares(context: android.content.Context) { shareDir(context).deleteRecursively() }

private suspend fun shareFromVault(context: android.content.Context, items: List<VaultItem>) {
    val uris = withContext(Dispatchers.IO) {
        clearVaultShares(context)
        items.map { item ->
            val folder = File(shareDir(context), item.id).apply { mkdirs() }
            val copy = Vault.openTemp(context, item).copyTo(File(folder, item.name.replace('/', '_')), overwrite = true)
            androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", copy)
        }
    }
    val type = items.map { it.mime }.distinct().singleOrNull() ?: "*/*"
    val intent = if (uris.size == 1) android.content.Intent(android.content.Intent.ACTION_SEND)
        .putExtra(android.content.Intent.EXTRA_STREAM, uris[0])
    else android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE)
        .putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, ArrayList(uris))
    intent.type = type
    intent.clipData = android.content.ClipData.newRawUri("", uris[0]).apply {
        uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) }
    }
    intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(android.content.Intent.createChooser(intent, "Share"))
}
