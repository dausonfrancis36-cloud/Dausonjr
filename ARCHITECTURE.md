# Architecture — Dauson Studio

Dauson Studio follows **MVVM + Clean Architecture** principles in a single Android application module (`:app`, `namespace = "com.example"`, `applicationId = "com.aistudio.dausonstudio.dvnqrx"`) to keep builds fast while separating UI, domain rules, persistence, and hardware inspection.

## Package Layout (`app/src/main/java/com/example/`)

- **`DausonStudioApplication.kt` & `MainActivity.kt`**
  - Initializes `AppContainer` and hosts edge-to-edge Jetpack Compose UI with `DausonStudioTheme`.
- **`di/AppContainer.kt`**
  - Lightweight constructor-injection container wiring Room DAOs, DataStore preferences, `LocalStorageManager`, `AndroidDeviceCapabilityDetector`, and repositories.
- **`domain/`**
  - `model/EditingMode.kt` — Cumulative tiers (`STANDARD`, `PROFESSIONAL`, `ADVANCED`) with monotonic `includes()`.
  - `model/StudioType.kt` — `PHOTO`, `VIDEO`, `AUDIO`, `UNIFIED`.
  - `model/StudioProject.kt` — Versioned `ProjectManifest` (`schemaVersion = 1`) and `StudioProject`.
  - `model/MediaAsset.kt` — Shared media asset metadata and `AssetAvailability` (`READY`, `MISSING_ORIGINAL`).
  - `model/DeviceCapabilities.kt` — RAM, CPU, ABI, OpenGL ES, storage, `CodecSupport`, `PerformanceTier`, and warnings.
  - `capabilities/FeatureGate.kt` — Cumulative feature matrix per studio/mode and hardware headroom evaluator.
- **`data/`**
  - `local/db/` — Room `DausonDatabase` (`projects`, `media_assets`, `project_media_links`), entities, and reactive Flow DAOs.
  - `local/preferences/` — DataStore `StudioPreferencesRepository` (editing mode, dark theme default, proxy editing, autosave).
  - `local/capabilities/` — `AndroidDeviceCapabilityDetector` inspecting real `ActivityManager`, `MediaCodecList`, `StatFs`, and `EGL/GLES`.
  - `local/storage/` — `LocalStorageManager` for isolated `.dausonproj.json` manifest backups, non-destructive `MediaMetadataRetriever` / `BitmapFactory` / `MediaExtractor` inspection, and cache management.
  - `repository/` — `ProjectRepository` and `MediaLibraryRepository`.
- **`ui/`**
  - `theme/` — Default obsidian dark palette (`Color.kt`), bundled `Space Grotesk` / `Plus Jakarta Sans` / `JetBrains Mono` (`Type.kt`), and `DausonStudioTheme`.
  - `navigation/DausonNavGraph.kt` — Type-safe `@Serializable` Navigation Compose routes with adaptive `NavigationBar` (`< 600.dp`) and `NavigationRail` (`>= 600.dp`).
  - `home/`, `studio/`, `library/`, `settings/`, `components/`, `DausonViewModelFactory.kt`.

## Data Durability & Non-Destructive Rules
- Original user media is never overwritten; media selection uses zero-permission Android Photo Picker (`PickVisualMedia`) and Storage Access Framework (`OpenDocument`).
- Project manifests are stored in Room and mirrored as versioned `.dausonproj.json` files inside app-private storage (`filesDir/dauson_projects/`) to support future schema migrations and recovery.
- Switching `EditingMode` preserves all saved projects and linked media assets.
