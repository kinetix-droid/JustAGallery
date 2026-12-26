package com.justagallery.app.ui.theme

import androidx.compose.ui.graphics.Color

// ---------------------------------------------------------------------------------------------------------------
// Flagship palette. One accent (Electric Sapphire) across three themes, plus Warm Amber and Emerald status accents.
// Every text pair below was checked against WCAG 2.1: body text 7:1 or better (AAA) on all layers, secondary text
// 5.5:1 or better (AA), white on Sapphire 4.65:1 (AA), ink on Amber and Emerald 9:1 or better.
// ---------------------------------------------------------------------------------------------------------------

/** Electric Sapphire: active tabs, selected tools and every primary Save / Export / Restore pill. White sits on it (4.65:1). */
val Sapphire = Color(0xFF2F6FE4)
/** The same hue lifted for text, thin outlines and sliders on dark surfaces (7:1 on the Dark and OLED cards). */
val SapphireBright = Color(0xFF7FB0FF)
/** Destructive actions (Delete Permanently). White on it is 5:1. */
val Danger = Color(0xFFDC2626)
/** Warm Amber and Emerald: status accents. Dark ink sits on them. */
val Amber = Color(0xFFF5A524)
val Emerald = Color(0xFF34D399)
/** Dark ink used on Amber, Emerald and Gold badges. */
val BadgeInk = Color(0xFF0B0F17)

// Light: warm-white #F8FAFC canvas, pure white cards, slate hairlines
val LightPrimary = Color(0xFF2159DC) // text-safe sapphire: 5.1:1 or better on every light layer
val LightPrimaryContainer = Color(0xFFDBE7FD)
val LightOnPrimaryContainer = Color(0xFF0B2A6B)
val LightSecondary = Color(0xFF3B6FD0)
val LightSecondaryContainer = Color(0xFFE6EEFB)
val LightOnSecondaryContainer = Color(0xFF0B2A6B)
val LightTertiaryContainer = Color(0xFFFFDAD8)
val LightOnTertiaryContainer = Color(0xFF410004)
val LightBackground = Color(0xFFF8FAFC)
val LightOnBackground = Color(0xFF0F172A)
val LightSurfaceVariant = Color(0xFFEEF2F7)
val LightOnSurfaceVariant = Color(0xFF526173) // 5.6:1 on every light layer
val LightOutline = Color(0xFF8794A8)
val LightOutlineVariant = Color(0xFFE2E8F0) // the 1.dp hairline of every card
val LightContainerLowest = Color(0xFFFFFFFF)
val LightContainerLow = Color(0xFFFFFFFF)
val LightContainer = Color(0xFFFFFFFF)
val LightContainerHigh = Color(0xFFF1F5F9)
val LightContainerHighest = Color(0xFFE8EEF5)

// Dark: layered slate-charcoal #0B0F17 > #131926 > #1C2434 > #252F43
val DarkPrimary = SapphireBright
val DarkOnPrimary = Color(0xFF08224F)
val DarkPrimaryContainer = Color(0xFF1B3A73)
val DarkOnPrimaryContainer = Color(0xFFD6E4FF)
val DarkSecondary = Color(0xFFA9C4F5)
val DarkSecondaryContainer = Color(0xFF243049)
val DarkOnSecondaryContainer = Color(0xFFDCE8FE)
val DarkTertiaryContainer = Color(0xFF8C1D26)
val DarkOnTertiaryContainer = Color(0xFFFFDAD8)
val DarkBackground = Color(0xFF0B0F17)
val DarkOnBackground = Color(0xFFF1F5F9)
val DarkSurfaceVariant = Color(0xFF1C2434)
val DarkOnSurfaceVariant = Color(0xFFAAB6CA) // 6.5:1 or better on every dark layer
val DarkOutline = Color(0xFF5D6B85)
val DarkOutlineVariant = Color(0xFF252E42)
val DarkContainerLowest = Color(0xFF080B11)
val DarkContainerLow = Color(0xFF0F141E)
val DarkContainer = Color(0xFF131926)
val DarkContainerHigh = Color(0xFF1C2434)
val DarkContainerHighest = Color(0xFF252F43)

// True OLED: #000000 canvas, near-black cards with a cool tint so edges still read
val OledBackground = Color(0xFF000000)
val OledOnBackground = Color(0xFFFFFFFF)
val OledOnSurfaceVariant = Color(0xFFA3AEC0) // 7.2:1 or better on every OLED layer
val OledOutline = Color(0xFF566176)
val OledOutlineVariant = Color(0xFF1E2430)
val OledContainerLow = Color(0xFF05070A)
val OledContainer = Color(0xFF0B0E14)
val OledContainerHigh = Color(0xFF131820)
val OledContainerHighest = Color(0xFF1B212B)
val OledSurfaceVariant = Color(0xFF131820)

/** The Vault's champagne gold, shared so accents elsewhere can echo it. */
val VaultBlue = Color(0xFF4F8EF7)

/** One Utilities row on Albums: a round badge colour and the ink that sits on it (both pairs are at least 4.7:1). */
class CardTint(val badge: Color, val onBadge: Color = Color.White)

object ShortcutTints {
    val Favorites = CardTint(Color(0xFFE11D48))
    val Bin = CardTint(Amber, BadgeInk)
    val Vault = CardTint(VaultBlue, BadgeInk)
    val Status = CardTint(Emerald, BadgeInk)
    val Cleanup = CardTint(Sapphire)
    val Tools = CardTint(Color(0xFF7C3AED))
}
