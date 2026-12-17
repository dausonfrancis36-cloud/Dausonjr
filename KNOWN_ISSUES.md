# Known Issues & Limitations — Dauson Studio

1. **Robolectric Offline Artifact Fetch Failure (Environment):**
   - `DausonPhase1RobolectricTest` and `ExampleRobolectricTest` fail at test runtime in the offline build container with `MavenArtifactFetcher` `IOException` because SDK 36 `android-all-instrumented` is not pre-cached and outbound HTTP is disabled.
2. **Physical Device / Pixel 6a Verification Pending:**
   - The execution environment does not expose ADB or direct emulator interaction; real Pixel 6a memory, thermal, and `MediaCodecList` behavior must be confirmed on device or via the streaming emulator.
3. **Editing Engines Not Yet Implemented (Expected per Phase Roadmap):**
   - Photo manipulation/export (Phase 3), Video playback/timeline/export (Phase 4), and Audio waveform/DSP/export (Phase 5) are intentionally pending and labeled as such in the Studio Workspace UI.
4. **Remote GitHub Repository:**
   - Local Git repository tracking is initialized for checkpoints; pushing to GitHub requires connecting/syncing via the AI Studio GitHub workspace panel or a configured remote.
