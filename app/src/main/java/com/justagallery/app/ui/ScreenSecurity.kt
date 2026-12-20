package com.justagallery.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Counts the screens that must stay out of screenshots and the recent-apps thumbnail (the Vault and Guest Mode).
 * MainActivity watches [active] and sets or clears FLAG_SECURE on its window, so the flag follows exactly the
 * time such a screen is open, and two of them at once never clear it early.
 */
object ScreenSecurity {
    private var holders by mutableIntStateOf(0)
    val active: Boolean get() = holders > 0
    internal fun acquire() { holders++ }
    internal fun release() { holders = (holders - 1).coerceAtLeast(0) }
}

/** While this is in the composition, the window is secure. */
@Composable
fun SecureWhile() {
    DisposableEffect(Unit) {
        ScreenSecurity.acquire()
        onDispose { ScreenSecurity.release() }
    }
}
