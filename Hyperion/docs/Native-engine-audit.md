# Film native engine audit

Studio 8.3.0, source baseline eaa5af5, S24+ main camera. **Keep the shipping RAW renderer while building an independently testable capture path.** The fastest opportunity is to measure and shorten exposure settling. The biggest long-term risk is that the editable renderer cannot reproduce the installed library.

## What was checked

The installed APK and local Studio.apk had the same SHA-256. The phone was locked during this audit. All image and timing evidence below comes from existing 8.3.0 runs. No fresh capture, thermal soak, or motion trial was performed.

- Scanned the four workspace trees, including the working copies, original Hyperion folder, backup, recovered Java and generated shaders. The filtered inventory contains 731 source, script, build and shader files including duplicates and test material. Excluded build products, toolchains and audit scratch files. Inspected the active capture code in detail. Other files were indexed and searched for native implementations and call sites.
- Compared 559 distinct source and shader blobs across the 120 commits reachable from 34 GitHub branch heads at audit time. Included 45 revisions of vulkan_raw_pipeline.cpp, 50 of CameraEngine.java and 23 of VulkanRenderer.java. The existing local clones are shallow, so a separate bare history snapshot was used. Unpublished files elsewhere and unreachable Git objects remain outside this result.
- Read the APK's ARM64 ELF dynamic symbols, recovered Java declarations, DEX method descriptors and embedded shader instructions. Checked saving against DEX because the recovered SaveTask.run body failed Java decompilation. Raw captures, executable files and the local source inventory stay outside Git.

### Binary provenance

[package.py](../package.py) pins Hyperion 7.0 by hash. It copies the original classes.dex to classes2.dex and the original native libraries unchanged. [build.ps1](../build.ps1) compiles Studio Java into the primary DEX. Packaging also changes selected profile assets. An unchanged renderer can therefore produce a changed image. Editing the C++ or GLSL under phase1-skeleton alone has no effect on this APK.

| Component | Finding |
|---|---|
| Hyperion base APK | SHA-256 801b80a74f98ded8ac080c40571ae8295d1379d9a2502a6cb05b0ec7d44c1c16 |
| libs24film_vulkan.so | 1,310,560 bytes, SHA-256 e920e84c59c1a1b7e47064e9c4f316bb7b6aab3c4bbaf02650ecf7f35e82e94b |
| Installed interface | All 80 VulkanRenderer exports matched recovered native method names. All 80 Java descriptors were checked against the packaged DEX. |
| Legacy C++ | 33 overlapping JNI names at best. No matching JNI definition found for the remaining 47 in the scanned C++ sources. |
| Legacy Java | 32 matching native declarations. The installed nativeStackAdd takes a float and a float array. The old native function takes just a float. The one-argument overload in the installed Java class is a wrapper. |
| Shaders | 15 embedded SPIR-V modules identified. Each has a 16 × 16 × 1 local size and no OpName records. No exact match to 33 distinct available compiled shader payloads. Different compiler options alone can change bytes. Float32 types do not establish the precision of every intermediate image. |

[All 80 methods](native/renderer.csv) · [Shader offsets and hashes](native/shaders.csv). The legacy columns refer to editable historical sources, excluding the two recovered declaration copies. JNI overlap measures interface availability, not the percentage of algorithms recovered. The library lacks a full symbol table and debug info. The shader fingerprints establish identity only. Exact internal pass order, reconstruction weights and motion rejection remain unverified.

## Film photo path

Line references below use the recovered Hyperion 7.0 Java under Film_camera/.build_cache/recovered/sources/com/s24film/camera. These files are available locally. The phase1-skeleton versions with the same names differ.

