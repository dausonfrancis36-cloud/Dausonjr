# Known Issues & Limitations — Dauson Studio

1. **Robolectric Maven Central Rate Limiting (Resolved):**
   - `DausonPhase1RobolectricTest` and `ExampleRobolectricTest` previously failed in `MavenArtifactFetcher` due to HTTP 429 responses from `repo1.maven.org`. `app/build.gradle.kts` now configures `robolectric.dependency.repo.url` to `https://maven-central.storage-download.googleapis.com/maven2`, and all 5 Robolectric tests pass.
2. **Physical Device / Pixel 6a Verification Pending:**
   - The execution environment does not expose ADB or direct emulator interaction; real Pixel 6a memory, thermal, and `MediaCodecList` behavior must be confirmed on device or via the streaming emulator.
3. **Editing Engines Not Yet Implemented (Expected per Phase Roadmap):**
   - Photo manipulation/export (Phase 3), Video playback/timeline/export (Phase 4), and Audio waveform/DSP/export (Phase 5) are intentionally pending and labeled as such in the Studio Workspace UI.
4. **Remote GitHub Repository:**
   - Local Git repository tracking is initialized for checkpoints; pushing to GitHub requires connecting/syncing via the AI Studio GitHub workspace panel or a configured remote.
