# Dauson Studio

**Dauson Studio** is an original, offline-first native Android creative editing suite built with Kotlin and Jetpack Compose, uniting **Photo Studio**, **Video Studio**, and **Audio Studio** around a shared local project and media system.

## Current Milestone Status
- **Phase 0 (Project Preparation & Documentation):** Completed baseline setup and documentation.
- **Phase 1 (Foundation & Architecture):** Implemented and compiled (dark studio design system, adaptive navigation, manual cumulative editing modes, Room local project/media database, DataStore preferences, zero-permission media importing, and hardware capability detection).
- **Phases 2–9 (Editing Mode Refinement & Photo/Video/Audio Engines):** Pending.

## Primary Target Hardware
- **Primary Test Device:** Google Pixel 6a (6 GB RAM, 128 GB storage, Google Tensor, 1080p hardware encoding target).
- **Adaptive Support:** Compatible Android devices (`minSdk = 24`, `targetSdk = 36`) using live capability inspection (`ActivityManager`, `MediaCodecList`, `StatFs`, `OpenGL ES`) to scale previews and surface advisories without locking user mode choices.

## Editing Modes (Cumulative)
1. **Standard:** Essential creative tools across Photo, Video, and Audio.
2. **Professional:** All Standard tools plus layers, masks, curves, HSL, multitrack timelines, keyframes, EQ, compression, and reverb.
3. **Advanced:** All Standard & Professional tools plus non-destructive RAW workflows, LUTs, motion tracking, proxy pipelines, and pro audio effects chains.

## Project Documentation
- [ARCHITECTURE.md](ARCHITECTURE.md) — Clean/MVVM package structure, persistence, and capability model.
- [DEVELOPMENT_WORKFLOW.md](DEVELOPMENT_WORKFLOW.md) — Mandatory phased build, test, and checkpoint workflow.
- [DEPENDENCIES.md](DEPENDENCIES.md) — Active Gradle/SDK dependencies, versions, and compatibility notes.
- [TESTING_REPORT.md](TESTING_REPORT.md) — Honest build, JVM unit test, Robolectric, and device test records.
- [KNOWN_ISSUES.md](KNOWN_ISSUES.md) — Open constraints, offline container limits, and pending validations.
- [CHANGELOG.md](CHANGELOG.md) — Milestone history and versioned project changes.
