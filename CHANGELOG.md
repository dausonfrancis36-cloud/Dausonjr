# Changelog — Dauson Studio

## [Phase 0] — 2026-12-17
### Added
- Baseline project documentation: `README.md`, `ARCHITECTURE.md`, `DEVELOPMENT_WORKFLOW.md`, `DEPENDENCIES.md`, `TESTING_REPORT.md`, `KNOWN_ISSUES.md`, and `CHANGELOG.md`.
- Local Git repository initialization and baseline checkpoint (`phase-0-project-preparation`).

## [Phase 1] — 2026-12-17
### Added
- Original Dauson Studio dark obsidian design system, geometric branding, custom typography (`Space Grotesk`, `Plus Jakarta Sans`, `JetBrains Mono`), and adaptive launcher icon.
- Type-safe Navigation Compose shell with adaptive `NavigationBar` / `NavigationRail` (`Home`, `Studios`, `Library`, `Settings`).
- Cumulative `EditingMode` (`Standard`, `Professional`, `Advanced`) and `FeatureGate` catalog.
- Local Room database (`DausonDatabase`), versioned `ProjectManifest` v1 JSON backup, DataStore settings, zero-permission Photo Picker & SAF audio importing, and `AndroidDeviceCapabilityDetector`.

## [Phase 2] — 2026-12-17
### Added
- Dedicated `ModeSelectionScreen` and `ModeSelectionViewModel` accessible from Home, Studios, Mode bottom sheet, and Settings with responsive layout across handheld and wide screens.
- Three cumulative, manually controlled editing mode cards (`Standard`, `Professional`, `Advanced`) with clear capability breakdowns, active selection state, and project/media preservation confirmations.
- Centralized `FeatureGate` API (`StudioFeature`, `FeatureAccessState`, `hasModeAccess`, `getFeatureAccess`, `accessMatrixForStudio`) accurately labeling Phase 3–8 editing tools as upcoming.
- Hardened DataStore preference error recovery (`IOException` fallback and `Result`-checked writes) and actionable non-blocking hardware warning alternatives.
- `Phase2EditingModesTest` JVM unit test suite.

## [Phase 3] — 2026-12-17
### Added
- Dedicated `PhotoEditorScreen`, `PhotoEditorPanels`, and `PhotoEditorViewModel` with responsive dark studio layout (`PhotoEditorRoute`).
- Zero-permission photo import (`PickVisualMedia`, SAF `OpenDocument`, and Shared Media Library) supporting JPEG, PNG, and WebP with EXIF orientation normalization and memory-safe `inSampleSize` decoding.
- Real non-destructive `PhotoProcessingEngine` & `PhotoColorMath` implementing interactive corner-draggable Crop & aspect presets, ±90° rotate, flip, straighten angle, resize, Brightness, Contrast, Saturation, Warmth, Tint, and 6 creative Filter presets with intensity control.
- Lightweight `PhotoEditHistory` undo/redo/reset stack (parameter snapshots only, zero duplicate full-res bitmaps) plus Compare Original preview toggle and `ProjectManifest.photoState` project save/reopen persistence.
- Real verified JPEG/PNG/WebP export to `MediaStore` (`Pictures/Dauson Studio`) or SAF `CreateDocument` with storage headroom check and progress feedback.
- `Phase3PhotoStudioTest` JVM unit test suite.

## [Photo Studio — Milestone 1] — 2026-12-18
### Fixed & Improved
- Resolved `"Invalid or unreadable image: Unable to open image stream."` root causes by atomically mirroring imported Photo Picker and SAF URIs into isolated `dauson_media_links` storage during import (`LocalStorageManager.mirrorAndInspectPhotoUri`), adding `openAssetFileDescriptor` and bare-path stream fallbacks, and rejecting corrupted/0-byte/unsupported files before project creation.
- Added missing-photo relink recovery in `PhotoEditorViewModel` & `PhotoEditorPanels` that preserves all saved non-destructive edits while restoring access, plus an always-accessible photo import/switch button in the inspector.
- Enhanced `PhotoProcessingEngine` & `PhotoExportDialog` with user-selectable export resolution presets (`Canvas`, `2048px Max`, `1080px Max`), sanitized filenames, `MediaStore` metadata population (`WIDTH`, `HEIGHT`, `DATE_TAKEN`, `SIZE`) + post-export verification, `WEBP_LOSSLESS` support at 100% quality (Android 11+), and original-file overwrite prevention.
- Autosaved undo, redo, and reset transitions when autosave is enabled so reopened projects preserve exact history states.
- Deferred all Video Studio / Audio Studio work and removed temporary Media3 dependencies so Photo Studio Milestone 1 stays isolated and clean.
