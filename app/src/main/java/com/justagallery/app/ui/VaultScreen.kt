@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@file:Suppress("UnsafeOptInUsageError")

package com.justagallery.app.ui

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.DpOffset
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Shield
import androidx.compose.ui.graphics.Brush
import android.graphics.Bitmap
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
import me.saket.telephoto.zoomable.coil.ZoomableAsyncImage
import java.io.File
import java.text.DateFormat
import java.util.Date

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
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
private fun PadKey(onClick: () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val tick = rememberHapticTick()
    Surface({ tick(); onClick() }, Modifier.size(76.dp).pressScale(source), shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh, interactionSource = source,
        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.10f))) {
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
    Column(Modifier.fillMaxWidth().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), CircleShape), Alignment.Center) {
            Icon(Icons.Default.Shield, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary)
            Icon(Icons.Default.Lock, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(if (autoLength > 0) autoLength else 6) { i ->
                val dot by animateColorAsState(
                    if (i < pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    flagshipSpring(), label = "pinDot")
                Box(Modifier.size(14.dp).clip(CircleShape).background(dot))
            }
        }
        Text(error ?: " ", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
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
    }) { TextButton(onCancel) { Text("Cancel") } }
}

@Composable
fun VaultScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var setUp by remember { mutableStateOf<Boolean?>(null) }
    var pinLength by remember { mutableIntStateOf(0) }
    var unlocked by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var resetting by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val length = withContext(Dispatchers.IO) { if (Vault.isSetUp(context)) Vault.pinLength(context) else -1 }
        pinLength = length.coerceAtLeast(0)
        setUp = length >= 0
    }
    DisposableEffect(Unit) { onDispose { Vault.clearTemp(context) } }
    // Home, Recents or screen off locks the Vault at once. The one exception is our own backup file picker.
    var picking by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (!picking) {
            unlocked = false
            changing = false
            Vault.clearTemp(context)
        }
    }
    // Keeps Vault pictures out of the Recents preview, screenshots and screen recordings
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    val activity = context.findActivity() as? FragmentActivity
    // Off by default: Android can only offer the fingerprints enrolled for the lock screen
    val fingerprint = Prefs.vaultFingerprint && activity != null && BiometricManager.from(context).canAuthenticate(BIOMETRIC) == BiometricManager.BIOMETRIC_SUCCESS
    fun askFingerprint() {
        val host = activity ?: return
        BiometricPrompt(host, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { unlocked = true }
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Private Vault")
            .setNegativeButtonText("Use PIN").setAllowedAuthenticators(BIOMETRIC).build())
    }
    // The PIN screen is drawn first, so the system dialog never sits over an empty window
    LaunchedEffect(setUp) { if (setUp == true && !unlocked && fingerprint) { delay(350); askFingerprint() } }

    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    FullScreen(close, motion = motion) {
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
                                    result == 0 -> { error = null; unlocked = true }
                                    result > 0 -> error = "Too many attempts. Try again in ${result}s"
                                    else -> error = "Wrong PIN"
                                }
                            }
                        }) {
                            if (fingerprint) FilledTonalButton({ askFingerprint() }) {
                                Icon(Icons.Default.Fingerprint, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Use fingerprint")
                            }
                            TextButton({ resetting = true }) { Text("Forgot PIN? Reset Vault") }
                        }
                    }
                    }
                }
                changing -> Column(Modifier.systemBarsPadding().fillMaxSize().padding(bottom = 32.dp),
                    Arrangement.Bottom, Alignment.CenterHorizontally) {
                    PinSetup({ pinLength = it; changing = false; Pill.show("PIN changed") }, { changing = false },
                        warn = false)
                }
                else -> VaultContent(onLock = { unlocked = false }, onClose = close, onChangePin = { changing = true }, onPicking = { picking = it })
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
private fun VaultContent(onChangePin: () -> Unit, onLock: () -> Unit, onClose: () -> Unit, onPicking: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<VaultItem>?>(null) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var viewing by remember { mutableStateOf<Int?>(null) }
    var askDelete by remember { mutableStateOf<List<VaultItem>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var menu by remember { mutableStateOf(false) }
    var backupMode by remember { mutableStateOf<String?>(null) } // "export" or "import"
    var backupFile by remember { mutableStateOf<Uri?>(null) }
    var exportPassword by remember { mutableStateOf<CharArray?>(null) }
    // null = export everything; otherwise only these item ids ("Select items to backup")
    var exportIds by remember { mutableStateOf<Set<String>?>(null) }
    var pendingIds by remember { mutableStateOf<Set<String>?>(null) }
    var pickMode by remember { mutableStateOf(false) }
    suspend fun load() { items = withContext(Dispatchers.IO) { Vault.items(context) } }
    LaunchedEffect(Unit) { load() }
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
                    Box {
                        Action(Icons.Default.MoreVert, "More") { menu = true }
                        DropdownMenu(menu, { menu = false }, offset = DpOffset((-8).dp, 12.dp)) {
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
                            DropdownMenuItem({
                                Column(Modifier.padding(vertical = 8.dp)) {
                                    Text("Fingerprint unlock")
                                    Text("Uses fingerprints enrolled in your device lock screen. Turn off to require PIN only.",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }, { Prefs.chooseVaultFingerprint(!Prefs.vaultFingerprint) },
                                trailingIcon = { Switch(Prefs.vaultFingerprint, null, colors = appSwitchColors()) })
                        }
                    }
            }
        },
        bottomBar = {
            if (picked.isNotEmpty()) ActionBar(listOf(
                BarAction(Icons.Default.Restore, "Restore") { restore(list.filter { it.id in picked }) },
                BarAction(Icons.Default.Archive, "Export selected") { exportIds = picked; backupMode = "export" },
                BarAction(Icons.Default.Delete, "Delete") { askDelete = list.filter { it.id in picked } }
            ))
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                items == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                list.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(32.dp).widthIn(max = 420.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Lock, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Your Vault is empty", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
                    Text("Select photos in the gallery and tap Vault to hide them here",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
    viewing?.let { start ->
        if (start in list.indices) VaultPager(list, start, { viewing = null }, { restore(listOf(it)) }, { askDelete = listOf(it) })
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            dismissButton = { TextButton({ backupMode = null; exportIds = null }) { Text("Cancel") } })
    }
    // The question is cleared the moment you answer, so it can never appear twice
    askDelete?.let { target ->
        GlassDialog({ askDelete = null }, title = { Text("Delete permanently?") },
            text = { Text("${target.size} item(s) will be erased from the Vault and cannot be recovered.") },
            confirmButton = { TextButton({ askDelete = null; delete(target) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete permanently") } },
            dismissButton = { TextButton({ askDelete = null }) { Text("Cancel") } })
    }
    if (job != null) GlassDialog({}, title = { Text("Working…") }, text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
        confirmButton = { TextButton({ job?.cancel() }) { Text("Cancel") } })
}

@Composable
private fun VaultPager(
    items: List<VaultItem>, start: Int, onClose: () -> Unit, onRestore: (VaultItem) -> Unit, onDelete: (VaultItem) -> Unit
) {
    val context = LocalContext.current
    val pager = rememberPagerState(start) { items.size }
    var info by remember { mutableStateOf(false) }
    val current = items[pager.currentPage.coerceIn(items.indices)]
    val motion = rememberPageMotion()
    val close = { motion.close(onClose) }
    FullScreen(close, motion = motion) {
        Scaffold(
            containerColor = Color.Black,
            topBar = {
                TopAppBar(title = { Text(current.name, maxLines = 1) },
                    navigationIcon = { IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
            },
            bottomBar = {
                ActionBar(listOf(
                    BarAction(Icons.Default.Restore, "Restore") { onRestore(current) },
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
    if (info) GlassDialog({ info = false }, confirmButton = { TextButton({ info = false }) { Text("Close") } },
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
        confirmButton = { TextButton({ job?.cancel(); say("Cancelled. The originals were not touched.") }) { Text("Cancel") } })
    return { items ->
        if (items.isNotEmpty()) scope.launch {
            if (withContext(Dispatchers.IO) { Vault.isSetUp(context) }) start(items) else pending = items
        }
    }
}
