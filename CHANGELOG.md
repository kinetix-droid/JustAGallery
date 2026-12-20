# Changelog

All notable changes to JustAGallery. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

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
