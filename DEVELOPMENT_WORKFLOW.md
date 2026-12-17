# Development Workflow — Dauson Studio

All work on Dauson Studio follows one scoped task at a time to protect working code and prevent regressions.

## Five-Step Task Cycle
1. **Inspect:** Read affected source files, Gradle files, and manifests before making edits.
2. **Plan:** Define the minimal change set, affected files, risks, and verification criteria.
3. **Implement:** Make focused edits preserving existing working features and handling unsupported formats/devices safely.
4. **Build & Test:** Compile the APK via Gradle, run JVM unit tests, and verify behavior without hiding errors.
5. **Report & Save:** Record exact files changed, build/test outcomes, known limitations, and commit a verified Git checkpoint.

## Phased Roadmap
- **Phase 0:** Project preparation, Git baseline, and documentation.
- **Phase 1:** App foundation, architecture, dark design system, navigation, Room DB, and hardware detection.
- **Phase 2:** Standard, Professional, and Advanced cumulative mode workflows and verification.
- **Phase 3:** Photo Studio MVP (crop, rotate, resize, brightness/contrast/saturation, filters, text, export).
- **Phase 4:** Video Studio MVP (import, playback, trim/split/merge, basic audio/text, 1080p export).
- **Phase 5:** Audio Studio MVP (import, waveform, trim/split/merge, volume, fade in/out, export).
- **Phase 6:** Shared project & media integration, relinking, recovery, and storage controls.
- **Phase 7:** Advanced editing features (layers, masks, curves, multitrack, keyframes, EQ/dynamics, proxies).
- **Phase 8:** Performance optimization and compatibility testing (Pixel 6a 6GB RAM target).
- **Phase 9:** Final quality assurance and release preparation.
