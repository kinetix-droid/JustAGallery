package com.justagallery.app.ui

import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.justagallery.app.data.Vault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sits on top of the single item being shown and blocks the app's own controls. It does not block Home or Recents.
* Unlock: Vault PIN, or a 3 second hold when no PIN exists.
 */
@Composable
fun GuestLock(onUnlock: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestUnlock by rememberUpdatedState(onUnlock)
    var done by remember { mutableStateOf(false) }
    var pinLength by remember { mutableStateOf<Int?>(null) } // 0 = no Vault PIN
    var asking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Close the PIN pad and leave Guest Mode once only
    fun unlock() { if (!done) { done = true; asking = false; latestUnlock() } }
    LaunchedEffect(Unit) {
        pinLength = withContext(Dispatchers.IO) { if (Vault.isSetUp(context)) Vault.pinLength(context) else 0 }
    }
    // No OS screen pinning: it sends Android 10 to the lock screen on exit. System bars are hidden instead.
    val view = LocalView.current
    DisposableEffect(view) {
        val bars = context.findActivity()?.window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    val length = pinLength ?: return
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp)
            .glass(CircleShape, forceDark = true)
            .pointerInput(length) {
                detectTapGestures(onPress = {
                    if (length > 0) {
                        if (tryAwaitRelease()) asking = true
                    } else {
                        val hold = scope.launch { delay(3000); unlock() }
                        tryAwaitRelease()
                        hold.cancel()
                    }
                })
            }
            .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Lock, null, Modifier.size(18.dp), tint = Color.White)
            Text(if (length > 0) "Unlock" else "Hold 3s to unlock", Modifier.padding(start = 8.dp), color = Color.White,
                style = MaterialTheme.typography.labelLarge)
        }
        if (asking && !done) Column(
            Modifier.fillMaxSize().pointerInput(Unit) {}.background(Color.Black.copy(alpha = 0.9f))
                .systemBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                PinPad("Enter Vault PIN", error, length, { pin ->
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { Vault.checkPin(context, pin) }
                        when {
                            result == 0 -> unlock()
                            result > 0 -> error = "Too many attempts. Try again in ${result}s"
                            else -> error = "Wrong PIN"
                        }
                    }
                }) { TextButton({ asking = false; error = null }) { Text("Cancel") } }
            }
        }
    }
}
