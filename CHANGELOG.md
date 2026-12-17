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
