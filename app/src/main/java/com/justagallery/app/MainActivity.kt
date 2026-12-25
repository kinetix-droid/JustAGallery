package com.justagallery.app

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import android.view.WindowManager
import com.justagallery.app.ui.ScreenSecurity
import com.justagallery.app.ui.theme.SurfaceStyle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.net.Uri
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.justagallery.app.data.Prefs
import com.justagallery.app.ui.ExternalViewer
import com.justagallery.app.ui.GalleryScreen
import com.justagallery.app.ui.LayerHost
import com.justagallery.app.ui.theme.JustAGalleryTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    /** A photo or video another app asked us to open, and its type if the sender gave one. */
    private var external by mutableStateOf<Uri?>(null)
    private var externalType: String? = null

    private fun readIntent(i: Intent?) {
        val uri = if (i?.action == Intent.ACTION_VIEW) i.data else null
        if (uri != null) { externalType = i?.type; external = uri }
    }

    override fun onResume() {
        super.onResume()
        showBrandInRecents() // some launchers reset the task title when the app returns from the background
    }

    /**
     * The home screen shows the short activity label ("JustAGallery"). The Recents card shows this task title instead:
     * "JustAGallery by Kinetix Droid". Label only, so the system keeps the app icon and colour.
     */
    @Suppress("DEPRECATION")
    private fun showBrandInRecents() {
        setTaskDescription(android.app.ActivityManager.TaskDescription(getString(R.string.recents_title)))
    }

    /** Matches the window to the theme chosen in Settings, not only the system theme, so nothing flashes. */
    private fun applyWindowBackground() {
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val darkNow = when (Prefs.theme) { "light" -> false; "oled", "dark" -> true; else -> systemDark }
        window.setBackgroundDrawable(ColorDrawable(when {
            darkNow && Prefs.oled -> 0xFF000000.toInt()
            darkNow -> 0xFF0B0F17.toInt()
            else -> 0xFFF8FAFC.toInt()
        }))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Started only to show one file: no library, no permission prompt, and Back returns to the other app
        val viewOnly = intent?.action == Intent.ACTION_VIEW && intent.data != null
        val repo = (application as GalleryApp).repository
        // The saved list is read from Room in a few milliseconds, so the splash only waits for that, not for a scan
        val started = android.os.SystemClock.uptimeMillis()
        // Android 10 and 11 have no system splash: while the list loads, the window keeps the emblem and
        // "from Kinetix Droid" (splash_window_background), then switches to the theme colour below
        val legacySplash = Build.VERSION.SDK_INT < 31 && !viewOnly
        var legacySplashGone = false
        installSplashScreen().setKeepOnScreenCondition {
            val keep = !viewOnly && !repo.loaded.value && android.os.SystemClock.uptimeMillis() - started < 1000 // never trap the user on the splash
            if (!keep && legacySplash && !legacySplashGone) {
                legacySplashGone = true
                applyWindowBackground()
            }
            keep
        }
        super.onCreate(savedInstanceState)
        showBrandInRecents()
        enableEdgeToEdge()
        if (legacySplash) window.setBackgroundDrawableResource(R.drawable.splash_window_background)
        else applyWindowBackground()
        readIntent(intent)
        val model = ViewModelProvider(this)[GalleryViewModel::class.java]
        lifecycleScope.launch {
            repo.changes().conflate().collect { delay(500); repo.sync() }
        }
        setContent {
            val dark = when (Prefs.theme) {
                "light" -> false
                "dark", "oled" -> true
                else -> isSystemInDarkTheme()
            }
            // Vault and Guest Mode keep their pictures out of screenshots and the recent-apps thumbnail
            val secure = ScreenSecurity.active
            SideEffect {
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            JustAGalleryTheme(darkTheme = dark, dynamicColor = Prefs.dynamic, oled = Prefs.oled,
                surfaceStyle = SurfaceStyle.of(Prefs.glassStyle)) {
                LayerHost {
                    if (!viewOnly) GalleryScreen(repo, model)
                    external?.let { shown ->
                        key(shown) { ExternalViewer(shown, externalType) { external = null; if (viewOnly) finish() } }
                    }
                }
            }
        }
    }
}
