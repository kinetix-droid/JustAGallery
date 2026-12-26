# Changelog

All notable changes to JustAGallery. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [2.2] - 2026-12-26

### Fixed
- After "Open with JustAGallery", opening the app from its icon now shows the library; Back no longer drops to the home screen.
- A stray Back at the Photos grid asks "Press Back again to exit".
- Saved collages are indexed before returning, and the viewer decodes a photo directly when it cannot load it normally.

### Added
- Dedicated photo picker for Collage (2-9) and GIF (2-10) with an album filter.
- Rotate 90° in the viewer (JPEG, PNG).
- Compress / Resize with JPEG quality, for one or many photos; Rename in the viewer menu.
- Share from the Vault (with a confirmation).

### Changed
- Vault restyled in Sapphire on true black.

## [2.1] - 2026-12-21

### Changed
- Branding: **JustAGallery** under the home-screen icon, in App Info and in the widget picker. The Recents card reads
  **JustAGallery by Kinetix Droid** (task title set on start and resume). "from Kinetix Droid" also appears on the launch
  splash and in Settings > About ("v2.1 • from Kinetix Droid").
- Launcher icon: the emblem is scaled up 15% around the exact centre of the adaptive icon (outer ring at r = 35 of the 36
  the circular mask keeps), so it fills the icon boldly without clipping.
- Splash branding: "from" is light slate on the dark splash and dark slate on the light one (it was too faint to see),
  with larger lettering.
- Palette: a refined, cohesive set of Light (#F8FAFC canvas, white cards, slate hairlines), Dark (layered
  #0B0F17 > #131926 > #1C2434 > #252F43) and true-black OLED themes. One accent, Electric Sapphire, with Warm Amber and
  Emerald status colours. The theme's text pairs were checked against WCAG 2.1: body text is AAA on every layer, secondary text is at
  least 5.3:1, and white on the Sapphire and Delete fills is at least 4.65:1 (it was 3.2:1 on the old blue).
- Frosted and Liquid Glass: new tints that follow the palette layers, a stronger specular top-edge highlight on Liquid,
  and a higher tint so text stays legible over very bright or very dark photos.
- Motion: one spring (damping 0.85, stiffness 400) for tabs, pills, docks and selection. When system animations are off
  (Settings > Accessibility > Remove animations), our entrance and page animations skip to the end.
- Launch splash shows the emblem with "from Kinetix Droid" beneath it: the system splash branding image on Android 12+,
  and a matching centred launch window on Android 10 and 11.
- Grid thumbnails no longer fade in when they are not cached, so tiles appear immediately while scrolling.
- Gallery files (GIF, collage, trimmed video, resize, WhatsApp statuses) share one folder and one media-scan helper.

### Added
- Favorites quick-filter chip on Photos.
- Undo on "Moved to Bin" (Android 10 and 11+), with a Pill message that can carry an action button and is read out by
  TalkBack.
- Swipe up in the viewer opens the Info sheet (swipe down still closes).
- Accessibility: TalkBack reads each thumbnail as "Photo / Video, duration, date, favorite", with selected state while
  selecting. Sliders and both degree dials are adjustable by TalkBack and read their value. PIN entry announces the digit
  count and errors. Controls found below 48 x 48 dp (toolbar icons, chips, colour swatches, the Save, Export and Reset pills, round overlay buttons) were raised to 48 dp. Fixed-width tab labels ellipsize at large font sizes
  instead of overlapping.

### Removed
- Unused code: an unused glass helper, the duplicate press modifier (now one implementation), unused fields on the Albums utility colours, and unused imports across the project.
- Android Studio template colours that nothing referenced.

### Fixed
- Photos tab showed no photos: the floating search pill stretched to the full screen height and covered the grid. It is
  now exactly as tall as its content.
- Collage Studio no longer offers or accepts videos (GitHub issue #1): choosing photos for a collage or GIF lists still
  images only, and a mixed selection builds the collage from its photos and says that videos were left out.
- Grid tiles share one shape and no longer read the theme per cell while scrolling.
- A force-unwrap in the GIF maker that could throw on an unreadable first photo, and three preference reads that force-unwrapped.

## [2.0] - 2026-12-20

First public GitHub release (`versionCode 6`, Android 10 and newer).

### Added
- **Two-layer theme.** Theme Mode (System, Light, Dark, OLED) is separate from Surface Style (Solid, Frosted Glass,
  Liquid Glass). The style applies only to floating bars, the nav capsule, editor docks and sheets.
- **Collage Studio.** A full-screen studio with undo and redo, nine layouts, border, margin and corner-radius sliders
  with live dp readouts, four aspect ratios, six backgrounds, pinch and pan inside a cell, corner and edge handles,
  and tap-to-swap.
- **Photos screen.** A floating search pill, a nav capsule with Photos, Albums and Search, and a detached `+` button
  (Take photo, New album, Select photos). Favorites show a small heart on their thumbnail.
- **Albums screen.** Two-column album cards, with a Utilities list (Favorites, Locked Vault, Trash Bin, Collage & Tools,
  Cleanup, WhatsApp Statuses) below them.
- **Bin.** Solid `Restore (N)` and `Delete Permanently` pills.
- **Photo editor.** A curved straighten dial from -45 to +45 degrees, a Crop / Adjust / Filters / Markup / Tools dock and
  a `Save Copy` button.
- **Video editor.** Save Frame badge, a chip with the video's real resolution and frame rate, a six-tab dock (Trim,
  Rotate, Filters, Speed, Audio, Adjust) and an Export button. Filters and Adjust apply to the preview and to Save
  Frame; exported video stays lossless.
- **Vault and Guest Mode** now block screenshots and the Recents preview (`FLAG_SECURE`).

### Fixed
- Dialog text and icons rendering upside down or zoomed behind floating bars. Glass is now drawn with plain Compose and
  never copies or scales what is behind it.
- A white flash when launching in Dark Mode.
- Overflow (`⋮`) menus that opened offset from their button. They now sit flush under it, with rounded corners and a border.
- Vault summary card: the status dots no longer touch their labels. Vault settings: clearer spacing and line height.
- Vault: a crash during first-time key creation can no longer leave a broken key file. A thumbnail problem while
  importing a backup no longer fails the import or leaves stray files.
- Save Frame now includes the rotation shown in the video preview.
- Collage Studio releases its cached photos when closed and uses less memory on low-end phones.
- Bin buttons no longer cut off "Delete Permanently" on narrow phones.

### Changed
- The Pure black switch moved into Theme Mode as **OLED**. Existing settings are migrated automatically.
- Floating buttons keep a minimum 0.68 tint so icons stay readable, and thumbnail badges use a consistent smoked pill.

### Security and privacy
- Still no internet permission. The Room database stays at version 4 with `MIGRATION_3_4` intact and no destructive
  fallback, so updating keeps favorites and caches.

### Removed
- Bundled ML Kit (OCR text search and People grouping) was removed earlier to keep the app small; it is not coming back.
