# Queued HDR experiment

This build is **Magix RAW Lab** only. It leaves the com.s24film.studio APK, preferences and signing identity in place. Lab photos appear in the shared Magix gallery. The first comparison used a control lab APK whose original classes.dex, classes2.dex and Film Vulkan library were byte-identical to Studio 8.3.0. The new lab keeps the stock Vulkan renderer. Its secondary DEX is intentionally different.

## Controller

LabDex.java uses dexlib2 from the workspace's JADX 1.5.7 distribution. The pinned input passes native_audit.py before any lab changes. The build redirects two listeners in camera open, one image acquisition and two HDR exposure dispatches in the copied DEX. The YUV listener passes through. The RAW adapter is used by ordinary lab launches and by the profiler. The automated comparison exercised the instrumented shutter in rear Photo mode. Other modes, physical lenses, motion and interrupted captures still need trials.

Bracket.java queues short, short, long, long and reference requests in one Camera2 captureBurst after the native base sample. A spare sample is available at each non-base exposure. The original repeating request remains at base exposure. The controller preserves the existing flash, meter, RAW renderer, film response, IMU alignment and GPU merge. It restores the preview builder after constructing the burst.

The lab holds a bounded queue of image references on the camera handler and checks exact sensor timestamps against the result ring. It requires tagged short and long frames and checks ISO and shutter tolerances. Only then does it advance the recovered controller's settling counter, present the matched exposure during the synchronous callback and restore the current metadata. The return to base also accepts a matching repeating request. Intermediate frames are closed before rendering. This reduces uploads but the finder can hold its last frame while waiting for a matching exposure. A 1.5 s deadline, queue pressure or request failure switches back to repeating exposure scheduling. This path still relies on private state in the pinned version. The fallback has not been exhaustively fault-tested.

## Vulkan transfer status

On the S24+ the original renderer logged a rejected DMA-BUF import (-13), format 0x20, usage 0x20003 and an allocation of 24,969,600 bytes. It used cached staging and CPU copy. The direct path remains unresolved.

The optional native probe consumes one independent preview frame, uses the mapped sensor plane and requests Vulkan external buffer properties. It queries foreign mapped memory and generic DMA-BUF transfer and storage. If foreign import is supported and aligned, it attempts a bounded transfer of full pages, updates the remaining tail separately, waits for completion and verifies bytes. It never passes a RAW image off as a BLOB. The supplied phone reported 4096-byte alignment, zero pointer offset, 24,969,216 aligned bytes, 384 trailing bytes and **zero** external memory features for the foreign pointer route. Generic DMA-BUF transfer and storage reported flags 6. Those flags do not validate the camera allocation's format, layout, memory type or ownership. The probe exited before import. No successful zero-copy path is claimed. The probe is separate from production rendering.

