package com.justagallery.app

import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.justagallery.app.data.Prefs
import com.justagallery.app.ui.GalleryScreen
import com.justagallery.app.ui.LayerHost
import com.justagallery.app.ui.theme.JustAGalleryTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val repo = (application as GalleryApp).repository
        // The saved list is read from Room in a few milliseconds, so the splash only waits for that, not for a scan
        val started = android.os.SystemClock.uptimeMillis()
        installSplashScreen().setKeepOnScreenCondition {
            !repo.loaded.value && android.os.SystemClock.uptimeMillis() - started < 1000 // never trap the user on the splash
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After the splash, match the window to the theme chosen in Settings (not only the system theme)
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val darkNow = when (Prefs.theme) { "light" -> false; "dark" -> true; else -> systemDark }
        window.setBackgroundDrawable(ColorDrawable(when {
            darkNow && Prefs.oled -> 0xFF000000.toInt()
            darkNow -> 0xFF0A0C10.toInt()
            else -> 0xFFF2F4F8.toInt()
        }))
        val model = ViewModelProvider(this)[GalleryViewModel::class.java]
        lifecycleScope.launch {
            repo.changes().conflate().collect { delay(500); repo.sync() }
        }
        setContent {
            val dark = when (Prefs.theme) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            JustAGalleryTheme(darkTheme = dark, dynamicColor = Prefs.dynamic, oled = Prefs.oled) {
                LayerHost { GalleryScreen(repo, model) }
            }
        }
    }
}
