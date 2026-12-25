# JustAGallery

A fast, lightweight (~5.4 MB) Android photo and video gallery built with Jetpack Compose and Material 3. All internet permissions (INTERNET, ACCESS_NETWORK_STATE, and ACCESS_WIFI_STATE) are stripped from the manifest, so your photos never leave your phone.

## Screenshots

| Photos | Private Vault | Photo Editor | Video Trimmer |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/photos.png" width="200"> | <img src="docs/screenshots/vault.png" width="200"> | <img src="docs/screenshots/editor.png" width="200"> | <img src="docs/screenshots/trimmer.png" width="200"> |

## What it does

- **100% Offline:** No network permissions, no analytics, no accounts, and no cloud uploads.
- **Private Vault:** Locks sensitive photos and videos with Android Keystore AES-256 encryption, PIN or fingerprint unlock, decoy PIN, optional self-destruct after 10 failed tries, intruder selfie capture, screenshot blocking (FLAG_SECURE), and encrypted .jgv backups.
- **Themes & Surfaces:** Supports System, Light, Dark, and True OLED (#000000) themes paired with Solid, Frosted, or Liquid Glass surfaces.
- **Photo & Video Tools:** Built-in photo editor (straighten dial, tone/color adjustments, markup, before/after compare, EXIF removal), lossless video trimmer with frame capture, 9-layout collage maker, and offline GIF maker.
- **Everyday Utilities:** WhatsApp Status saver, duplicate and blurry photo cleanup, recycle bin with undo, guest mode, and a home screen widget.

## Download

Grab the latest signed APK from [GitHub Releases](https://github.com). Requires Android 10 (API 29) or newer. You can also track and auto-update releases using [Obtainium](https://github.com) with this repository URL.

## Build from source

```bash
git clone https://github.com
cd JustAGallery
./gradlew assembleRelease
```

## License

MIT License — built by [Kinetix Droid](https://github.com).