| Stage | Evidence and behavior |
|---|---|
| Sensor and outputs | CameraEngine 957–1000 and 3269–3283. Reads CFA and white level, takes the first advertised RAW_SENSOR size on the standard path, creates a RAW ImageReader with maxImages 4, and targets it plus a drained 1920 × 1080 YUV stream in a repeating Camera2 request. Four is the reader limit, not the HDR count or ring capacity. The tested capture was 4080 × 3060. Full-resolution 50 MP sensor readout remains unverified. |
| Frame handling | CameraEngine 3485–3554. acquireLatestImage can discard older frames. A session check rejects stale callbacks. The engine reads a HardwareBuffer, determines stride, supplies a timestamp, CFA, white level, white balance, orientation and camera index to nativeRenderRaw, then closes the handle. This proves RAW input. It does not establish a zero-copy implementation inside the library. |
| Metadata | CameraEngine 3036–3052, 3361–3410 and 3502–3526. Exposure lookup uses an exact timestamp, then nearest within 20 ms, then latest result. A separate callback averages per-channel noise coefficients and dynamic black levels for nativeSetCaptureState. White balance uses neutral-point or channel gains plus user adjustments. No public contract guarantees all these values describe the same buffer. |
| Exposure | CameraEngine 1019, 1292 and 1647 onward. Native mean and zone measurements feed the controller. Film ISO mode takes active box speed into account. [ExposureRecovery](../engine/ExposureRecovery.java) and [FilmExposure](../engine/FilmExposure.java) adjust the shared target from 25 zones and a highlight fraction, with hysteresis. Metering rules are shared but stock speed still affects exposure and noise. |
| Shutter | [FilmHdr](../engine/FilmHdr.java) intercepts the Glass and Hybrid shutter, checks exposure protection, settings, thermal state and sample freshness, then temporarily sets private stackMode and nightRestore. Other capture routes need independent testing. The original shutter and stack remain responsible for capture. |
| Fusion | CameraEngine 2216–2357 and 3605–3620. The first RAW frame anchors the stack. Later frames can receive an IMU homography and measured relative exposure. The programmed sequence is base, quarter, four times and base. The long frame may be constrained. Native stack finish runs before the master render. IMU compensation alone cannot establish correction of moving subjects. |
| Film and optics | MainActivity 1040 selects the native look. CameraEngine supplies exposure gain and push. MainActivity 4492 and 4691 supply depth and lab parameters. CameraEngine 3628–3662 renders a master plus optional gain map. DepthBokeh 306 and 422–424 can split the master around depth processing. Exact ordering of grain, optical simulation, demosaic and grading inside the native renderer is unknown. |
| Save | DngSaver.SaveTask invokes DngCreator.writeImage on rawImage when DNG saving is enabled. Treat this as a camera-frame DNG. There is no evidence that it serializes the fused GPU result. [StillWorker](../engine/StillWorker.java) modifies the rendered 8-bit RGBA master on the save queue via FilmTone or ShadowFinish before the original saver runs. DEX also confirms gain-map attachment. |
| Alternative path | [NeutralPhoto](../studio/NeutralPhoto.java) uses JPEG or YUV. [BalancedJpeg](../studio/BalancedJpeg.java) uses StillFusion and HighlightFusion on packed YUV. Its alignment tests do not certify the Vulkan Film stack. The editor's FilmResponse tests cover synthetic grade buffers, not all native camera looks under real light. |

## What to improve first

### 1. Measure actual capture latency and metadata accuracy

For the earlier six-stock HDR run, median shutter-to-roll was 3.25 s versus 1.13 s for single shots. Five complete accepted-to-merge timestamp pairs survived in the log, spanning 1.65–2.24 s with a median of 2.20 s. Six GPU stack log entries reported totals of 65.92–77.33 ms. These timings have different boundaries and overlap. The native figure excludes much of the wait and cannot describe the entire GPU workload.

CameraEngine.hdrStep gates the first sample on two callbacks. Each of three subsequent exposure transitions needs five consecutive resultMatches successes. That gives a minimum of 17 qualifying callbacks, plus exposure transitions, dropped frames and any mismatches. At 30 callbacks/s that alone spans about half a second. The 90-frame timeout also depends on the callback rate.

**First experiment.** Record a bounded in-memory sequence of request IDs, sensor timestamps, image timestamps, exact/nearest/latest result provenance, measured versus target exposure, stack phase, accepted frames, render start/end and save completion. Capture the original policy first. Check the duration of each wait and log the reason for every rejected frame. The latest resultIso and resultExposureNs drive HDR eligibility and relative weights even when another result was matched to the image. This is a credible correctness risk during exposure changes. It has not been demonstrated to cause a bad merge.

