# Film_camera

Native Android film-camera project targeting the Samsung Galaxy S24+ (Exynos 2400). Java Camera2 acquisition feeds a C++20/Vulkan renderer, with a 243-profile authored look catalogue, photo editing, and HEVC recording.

**Development checkpoint, 15 November 2026:** the scoped-storage capture regression is fixed and real JPEG saves have been verified on the phone. Bounded camera recovery and stale-session guards are included. This remains a development build; export, recovery under all failure conditions, and sustained recording need further device validation. See [the current engineering handoff](docs/CURRENT_ENGINEERING_HANDOFF.md).

Start here:

- [Current implementation, validation, known bugs and next steps](docs/CURRENT_ENGINEERING_HANDOFF.md)
- [Research and proposed camera roadmap](docs/FILM_CAMERA_MOONSHOT_ROADMAP.md) — a proposal and historical source audit, not a list of shipped features
- [Earlier November engineering context](docs/AI_COLLABORATION_HANDOFF.md)

## Build

Run `powershell -NoProfile -ExecutionPolicy Bypass -File .\build_sprint1.ps1` from the repository. The script currently expects Windows, Android SDK/platform/build-tools 34, NDK 26.3.11579264, CMake 3.22.1 and JDK 21.0.10 at the paths declared in the script. Configure those paths for another machine. Select a real Python 3 interpreter with `-PythonExecutable` or `CAMERA_PYTHON`; `-PreflightOnly` checks tools first.

ONNX Runtime and depth/matting dependencies are downloaded into the ignored `.build_cache` and checked against pinned SHA-256 values. A local debug signing key is required at `phase0-probe/debug.keystore`; signing keys, caches, APKs and personal test media are intentionally excluded from Git. Generate your own debug key for a fresh setup. Replacing an existing phone installation requires the original signing identity.

Output: `phase1-skeleton/build/aligned.apk`. Builds check native exit codes and source consistency, verify signing, and package a source fingerprint in `assets/build-provenance.json`.

## Validation

Host test runners live in `tools/test_*.ps1`; shader checks are `tools/check_renderer_contracts.py` and `tools/check_hlg_resampling.py`. Some runners require Android platform 34, the configured JDK, and the Android-compatible JSON JAR specified by their parameters. Defaults are local-machine paths; pass explicit dependency paths on another machine. The host `AtomicFile` adapter is a test substitute, not an Android storage integration test.

Build and host-test success do not establish working capture, HDR fidelity, device performance, or all-lens reliability. See the handoff for actual phone results.
