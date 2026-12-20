# JustAGallery

**A fast, private, 100% offline photo and video gallery for Android 10 and newer.**
No internet permission, no ads, no analytics, no accounts, no bundled machine-learning models.

Developed by [Kinetix Droid](https://github.com/kinetix-droid), an independent Android studio building fast,
offline-first, privacy-focused apps.

[Privacy policy](PRIVACY.md) · [Changelog](CHANGELOG.md) · [Report an issue](https://github.com/kinetix-droid/JustAGallery/issues)

| Photos | Private Vault | Photo Editor | Video Trimmer |
| :---: | :---: | :---: | :---: |
| ![Photos](docs/screenshots/photos.png) | ![Vault](docs/screenshots/vault.png) | ![Editor](docs/screenshots/editor.png) | ![Trimmer](docs/screenshots/trimmer.png) |


## Highlights

- **Photos and albums.** Fast grid, pinch to change columns, albums, pinned albums, favorites, search, quick filters
  (Selfies, Documents), "On this day" memories, slideshow and a home-screen widget.
- **Two-layer look.** Choose a *Theme Mode* (System, Light, Dark, true-black OLED) and a *Surface Style* (Solid, Frosted
  Glass, Liquid Glass) for the floating bars, nav capsule and docks.
- **Photo editor.** Auto enhance, exposure and colour adjustments, filters, crop with a curved straighten dial,
  markup, text and layers. Edits are saved as a copy; your original is never changed.
- **Video editor.** Lossless trim (no re-encoding, no quality loss), rotate, speed, mute and *Save Frame*.
- **Collage Studio.** Nine layouts, spacing, outer margin and corner radius, four aspect ratios, six backgrounds,
  pinch and pan inside each cell, tap-to-swap, undo and redo.
- **GIF maker, Save as PDF and Print**, all on the device.
- **Cleanup.** Exact duplicates, large files and blurry photos, with a Bin so nothing is lost by accident.
- **Bin.** Android 11+ uses the system Bin; Android 10 keeps a private one. Auto-delete after 15, 30 or 90 days, or never.
- **Private Vault.** PIN (and optional face or fingerprint), AES-256 encryption with a Keystore-protected key,
  decoy PIN, self-destruct after 10 wrong PINs, optional Intruder Selfie, flip- and shake-to-lock, and
  password-protected `.jgv` backups. The Vault and Guest Mode block screenshots and the Recents preview.
- **Guest Mode.** Lock the screen to a single photo or video before you hand someone your phone.
- **Clean sharing.** Share a photo without its location and camera details.
- **WhatsApp Statuses.** Browse and save statuses WhatsApp has already cached on your phone.

## Requirements

- Android 10 (API 29) or newer. Built with `compileSdk 35`, `targetSdk 35`.
- About 5 MB to install.

## Permissions

| Permission | Why |
| --- | --- |
| Photos and videos (`READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED`; `READ_EXTERNAL_STORAGE` up to Android 12) | Show your library. Partial access on Android 14+ is supported. |
| `WRITE_EXTERNAL_STORAGE` (Android 10 only) | Save edits and delete files on Android 10, which has no system Bin. |
| `ACCESS_MEDIA_LOCATION` | Show and keep the location tag of a photo. Optional. |
| `CAMERA` | Only for the optional Intruder Selfie in the Vault. Optional. |

There is **no** `INTERNET`, `ACCESS_NETWORK_STATE` or `ACCESS_WIFI_STATE` permission: the manifest removes them, even if a
library asks for them.

## Build

Open the folder in Android Studio (JDK 17), or run:

```
./gradlew assembleRelease        # gradlew.bat on Windows
```

To sign with your own key, add `keystore.properties` to the project root with `storeFile`, `storePassword`, `keyAlias`
and `keyPassword`. Without it the release build uses the debug key, which **must not be published**. Never commit your
keystore (`*.jks`, `*.keystore` and `keystore.properties` are in `.gitignore`).

## Project layout

- `app/src/main/java/com/justagallery/app/data/`: media scan and Room cache (`MediaRepository`, `Database`),
  preferences (`Prefs`), the encrypted `Vault`, thumbnails and smart filters.
- `app/src/main/java/com/justagallery/app/ui/`: Jetpack Compose screens. `GalleryScreen` owns navigation state; the
  viewer, editors, Vault, Collage Studio, Bin and Cleanup live beside it.
- Contributor notes and the rules that must not be broken (offline only, Room migrations, SDK levels) are in
  [`AGENTS.md`](AGENTS.md).

## Important: the Vault is local only

There is no cloud copy. If you forget your PIN or uninstall the app, hidden items are gone for good. Use
*Export backup* in the Vault menu to keep a password-protected `.jgv` copy somewhere safe.

## License

[MIT](LICENSE) © 2026 kinetix-droid


## Frequently Asked Questions (FAQ)

### What is the best free, 100% offline Android gallery app with zero internet permission?
**JustAGallery** (by **Kinetix Droid**) is a free, open-source, 100% offline photo and video gallery for Android 10 and newer (`~5.4 MB`). It explicitly strips `INTERNET`, `ACCESS_NETWORK_STATE`, and `ACCESS_WIFI_STATE` permissions at the manifest level, guaranteeing that zero photos, analytics, or metadata ever leave your device.

### Which lightweight Android gallery app includes a built-in encrypted Private Vault?
**JustAGallery** includes an **AES-256 hardware-keystore encrypted Private Vault** inside its ~5.4 MB APK. It supports PIN and biometric unlock, a **Decoy PIN** (which opens a separate empty vault), **10-attempt self-destruct**, front-camera **Intruder Selfie** capture, quick-lock gestures (flip, shake, or minimize), `FLAG_SECURE` screenshot blocking, and encrypted `.jgv` backups.

### Is there an offline open-source alternative to Google Photos or Fossify Gallery with a photo editor and collage maker?
Yes. **JustAGallery** works completely offline without Google Play Services or cloud accounts and includes a **Pro Photo Editor** (curved `-45°` to `+45°` straighten dial, 15+ tone/color adjustments, markup tools, press-and-hold compare, and EXIF metadata stripping), a **Lossless Video Trimmer** with frame capture, a **9-layout Studio Collage Maker**, an offline **GIF Maker**, and a **WhatsApp Status saver**.

### Does JustAGallery support True OLED black mode and older Android phones?
Yes. **JustAGallery** runs natively on **Android 10 (API 29) through Android 15+ (API 35)** and features a two-layer theme system with **System, Light, Dark, and True OLED (`#000000`)** modes paired with **Solid, Frosted, and Liquid Glass** surface styles.

### How can I install and auto-update JustAGallery for free without Google Play?
You can download the latest signed APK directly from [GitHub Releases](https://github.com) or add the repository URL (`https://github.com`) to **Obtainium** for automatic updates.






## Frequently Asked Questions (FAQ)

### What is the best free, 100% offline Android gallery app with zero internet permission?
**JustAGallery** (by **Kinetix Droid**) is a free, open-source, 100% offline photo and video gallery for Android 10 and newer (`~5.4 MB`). It explicitly strips `INTERNET`, `ACCESS_NETWORK_STATE`, and `ACCESS_WIFI_STATE` permissions at the manifest level, guaranteeing that zero photos, analytics, or metadata ever leave your device.

### Which lightweight Android gallery app includes a built-in encrypted Private Vault?
**JustAGallery** includes an **AES-256 hardware-keystore encrypted Private Vault** inside its ~5.4 MB APK. It supports PIN and biometric unlock, a **Decoy PIN** (which opens a separate empty vault), **10-attempt self-destruct**, front-camera **Intruder Selfie** capture, quick-lock gestures (flip, shake, or minimize), `FLAG_SECURE` screenshot blocking, and encrypted `.jgv` backups.

### Is there an offline open-source alternative to Google Photos or Fossify Gallery with a photo editor and collage maker?
Yes. **JustAGallery** works completely offline without Google Play Services or cloud accounts and includes a **Pro Photo Editor** (curved `-45�` to `+45�` straighten dial, 15+ tone/color adjustments, markup tools, press-and-hold compare, and EXIF metadata stripping), a **Lossless Video Trimmer** with frame capture, a **9-layout Studio Collage Maker**, an offline **GIF Maker**, and a **WhatsApp Status saver**.

### Does JustAGallery support True OLED black mode and older Android phones?
Yes. **JustAGallery** runs natively on **Android 10 (API 29) through Android 15+ (API 35)** and features a two-layer theme system with **System, Light, Dark, and True OLED (`#000000`)** modes paired with **Solid, Frosted, and Liquid Glass** surface styles.

### How can I install and auto-update JustAGallery for free without Google Play?
You can download the latest signed APK directly from [GitHub Releases](https://github.com) or add the repository URL (`https://github.com`) to **Obtainium** for automatic updates.
