# AI Collaboration & Engineering Handoff Document
**Project:** `Film_camera` (`com.s24film.camera`)  
**Target Hardware:** Samsung Galaxy S24+ (`SM-S926B`, Exynos 2400 / Xclipse 940 GPU, Android 16 / One UI 8.5)  
**Branch:** `integration/2026-10-29`  
**Last Updated:** November 13, 2026

---

## 1. Quick Start for Incoming AI Agents (Claude / ChatGPT / Codex)

If you are continuing this codebase in Claude, ChatGPT, or another agent:
1. **Working Directory & Build Script:** Always execute build and verification commands from repository root (`c:\Users\SDK\Downloads\Camera-App`) using:
   ```powershell
   powershell -ExecutionPolicy Bypass -File .\build_sprint1.ps1
   ```
2. **Device Deployment via ADB:**
   ```powershell
   adb -s RZCY2069HBL install -r phase1-skeleton\build\aligned.apk
   adb -s RZCY2069HBL shell am start -n com.s24film.camera/.MainActivity
   ```
3. **Hardware Architecture Constraints:**
   - GPU is **Samsung Xclipse 940 (AMD RDNA3)**: Wave32 compute shaders (`subgroupSize = 32`, `local_size_x = 8, local_size_y = 4, local_size_z = 1`).
   - PushConstants must not exceed 128 bytes.
   - Sensor CFA phase is strictly `0 = RGGB`.
   - Relighting is strictly computed in **scene-referred linear ACEScg photon space** before the 5-level halation pyramid and the 120-look sensitometric film curves.

---

## 2. Recent Version History & Completed Milestones

The repository has 5 structured commits on `integration/2026-10-29`:

```
* 980eb22 - Phase D: Non-Destructive Darkroom Volumetric Relighting & Depth Art Studio
* b9c0017 - Sprint 4 Phase C: Gyroflow 500 Hz World-Locked 3D Relighting
* c58fad9 - Sprint 4 Phase B: 3D Silver-Halide Particle Cloud Compute Shader (Wave32)
* 4a676cc - Phase A: Core Camera Stability & Sensor Fixes
* 964c677 - Volumetric Halide (Sprints 1-3): 2.5D Photochemical Relighting, Depth Art & Interactive Light Gizmo
* f3fb1be - (origin) Phone test checklist for the 29 Oct build; border chip labels match B6 styles
```

### Commit Breakdown:
1. **`964c677` — Volumetric Halide Sprints 1–3:**
   - `wave32_volumetric_relight.comp`: 3×3 Scharr surface normal reconstruction, inverted Fresnel rim silhouette term, 5 sensitometric Depth Art LUT gradients (`Amber`, `Cyan/Red`, `Aerochrome`, `Delta 3200`, `WKW 2046`), and linear ACEScg photon relighting before halation pyramid.
   - `vulkan_raw_pipeline.cpp`: Dispatches volumetric pass immediately before Stage 2 halation pyramid so virtual light photons bloom through optical blur.
   - `demosaic.comp`: Extended `u_coc_out` to `rgba32f` packing continuous disparity $[0, 1]$ and valid bit into channels B & A.
   - `ViewfinderHud.java`: Interactive 3D Light Gizmo with 1-finger $(X, Y)$ drag, 2-finger $Z$ scrub, tactile haptics.
   - `LightLoopExporter.java`: 3.0s 30fps MP4 Lissajous light orbit rendering via `MediaCodec` + `MediaMuxer`.
   - `docs/MOONSHOT_VOLUMETRIC_DARKROOM.md`: Complete 4-sprint specification and comparison to NULEN.

