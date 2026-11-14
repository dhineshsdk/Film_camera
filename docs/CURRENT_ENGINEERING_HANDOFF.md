# Current engineering handoff

Updated 15 November 2026. Branch: `codex/clean-start-2026-11-14`.

This checkpoint preserves the local integration history through `7652504`, including eleven commits previously ahead of the remote integration branch, plus the implementation below. Work happened in a separate checkout; no merge to `main` is intended by this push.

## Fix capture storage first

**Reproduced on the connected SM-S926B: taking a photo reports `Capture Error: Operation not permitted`.** The device log identifies `DngSaver.SaveTask.run`, at the call to `File.createTempFile` in the public DCIM directory:

```text
java.io.IOException: Operation not permitted
    at java.io.UnixFileSystem.createFileExclusively0(Native Method)
    at java.io.File.createTempFile(File.java:2023)
    at com.s24film.camera.DngSaver$SaveTask.run(DngSaver.java:327)
```

This is a regression introduced by the temporary-file publication changes. Android scoped storage rejects these non-media temporary files in public media storage. Similar public `.tmp`/`.partial` paths exist in photo export and video trimming and need the same integration fix. Capture metadata JSON is also currently targeted at public storage and should move to app-private storage.

The proposed correction is **not implemented in this checkpoint**: use MediaStore image/video rows with the real MIME type and display name, `RELATIVE_PATH`, and `IS_PENDING=1`; write/sync through an owned file descriptor; validate before setting `IS_PENDING=0`; delete only the newly inserted row on failure. Use a writable descriptor for `MediaMuxer` and a read descriptor to validate the pending output. Preserve originals. Review optional DNG output as well. Avoid success callbacks after a failed publication, and avoid reporting a successful publication as failed merely because indexing/metadata failed.

Reference: [Android shared-media storage](https://developer.android.com/training/data-storage/shared/media). No `MediaStoreOutput` helper or completed storage migration is included. The implementation attempt stopped when the agent usage limit was reached. Partial caller changes depended on that missing helper; they were removed from production source and preserved as a [reference-only draft diff](patches/UNFINISHED_MEDIASTORE_CALLERS.patch), which needs the helper and rebasing before use. The restored editor/video callers pass their Java compile and host recipe checks. Resume the storage fix before installing another purportedly capture-ready build.

## Implemented in source

- Fail-closed build tool checks, Python discovery, source-change guard, embedded source fingerprint and signature checks.
- Correct 8x4 dispatch for the six creative effect shaders; immutable input for neighbor-reading particle/wave-optics passes; edge clamps and error propagation.
- Capture validation, enqueue-time exposure-index/DNG preference snapshots and capture-manifest structure. Public-storage publication remains broken as described above.
- Read-only advertised Camera2 capability export through `adb shell am broadcast -a com.s24film.camera.DEBUG --es cmd capabilities`.
- Persistent private photo recipes, bounded decoding, EXIF orientation, corrected crop geometry, style copy/paste and gesture-aware Undo/Redo.
- Expanded effect selection and permission/mode-dependent audio helper lifecycle. Cosmic Spark is an artistic simulation, not particle detection.
- MP4 library entries; preview and keyframe-aligned trim export; persistent trim/sound settings and silent export. Storage and device playback still require validation.
- Read-only content-URI sharing through the system chooser; original files remain unchanged.
- Photo Natural/Freeze motion intent with a hardware-aware approximately 1/125-second automatic target, explicit manual/stack/Pro/Video overrides, and no motion-detection claim.
- Volume-key still shutter through the timer/busy capture path, with a persistent toggle and repeat suppression.
- Linear-light interpolation in the existing HLG encoder conversion. This does **not** add true captured HDR latitude or fix encoded/log-look interpretation.

## What was actually verified

The final local build passed Android resource/Java/native/shader compilation, APK signing and alignment checks. Source fingerprint packaged in the installed APK:

```text
9b9c34a72be633590012e8ad3067eba8786df4c742872d3c8cfc806454c4cf19
```

APK SHA-256:

```text
420639daf349a13dabdee7f7354e8ae808add90e17ff77ca5ffeadd6251bc842
```

Host checks passed: build preflight/source consistency; 602 recipe/geometry, 38 style, 16 history, 40 video-recipe, 6,168 trim-timing, 59 motion-policy, 89 volume-key and 55 share-path checks; six effect shader contracts/eight coverage dimensions; 103 source-driven HLG fixtures; source UTF-8 checks. These counts are assertions/fixtures, not device scenarios. Windows could not run the sharing symlink fixtures. Android `AtomicFile`, codecs, permissions, UI and storage still need real-device tests.

The APK installed successfully while preserving app data. The initial locked/background launch failed camera access. An unlocked clean restart recovered: live RAW metering and repeated GPU frame processing were observed. **Subsequent user capture failed**, proving that the successful startup/host tests did not validate the save path. Do not repeat the earlier claim that capture is fully working.

## Remaining renderer and product boundaries

1. A source audit confirmed a native volumetric parameter data race: the setter writes a plain float bundle while master rendering reads it under a different mutex. The unfinished fix was reverted before the verified build. Use a short separate state lock and an immutable per-master snapshot; do not hold the rendering/GPU lock on the UI thread.
2. Video currently renders from a display-sized live target before resizing to the encoded raster. Encoded dimensions do not prove corresponding resolved detail.
3. HLG conversion starts from an SDR rendering. Live alpha is 1, not hidden highlight gain. Genuine HDR requires an explicit renderer/output design; some encoded/log looks also need distinct color semantics.
4. Capture depth is CPU ONNX; editor depth artwork remains a luminance/position approximation. It is not metric geometry or full live depth fusion.
5. The catalogue contains 243 authored profiles, not 243 independently measured film matches. Historical filenames/logs saying 120 are stale.
6. The original standalone LightLoop exporter remains a prototype without a complete user workflow. Astro, a full video timeline, scene-linear RAW redevelopment and the larger roadmap are future work.

## Next verification sequence

1. Implement the shared MediaStore pending-output path for capture, photo export, video export and optional DNG; keep JSON recipes/manifests private.
2. Build once with source frozen, install, and verify a real photo saves and appears in Gallery. Check file length, JPEG decoding, callback result and metadata location.
3. Test photo export, muted/unmuted video trimming, cancellation, A/V sync and pending-row cleanup on the phone. Preserve existing media throughout.
4. Fix the native parameter race and validate creative effects while changing controls during a master capture.
5. Continue the research roadmap using measured per-lens capability, quality, memory and thermal gates.

Private logs, phone dumps, APK backups, model caches, signing keys and local status JSON remain outside Git. Do not publish those incidentally.
