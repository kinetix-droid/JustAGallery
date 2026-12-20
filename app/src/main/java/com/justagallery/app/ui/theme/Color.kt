package com.justagallery.app.ui.theme

import androidx.compose.ui.graphics.Color

// ---- Flagship palette (v2.2). Three theme modes share one accent: Electric Cobalt. ----

/** Electric Cobalt: active tabs, selected tools and every primary Save / Export / Restore pill. White sits on it. */
val Cobalt = Color(0xFF4F8EF7)
/** Destructive actions (Delete Permanently). */
val Danger = Color(0xFFEF4444)

// Light: #F7F8FA grid, white cards with a #E5E7EB hairline
val LightPrimary = Color(0xFF2F6FE4) // text-safe cobalt for small labels on white
val LightPrimaryContainer = Color(0xFFDCE8FE)
val LightOnPrimaryContainer = Color(0xFF0B2A6B)
val LightSecondary = Color(0xFF3B6FD0)
val LightSecondaryContainer = Color(0xFFE3ECFB)
val LightOnSecondaryContainer = Color(0xFF0B2A6B)
val LightTertiaryContainer = Color(0xFFFFDAD8)
val LightOnTertiaryContainer = Color(0xFF410004)
val LightBackground = Color(0xFFF7F8FA)
val LightOnBackground = Color(0xFF0F172A)
val LightSurfaceVariant = Color(0xFFEEF1F5)
val LightOnSurfaceVariant = Color(0xFF64748B)
val LightOutline = Color(0xFF8792A5)
val LightOutlineVariant = Color(0xFFE5E7EB) // the 1.dp border of every card
val LightContainerLowest = Color(0xFFFFFFFF)
val LightContainerLow = Color(0xFFFFFFFF)
val LightContainer = Color(0xFFFFFFFF)
val LightContainerHigh = Color(0xFFF1F4F9)
val LightContainerHighest = Color(0xFFE8ECF2)

// Dark: #111317 grid, #1A1D24 cards with a #272B36 hairline
val DarkPrimary = Cobalt
val DarkOnPrimary = Color(0xFFFFFFFF)
val DarkPrimaryContainer = Color(0xFF1E3358)
val DarkOnPrimaryContainer = Color(0xFFDCE8FE)
val DarkSecondary = Color(0xFF9DBCF5)
val DarkSecondaryContainer = Color(0xFF232C3F)
val DarkOnSecondaryContainer = Color(0xFFDCE8FE)
val DarkTertiaryContainer = Color(0xFF8C1D26)
val DarkOnTertiaryContainer = Color(0xFFFFDAD8)
val DarkBackground = Color(0xFF111317)
val DarkOnBackground = Color(0xFFF3F4F6)
val DarkSurfaceVariant = Color(0xFF232730)
val DarkOnSurfaceVariant = Color(0xFF9CA3AF)
val DarkOutline = Color(0xFF5B6272)
val DarkOutlineVariant = Color(0xFF272B36)
val DarkContainerLowest = Color(0xFF0D0F13)
val DarkContainerLow = Color(0xFF15181D)
val DarkContainer = Color(0xFF1A1D24)
val DarkContainerHigh = Color(0xFF1F232B)
val DarkContainerHighest = Color(0xFF2A2F3A)

// True OLED: #000000 grid, #0B0C0E cards with a #1F222A hairline
val OledBackground = Color(0xFF000000)
val OledOnBackground = Color(0xFFFFFFFF)
val OledOnSurfaceVariant = Color(0xFF8E95A2)
val OledOutline = Color(0xFF4A505C)
val OledOutlineVariant = Color(0xFF1F222A)
val OledContainerLow = Color(0xFF060709)
val OledContainer = Color(0xFF0B0C0E)
val OledContainerHigh = Color(0xFF14161B)
val OledContainerHighest = Color(0xFF1C1F26)
val OledSurfaceVariant = Color(0xFF16181D)

/** The Vault's champagne gold, shared so accents elsewhere can echo it. */
val VaultGold = Color(0xFFD4AF37)

/**
 * The four shortcut cards on Albums. Each has a soft tinted surface for Daylight and for Obsidian, a hairline rim,
 * and one vibrant badge colour that works on both. The label always uses the normal text colour.
 */
class CardTint(
    val surfaceLight: Color, val surfaceDark: Color, val rimLight: Color, val rimDark: Color,
    val badge: Color, val tagLight: Color, val tagDark: Color
)

object ShortcutTints {
    /** Warm rose-pink */
    val Favorites = CardTint(Color(0xFFFFE8EE), Color(0xFF2B1620), Color(0xFFFFC6D4), Color(0xFF5A2B3C),
        Color(0xFFFF4F7B), Color(0xFFB3123E), Color(0xFFFFB3C6))
    /** Soft coral-amber */
    val Bin = CardTint(Color(0xFFFFEDDD), Color(0xFF2D1D14), Color(0xFFFFD0AA), Color(0xFF5C3A22),
        Color(0xFFFF8A3D), Color(0xFF9A4A00), Color(0xFFFFC999))
    /** Obsidian & champagne gold, matching the Vault itself */
    val Vault = CardTint(Color(0xFFFAF3DC), Color(0xFF211C0E), Color(0xFFEBD9A0), Color(0xFF4D4022),
        VaultGold, Color(0xFF7A5C00), Color(0xFFEBD48A))
    /** Fresh green, for WhatsApp Statuses */
    val Status = CardTint(Color(0xFFE5F7EA), Color(0xFF12261A), Color(0xFFB4E6C2), Color(0xFF21492F),
        Color(0xFF2DB757), Color(0xFF0B6B2B), Color(0xFFA6E5BA))
    /** Cool sky-blue */
    val Cleanup = CardTint(Color(0xFFE6F4FF), Color(0xFF13222F), Color(0xFFB6DDF8), Color(0xFF21465F),
        Color(0xFF2AA8F2), Color(0xFF0B5C93), Color(0xFFA9DCFA))
    /** Violet, for Collage & Tools */
    val Tools = CardTint(Color(0xFFEFE9FF), Color(0xFF1D1830), Color(0xFFD5C8FF), Color(0xFF3B3162),
        Color(0xFF8B5CF6), Color(0xFF5B21B6), Color(0xFFD3C4FD))
}
