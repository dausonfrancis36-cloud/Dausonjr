# Dependencies — Dauson Studio

Toolchain and active dependencies verified from `gradle/libs.versions.toml` and `app/build.gradle.kts`.

## Build Toolchain
| Component | Version |
| :--- | :--- |
| Gradle Wrapper | `9.3.1` |
| Android Gradle Plugin (AGP) | `9.1.1` |
| Kotlin / Compose Compiler / Serialization | `2.4.21` |
| KSP | `2.3.14` |
| `compileSdk` / `targetSdk` / `minSdk` | `36` (minor 1) / `36` / `24` |

## Active Runtime Libraries
| Library | Version | Purpose |
| :--- | :--- | :--- |
| Jetpack Compose BOM | `2024.09.00` | Material 3 UI, Foundation, Graphics, Icons Extended |
| AndroidX Activity Compose | `1.10.1` | Edge-to-edge, `PickVisualMedia`, `OpenDocument` |
| AndroidX Core KTX | `1.18.0` | Core Android KTX extensions |
| Lifecycle Runtime / ViewModel Compose | `2.8.7` | `ViewModel`, `collectAsStateWithLifecycle` |
| Navigation Compose | `2.8.9` | Type-safe `@Serializable` route navigation |
| Room Runtime & KTX + Compiler (KSP) | `2.7.0` | Local SQLite persistence for projects & media library |
| DataStore Preferences | `1.1.7` | Offline mode, theme, proxy, and autosave settings |
| Coil Compose | `2.7.0` | Memory-aware image/thumbnail loading |
| Kotlinx Coroutines (Core / Android) | `1.10.2` | Asynchronous background execution & Flows |
| Kotlinx Serialization JSON | `1.8.1` | Versioned `ProjectManifest` JSON serialization |

## Test Libraries
- `junit:4.13.2`, `kotlinx-coroutines-test:1.10.2`, `androidx.test:core:1.6.1`, `androidx.test.ext:junit:1.3.0`, `androidx.compose.ui:ui-test-junit4`, `org.robolectric:4.16.1`.

## Deferred / Commented-Out Template Dependencies
Unused template libraries (`firebase-*`, `retrofit`, `moshi`, `okhttp`, `camera-*`, `play-services-location`) remain commented out in `app/build.gradle.kts` to minimize APK size until explicitly needed.