The renderer saw a median 5 callbacks per HDR press versus 48.5 in control. This only counts callbacks forwarded during capture. Preview before and after capture still uses the original upload path. This metric is not a memory bandwidth or power measurement. See [Vulkan external memory requirements](https://docs.vulkan.org/spec/latest/chapters/memory.html) and [ImageReader output and usage combinations](https://developer.android.com/reference/android/media/ImageReader).

## Reproduction

Use the installation steps in README.md. Additional dependencies are the workspace Zig 0.13 compiler, the sibling JADX distribution and Vulkan-Headers v1.3.290. The build fetches the pinned Khronos headers to ignored local storage if absent. transport.ps1 creates link-time stubs for Android platform libraries. Only libtransport.so is packaged alongside the existing APK libraries. Run on the tested ARM64 target.

```powershell
./checks/rawlab/run.ps1 -Control -Run controlA -Modes single,hdr,hdr,hdr,hdr,hdr,hdr,single
./checks/rawlab/run.ps1 -Run fastA -Modes single,hdr,hdr,hdr,hdr,hdr,hdr,single
python checks/rawlab/compare.py local/rawlab/controlA local/rawlab/fastA local/rawlab/compareA
./checks/rawlab/run.ps1 -Probe -Run transportA -Modes single,hdr
```

Allow the phone to cool between sequences. Use the same scene and the crop coordinates in quality.py. Control bypasses the scheduler within the lab package. The first pre-change lab comparison used a separate archived control APK. Probe output contains stage, VkResult, alignment, pointer offset, aligned bytes, trailing bytes, foreign flags, memory mask, mismatch count, DMA transfer flags and DMA storage flags. Stage 9 indicates verified foreign import with a separately uploaded tail. Stage 10 indicates a verified staging copy.

## Fixed indoor S24+ comparison

Six HDR shots each, with one ordinary photo at each end. Rear 1×, Portra 400, base ISO 400 at 21.137 ms. Explicit HDR because the room did not trigger automatic backlight protection.

| Median metric | 8.3.0 control | Queued |
|---|---:|---:|
| Press to roll change | 3005 ms | 1784 ms |
| Press to final RAW callback | 2031 ms | 748 ms |
| Master rendering and readback log | 184 ms | 224 ms |
| Save worker | 722 ms | 732 ms |
| Last RAW versus saved metadata timestamp difference | 66.64 ms | 0 ms |
| Cabinet mean luma | 41.26 | 41.37 |
| Cabinet high-frequency variation | 0.57 | 0.58 |
| Fabric p95 minus p5 | 112.35 | 109.92 |
| Fabric high-frequency variation | 9.39 | 10.98 |
| Bright lettering p95 minus p5 | 12.80 | 13.30 |

All 24 merged frames per sequence agreed with the final ISO and exposure metadata. The new controller had exact results at consumption, whereas the original lab reconciled them later. The timing advantage was in acquisition. The render and save stages did not get faster. Fabric contrast decreased about 2.2% and fine variation rose about 17%. The latter can reflect grain, aliasing, motion or detail. SDR measurements do not prove equal quality on moving subjects or HDR displays. Battery readings were 33.3 to 35.3 °C for control and 34.3 to 35.9 °C for queued. These short sequences had different starting temperatures and durations. They do not establish a sustained thermal advantage.

## Repeatability and offline candidate

A second recorded run with four HDR shots per mode gave median shutter-to-roll times of 3149 and 1745 ms. Final RAW callbacks arrived at 2107 and 711 ms. Median renderer callbacks fell from 49.5 to 5. Battery readings went from 35.7 to 36.9 and 34.4 to 34.4 °C respectively. These readings include the single shots before and after HDR and are too short for a heat conclusion.

Run `python checks/rawlab/repeatability.py CONTROL_DIR QUEUED_DIR` on the same fixed scene. For each pair within each run, the script aligns cloth to the nearest pixel, compares horizontal luma differences, and estimates shared power by subtracting half the pairwise difference variance from average power. The flat cabinet check uses unregistered luma differences. Numbers below are median amplitudes on an 8-bit scale.

| Measurement | Control A | Queued A | Control B | Queued B |
|---|---:|---:|---:|---:|
| Cloth shared | 4.71 | 4.66 | 5.06 | 7.00 |
| Cloth varying | 8.66 | 7.92 | 7.16 | 6.91 |
| Cabinet varying | 1.00 | 1.03 | 0.99 | 1.04 |

A had 15 pairs per mode and B had 6. Pairs reuse photos. Motion below a pixel, grain, sharpening and compression all affect these estimates. They cannot isolate sensor noise or demonstrate recovered detail.

After these phone runs, the candidate added per-burst tags, timestamp ordering, a 120 ms missing-metadata budget, a separate camera-handler watchdog and explicit fallback logging. On a blocked handler the watchdog runs only after the handler resumes. The profiler allows up to three extra seconds for a fresh RAW before the shutter. This wait is outside the shutter metric. Build separately with `./checks/rawlab/build.ps1 -out build/rawlab-next`.

From Hyperion with JDK 17 or newer on PATH, run the following tests. Omit the folder argument to run only synthetic cases.

```powershell
javac --release 17 -d $env:TEMP checks/rawlab/FrameGate*.java
java -cp $env:TEMP studio.lab.FrameGateTest local/rawlab/fastA
```

17 synthetic checks passed. All 13 previously queued HDR traces passed, including 52 merged inputs. The longest first-to-last recorded callback span was 790 ms. Legacy traces lack tags and dropped images, so replay reconstructs tags and uses the recorded renderer callbacks. It cannot establish new speed, camera lifecycle correctness or driver behavior. Before promotion, test interrupted sessions, absent results, handheld motion and thermal soak on device.
