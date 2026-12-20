# AGENTS.md

## Project snapshot
- Single-module Android app (`:app`), Kotlin + Jetpack Compose (Material 3), minSdk 29 / targetSdk 35 / Java 17.
- Package/namespace: `com.justagallery.app`. Main entrypoints: `app/src/main/java/com/justagallery/app/MainActivity.kt`, `GalleryApp.kt`, `GalleryViewModel.kt`.
- No tests, no CI workflows, no lint/static-analysis config in this repo. `README.md` and `CHANGELOG.md` describe the release; build files are the source of truth.

## Build commands (Windows)
- Build release APK: `.\gradlew.bat assembleRelease`
- Build debug APK: `.\gradlew.bat :app:assembleDebug`
- Install debug on a connected device/emulator: `.\gradlew.bat :app:installDebug`
- Release signing: if `keystore.properties` exists in repo root with `storeFile`, `storePassword`, `keyAlias`, `keyPassword`, release uses it; otherwise release falls back to the debug key (do not publish debug-signed builds).

## Architecture / where to change things
- `app/src/main/java/com/justagallery/app/data/` is the data layer:
  - `MediaRepository.kt`: MediaStore scan + Room cache sync (`sync()`), permission helpers, favorites/camera metadata access. This is the source of truth for gallery contents.
  - `Database.kt`: Room entities/DAO (`Media`, `Meta`, `Favorite`) and migrations (`MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`). Room schema export is disabled (`exportSchema = false`).
  - `Prefs.kt`: global `SharedPreferences`-backed singleton initialized in `GalleryApp.onCreate()`; many screens read it directly.
  - `Vault.kt`, `Thumbnails.kt`, `SmartFilters.kt`: vault/storage helpers, thumbnail/loading helpers, offline smart filters.
- `app/src/main/java/com/justagallery/app/ui/`: Compose UI. `GalleryScreen.kt` is the main hub/state owner for gallery navigation (tabs/folders/search/selection/viewer flows); feature screens live alongside it (`Viewer.kt`, `EditorScreen.kt`, `VaultScreen.kt`, etc.).
- Navigation is state-driven in Compose (no Navigation component). `MainActivity` hosts `GalleryScreen` and handles external `ACTION_VIEW` image/video opens.

## Repo-specific constraints / gotchas
- App is intentionally 100% offline. `AndroidManifest.xml` explicitly removes `INTERNET`/`ACCESS_NETWORK_STATE`/`ACCESS_WIFI_STATE` via `tools:node="remove"`; do not add network features or permissions.
- Media access is MediaStore-based with Android-version-specific permission sets (`MediaRepository.permissions`/`missingPermissions()`); keep manifest permissions and runtime permission logic in sync.
- `MediaRepository.sync()` diffs MediaStore results into Room and runs on IO with a mutex; camera/lens EXIF indexing runs as a separate background pass. Preserve this behavior when changing scan/index logic.
- When changing persisted data shape, update Room entities/DAO and add a migration in `Database.kt`; there is no destructive migration fallback and there must never be one. `OcrRow`, `Person`, `FaceRow` and `FaceDone` are retired v1.2 tables kept as dormant entities so the Room schema hash matches devices already on DB v4; do not delete them without a new migration and version bump.
- Dependencies are declared inline in `app/build.gradle.kts` (no `libs.versions.toml`). `androidResources.localeFilters += listOf("en")` keeps only English resources.
- `gradle.properties` is tuned for low-memory Windows builds (small JVM heap, in-process Kotlin compiler, caching/parallel enabled). Avoid raising memory settings casually.
- Generated/local artifacts (`build/`, `.gradle/`, `.idea/`, `local.properties`, signing files) are ignored; do not commit keystores/APKs/AABs.

## Strict rules (do not break)
- SDK/compatibility: keep `compileSdk = 35`, `targetSdk = 35`, and `minSdk = 29` (Android 10).
- Zero network: NEVER add `android.permission.INTERNET` or `android.permission.ACCESS_NETWORK_STATE` to `AndroidManifest.xml`. Use only 100% offline bundled libraries.
- Android 10 (API 29) safety: any Android 13+ (API 33+) `RuntimeShader` or `RenderEffect` code must be wrapped in `@RequiresApi(33)` helper functions with clean fallbacks for older Android versions.
- Vault & update safety: never lower `versionCode` (v1.0=1, v1.1=2, v1.2=3, v2.0 GitHub release=6) and never use `fallbackToDestructiveMigration()` in `app/src/main/java/com/justagallery/app/data/Database.kt` / Room setup.
- v2.0 removed bundled ML Kit (OCR text search, "Copy text", People face grouping) to keep the app around 5 MB. Do not add ML Kit or any other large bundled model back.
- Surfaces: floating chrome uses `glass()` / `LiquidGlassSurface` in `ui/Glass.kt` (tint plus border only). Never reintroduce a screen-capture, mirrored or refracting layer behind UI: it renders text upside down. Theme Mode and Surface Style live in `ui/theme/Surface.kt` (`LocalGlassConfig`).
- Vault and Guest Mode must call `SecureWhile()` (see `ui/ScreenSecurity.kt`); `MainActivity` sets `FLAG_SECURE` from it. Do not set the flag from screens directly.
