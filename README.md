# JustAGallery


| Photos Grid | Private Vault | Pro Photo Editor | Video Trimmer |
| :---: | :---: | :---: | :---: |
| ![Photos Grid](screenshots/photos.png) | ![Private Vault](screenshots/vault.png) | ![Pro Photo Editor](screenshots/editor.png) | ![Video Trimmer](screenshots/trimmer.png) |


An offline photo and video gallery for Android 7.0 and newer. Developed by [Kinetix Droid](https://github.com/kinetix-droid).

Source code and issues: https://github.com/kinetix-droid/JustAGallery

- Photos, albums, search, favorites, Bin and cleanup
- Editor with auto enhance, adjustments, filters, crop and markup
- Lossless video trimmer
- PIN-protected, encrypted Private Vault with password-protected backups
- No internet permission ([privacy policy](PRIVACY.md))

## Build

Open the folder in Android Studio, or run `./gradlew assembleRelease` (`gradlew.bat` on Windows).

To sign with your own key, add `keystore.properties` to the project root with `storeFile`, `storePassword`,
`keyAlias` and `keyPassword`. Without it the release build uses the debug key, which must not be published.