**Then test a new scheduler** on a separately built camera controller. Require exact frame metadata before accepting a short or long frame. Compare a tagged Camera2 burst or earlier acceptance after confirmed convergence against the existing policy. Retain a bounded single-frame fallback and verify restoration after interruption. Avoid blindly reducing the settle constant. Studio cannot currently replace the private hdrStep method by editing a recovered Java file.

### 2. Validate SDR, Ultra HDR and the finder together

All six saved 8.3.0 JPEGs contained MPF and HDR gain-map metadata. The saver receives a native gain map and Studio changes the base image without recalculating that map. This creates a possible mismatch on HDR displays. The previous desktop crop measurements examined the base image. [FinderMatch](../engine/FinderMatch.java) uses a preview overlay, so it cannot reproduce the full scene-dependent curve either.

Use one master and compare unmodified output, Studio SDR, and gain-map reconstruction at several display headrooms. Check neutral grays, hue, highlight transitions and lifted shadows. If the mismatch is visible, move the tone transformation ahead of gain-map generation or derive a new map from paired linear and SDR masters. Verify the preview against the same target. Avoid further JPEG curve changes until this test is complete.

### 3. Test noise and motion before designing a replacement

The current noise model is reduced to averaged coefficients. Test dark and flat-field sequences across ISO and lens, retain Bayer-plane statistics, and measure temporal variance separately from static detail. Use a texture chart, moving high-contrast edge, skin and foliage. Compare matched exposure and brightness with creative grain disabled where possible. The old cabinet measurement mixed grain, smoothing, texture and sensor noise. It cannot establish noise reduction alone.

### 4. Reuse the existing frame ring carefully

The installed interface already offers ring capacity, count, slot selection, timing and temporal reset. MainActivity 1390 and 2944 use ring controls and CameraEngine 3568 uses a slot for lightning. A selectable slot does not prove it is sharp, has the correct exposure or remains available for a later burst. Record real occupancy, memory pressure, slot age and metadata before adding another full-resolution buffer.

## Reuse and rebuild decisions

| Keep or change | Decision |
|---|---|
| Working Studio | Preserve the pinned binary, profiles, UI, thermal governor and existing test app as a comparison target. Keep the user’s existing edits in the sibling Film_camera checkout separate. |
| Editable today | Instrument the shutter and saver, expose diagnostics for metadata, add regression fixtures, improve fallback and user-control handling. Source is available for these. |
| Useful legacy code | Film_camera/phase1-skeleton contains gpu_merge.cpp, merge.comp, wave32 shaders and ring-priming code. Its older four-level tile alignment and Bayer-domain merge are prototype candidates. The installed library does not export nativeStackPrimeFromRing or nativeStackAddFromRing. The Magix skeleton, Phase2/3 and Phase5 copies, phase2_isp_pack and database headers are reference material. None is a verified source match. |
| Build separately | A small Camera2 RAW recorder with synchronized metadata and replay, then a render adapter that accepts known test frames. Keep the stock renderer as the reference. Validate CFA, stride, black/white levels, exposure, color and orientation before introducing temporal fusion. |
| Rebuild if source stays missing | To own RAW processing end to end, supply a buildable controller, Vulkan resource and frame lifecycle, fusion, demosaic/color, linear master and gain-map path. Implement only the still-photo subset behind a separate interface first. A whole-library replacement also needs depth, optics, thermal, Darkroom, video and lifecycle contracts or explicit routing back to the original engine. |
| Defer | A full native swap, more stock-specific tuning, new optical effects, and promises about 50 MP RAW, 16-bit intermediates or cross-device parity. |

## Verification and release gates

Run `python checks/native_audit.py` from Hyperion after building. It checks that the recovered DEX and native binary are unchanged, validates the 80 native descriptors using Android dexdump and verifies the 15 module byte ranges. The test is deliberately pinned to this audit. A future renderer change needs a fresh review. The check does not execute shaders.

Compare at least 30 captures per condition across fixed daylight, backlight, low light, handheld and moving subjects. Report median and p95 press-to-selected-frame, press-to-roll, fallback rate, incorrect metadata pairs, ghosting, chart detail, saturation by channel and memory. Require no stale frames, stuck exposure state or corrupted files in the tested set. Compare cold and warm runs at matched brightness. Advance only when repeatable latency gains survive the image-quality, user-controls and sustained thermal checks.