2. **`4a676cc` — Phase A: Core Camera Stability & Sensor Fixes:**
   - **Capture Orientation:** Fixed front camera angular inversion:
     $$\text{effectiveOrient} = (\text{camMatrixIdx} == 1) \ ? \ ((360 - \text{activeOrient}) \pmod{360}) : \text{activeOrient}$$
     Mirrored selfies in landscape are now upright.
   - **DNG Orientation:** Added `dngCreator.setOrientation(exifOrient)` in `DngSaver.java` for rear & front sensor alignment in Adobe Lightroom / Photoshop.
   - **EXIF Tag 0x0112:** Inserted `Orientation = 1 (Normal)` in JPEG IFD0 because pixel bitmap is physically rotated.
   - **Exposure Compensation:** Wired `userEvCompensation` into `meterDesiredIsoSeconds()` target raw mean ($\text{aeTargetRawMean} \cdot 2.0^{\text{EV}}$) and `updateAutoIso()`; updated `setUserEvCompensation()` to immediately dispatch an exposure re-evaluation on `cameraHandler` for real-time live viewfinder updates.
   - **Flash Over-Triggering:** Refined `lowLightNow()` to require `manualAeActive && aeConverged`, uses verified physical lens aperture, and reduced threshold to 6.0 lux (prevents indoor electric lighting triggers).
   - **Camera HAL Device Error 4:** Added `closeCameraSync(timeoutMs)` to cleanly close capture session and camera device before window surface teardown in `onPause()`; guarded `SessionStateCallback.onConfigured` against closed camera devices; added `isOpen()` query to prevent race conditions during cold resume.

3. **`c58fad9` — Sprint 4 Phase B: 3D Halide Particle Cloud (`wave32_halide_particles.comp`):**
   - Wave32 compute shader running analytical 3D Curl-Noise advection velocity field ($\vec{v} = \nabla \times \vec{\Psi}$) for incompressible, non-divergent particle motion across 2.5D disparity grid $\vec{P}(u, v, D(u, v))$.
   - Optical CoC dispersion and blooming as particles drift out of focus plane $Z_0$.
   - Bound to preset 6 (`Halide Particles`) in `MainActivity.java` and compiled into `mParticlePipeline`.

4. **`b9c0017` — Sprint 4 Phase C: Gyroflow 500 Hz World-Locked 3D Relighting:**
   - 500 Hz gyroscope angular velocity integrated into unit quaternion $\mathbf{q}(t)$ via Runge-Kutta numerical integration in `ImuTelemetry.java`.
   - Invariant 3D world space coordinate transformation:
     $$\vec{L}_{\text{world}} = \mathbf{R}_0^T \cdot \vec{L}_{\text{screen}}$$
     $$\vec{L}_{\text{screen}}(t) = \mathbf{R}(t) \cdot \vec{L}_{\text{world}}$$
   - Double-tap gesture on 3D Light Gizmo in `ViewfinderHud.java` toggles World-Lock with cyan `WORLD LOCKED (500Hz)` HUD badge and haptic feedback.

5. **`980eb22` — Phase D: Non-Destructive Darkroom Depth Studio:**
   - Added 2.5D Photochemical Depth Art and virtual 3D point light relighting to `DarkroomProcessor.java` and `EditorActivity.java`.
   - Supports 7 Volumetric Halide modes (`Amber`, `Cyan/Red`, `Aerochrome`, `Delta 3200`, `WKW 2046`, `3D Light`, `Particles`).
   - 1-finger touch dragging on photo preview dynamically repositions virtual 3D light $(X, Y)$ in real time.
   - Added 3 dedicated Volumetric tuning seekbars to Darkroom scroll panel.

---

## 3. UI Drop-In Integration Points (Awaiting Gemini Argon)

The user has provided Gemini Argon with the UI package and screenshots (`S24Film-App-UI-Package.zip`) for a full visual redesign. When the prompt or specs arrive from Argon, apply them directly to these decoupled files:
- **Layout & Themes:** `phase1-skeleton/src/main/res/layout/activity_main.xml`, `colors.xml`, `styles.xml`.
- **HUD Reticle & Overlays:** `phase1-skeleton/src/main/java/com/s24film/camera/ViewfinderHud.java`.
- **Event Bindings & Quick Bar:** `phase1-skeleton/src/main/java/com/s24film/camera/MainActivity.java`.
- **Underlying Vulkan 1.3 Engine:** Does **NOT** require any modifications for the UI redesign.
