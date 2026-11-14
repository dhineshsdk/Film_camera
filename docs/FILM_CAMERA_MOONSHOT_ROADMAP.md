> Historical research and proposed roadmap, prepared 14 November 2026. For current implementation and the reproduced capture-storage regression, read [the current handoff](CURRENT_ENGINEERING_HANDOFF.md).

# Build a camera worth growing with

**The strongest vision is a photographic instrument that captures a dependable digital negative, develops it beautifully, and keeps light, focus, film and time editable.** Film_camera already owns enough of its RAW-to-image path to pursue this seriously. Its opportunity extends beyond more filters: it can make motion-aware photographs, convincing film-and-print renditions, nuanced portraits, resumable night-sky sessions and films whose color remains coherent from capture to final edit. A phone can combine observations and make creative workflows remarkably accessible; its optics, collected photons and recorded viewpoints still impose limits. The roadmap below pairs an ambitious product with an engineering route, fallbacks and evidence required to ship it. It proposes **70 distinct capabilities and eight flagship experiences**, organized around Photo, Pro Photo, Portrait, Astro, Video, Pro Video and both editors. The immediate priority is a measured foundation and one reusable scene/edit pipeline; that foundation makes the spectacular features attainable and keeps them useful after the first demonstration.

Prepared **14 November 2026**. Local source baseline: `7652504`, Galaxy S24+ SM-S926B, Exynos 2400/Xclipse 940, independent checkout at `C:/Users/SDK/Downloads/Camera-App/Film-Camera-Working`. This report synthesizes primary-source research and a read-only source audit. The earlier clean build and APK signature/alignment checks passed. **This research did not run new on-phone image-quality, thermal or endurance experiments.** “Present” below means observed in source unless hardware validation is explicitly stated. All proposed experiences, rankings and acceptance gates are our engineering synthesis.

## A better negative improves every photograph

### The current app is substantial, with important prototype boundaries

There is a real technical base here: Camera2 RAW acquisition, a drained companion stream, a RAW ring, exposure/focus/white-balance controls, burst/HDR/stack state machines, Vulkan reconstruction and rendering, film tables, optional DNG and Ultra HDR still export, HEVC recording, optional AAC and gyro logs. Reusing those systems is preferable to building a disconnected engine for each new mode. The central issue is establishing which combinations work correctly, consistently and sustainably on each physical lens. Android exposes capabilities per camera and stream combination; a sensor specification or Samsung's own camera feature is insufficient evidence of third-party access. ([Camera2 sessions and requests](https://developer.android.com/media/camera/camera2/capture-sessions-requests), [stream configuration map](https://developer.android.com/reference/android/hardware/camera2/params/StreamConfigurationMap))

| Area | What the source establishes | What remains to establish |
|---|---|---|
| Capture | RAW ring, GPU Bayer-cell burst merging, HDR/slow/trails paths and manual controls | Applied-setting accuracy, metadata pairing, motion quality, all-lens reliability and sustainable throughput |
| Film catalogue | **243 authored profiles**, consistently represented by native count, TSV and baked LUT | Per-profile quality, measured-film provenance and preview/export consistency |
| Portrait depth | CPU ONNX Depth Anything V2 Small at 392×518 plus MODNet matte | Live temporal depth, GPU/NPU delegation, reliable geometry and difficult-edge quality |
| Creative lighting | 2.5D relight/particle shaders dispatched in master-still processing | Correct full-frame coverage, stable animation, video integration and believable material response |
| Still editor | JPEG editing with a new saved copy | RAW redevelopment, capture-depth reuse, full graph replay and robust projects |
| Video | HEVC SDR/HLG options, AAC, gyro sidecar and thermal-stop handling | True scene-highlight-preserving HDR, resolved-detail validation and calibrated stabilization |
| Video editor | No complete timeline/editor implementation found | Entire project, timeline, playback, effects, audio and delivery workflow |
| Light Loop | Unconnected Java CPU prototype: 720×960, 30 fps, 90 frames, H.264 | A user workflow, shared GPU rendering, seam quality, HDR and measured export speed |

The catalogue correction matters: historical filenames still say “120,” but `kTotalMasterLooks` is 243, the native count returns it, the TSV has 243 entries and the binary header has 243 rows. These are authored profiles, including creative interpretations, rather than 243 independently measured matches to processed film. ([Catalogue count](../phase1-skeleton/src/main/cpp/Master120LooksDatabase.h#L35), [native count](../phase1-skeleton/src/main/cpp/vulkan_raw_pipeline.cpp#L3834), [catalogue asset](../phase1-skeleton/src/main/assets/looks_index.tsv))

Two video details deserve explicit correction. The current HLG conversion begins with an already rendered sRGB/BT.709 SDR frame; wrapping that result in HLG cannot restore previously clipped highlights. The encoder also samples a live target allocated at display-swapchain size and scales it to the encoder target. A 2160×2880 encoded raster therefore does not alone demonstrate equivalent captured/rendered detail; it is also a portrait format, not UHD 3840×2160. A dedicated scene-linear video branch and resolution tests are necessary. ([HLG shader](../phase1-skeleton/src/main/cpp/shaders/encode_hlg.comp#L1), [live target allocation](../phase1-skeleton/src/main/cpp/vulkan_raw_pipeline.cpp#L1978), [video settings](../phase1-skeleton/src/main/java/com/s24film/camera/VideoSettings.java#L9))

Static inspection also found correctness risks worth resolving before judging the new effects. The relight shader uses 8×4 local workgroups, while its dispatch uses `ceil(n/16)` on both axes; with direct global-pixel indexing, this nominally covers roughly half the width and a quarter of the height. Particle passes read neighboring pixels from an image they also write, creating order-dependent execution risk. These are **source-audit findings, not newly reproduced image defects**. Full-frame sentinel tests, non-divisible dimensions, read-only inputs/separate outputs and repeatability checks should resolve them. ([Relight workgroup](../phase1-skeleton/src/main/cpp/shaders/wave32_volumetric_relight.comp#L6), [dispatch](../phase1-skeleton/src/main/cpp/vulkan_raw_pipeline.cpp#L3239), [particle reads/writes](../phase1-skeleton/src/main/cpp/shaders/wave32_halide_particles.comp#L103))

The older handoff's universal 1/15-second shutter warning is stale: current source attributes earlier stalls to undrained companion buffers. Slower exposures still require verified ranges and session tests. Likewise, gyro-relative orientation is not metric room tracking, an ACEScg variable name is not ACES conformance, and importing a HardwareBuffer does not make every operation zero-copy—the current RAW path includes CPU locking and a ring-buffer copy. These distinctions prevent architectural decisions built on fictional capabilities. ([Exposure history](../phase1-skeleton/src/main/java/com/s24film/camera/CameraEngine.java#L967), [RAW copy](../phase1-skeleton/src/main/cpp/vulkan_raw_pipeline.cpp#L2504), [Khronos external-buffer specification](https://docs.vulkan.org/refpages/latest/refpages/source/VK_ANDROID_external_memory_android_hardware_buffer.html))

### What DSLR and mirrorless processing teaches us

A camera begins with photons collected through a lens, filtered into sensor color channels and converted into noisy electronic measurements. Exposure, focus, optics, sensor area, readout and motion decide which information exists. Digital development then estimates a useful image from those measurements. Film simulation is downstream of that evidence: an attractive shoulder can compress recorded highlights gracefully, but cannot reveal the texture of a sign whose relevant channels saturated at capture.

The durable lesson from professional cameras is predictable acquisition and a developable source. ISO, exposure index, middle-gray placement, sensor clipping and display brightness are related controls with distinct meanings. ARRI documents exposure-index placement separately from sensor dynamic range; choosing a LogC-looking curve does not grant a phone an ARRI sensor's noise floor, highlight capacity or archival format. Nikon's RAW development workflow similarly demonstrates the value of retaining exposure, white balance and rendering choices after capture. ([ARRI dynamic-range paper](https://www.arri.com/resource/blob/295460/e10ff8a5b3abf26c33f8754379b57442/2022-09-28-arri-dynamic-range-whitepaper-data.pdf), [ARRI LogC4 specification](https://www.arri.com/resource/blob/278790/f3318e8c9c65617d8c5ca3f8b3e32051/2023-05-arri-logc4-specification-data.pdf), [Nikon NX Studio](https://www.nikonusa.com/content/nx-studio))

Our proposed processing contract follows that separation. Preserve the original RAW and matching capture metadata. Correct black level, defects, shading and noise assumptions without double-applying HAL corrections. Align and merge reliable observations with saturation, motion and occlusion confidence. Reconstruct color into an explicit scene-linear working space. Apply suitable lens, depth and light operations, then film/development/print rendering and an intentional SDR or HDR output transform. The exact position of denoising, grain and optical effects depends on the chosen physical approximation; the contract should specify it rather than imply one universal ISP ordering.

```mermaid
flowchart LR
    A[RAW frames and applied metadata] --> B[Calibrate and reconstruct]
    B --> C[Scene linear master]
    A --> D[Motion depth matte confidence]
    C --> E[Light lens film print graph]
    D --> E
    E --> F[SDR HDR or print view]
    F --> G[Photo or video delivery]
    A --> H[Reusable project and originals]
    D --> H
    E --> H
    H --> E
```

Phones gain power by combining observations. HDR+ established RAW-burst alignment and merging before final rendering; later bracketing mixed short references and longer contributors for a better noise/motion balance. Night Sight chooses exposure strategy with camera and subject motion in mind. Multi-frame super-resolution reconstructs from shifted samples, which differs fundamentally from enlarging an already developed image. Those papers establish useful methods; their published timings belong to their own implementations and hardware. ([HDR+](https://research.google/pubs/burst-photography-for-high-dynamic-range-and-low-light-imaging-on-mobile-cameras/), [HDR+ bracketing](https://research.google/blog/hdr-with-bracketing-on-pixel-phones/), [very-low-light photography](https://research.google/pubs/handheld-mobile-photography-in-very-low-light/), [handheld multi-frame super-resolution](https://research.google/pubs/handheld-multi-frame-super-resolution/))

This suggests a **capture policy that optimizes a photograph**, rather than a mode that always collects more frames. Estimate light, clipping, subject/camera motion, focus confidence, temperature and acceptable waiting time. Choose shutter, gain, reference moment, frame count, exposure pattern and merge strength together. A child jumping needs a sharp reference; a stationary shopfront can contribute longer low-noise observations; a nightscape can spend minutes. Regions that fail alignment should fall back to the reference and accept some noise. In a simple independent-frame model, splitting a fixed exposure into more reads adds read-noise contributions; stacking is therefore a tradeoff, not free signal.

The physical boundaries should shape the product constructively. A fixed phone aperture cannot become a real adjustable iris; synthetic blur does not collect the optical information of a larger entrance pupil. A gyro measures rotation, not a trustworthy translational baseline or absolute scene scale. A single RGB observation does not uniquely determine its spectrum, reflectance, unseen surfaces or original illumination. A rolling-shutter sensor remains line-read even after software compensation. We can improve selected results spectacularly by collecting and processing better evidence, while preserving those distinctions. ([Sony global-shutter engineering](https://www.sony.com/en/SonyInfo/technology/stories/entries/9M3_global-shutter/), [spectral reconstruction research](https://rgl.epfl.ch/publications/Jakob2019Spectral))

### Eight experiences that could make the app memorable

**1. Capture once, develop for years.** Imagine photographing a rainy market and returning months later to render it as a restrained warm print, dense color negative or crisp monochrome study. Store a digital negative, actual exposure, calibration identity, optional depth and a compact recipe. Let a travel roll share one film/print treatment while keeping per-frame corrections. The strategic leap is that each photograph remains a project capable of benefiting from future rendering improvements. A compact JPEG-only option remains valid, with a clear statement that it keeps less development latitude. This is buildable architecture on the existing RAW and spectral foundations.

**2. Choose how the moment moves.** A simple control offers Freeze, Natural or Flow. Freeze prioritizes the sharp expression and short exposure; Natural preserves the scene's motion character; Flow combines a crisp reference subject with water, traffic or rain accumulated over real frames. Underneath, one policy drives exposure and merging. A temporal contact sheet lets the photographer choose an earlier blink-free moment rather than accepting an opaque automatic substitution. Flow is a disclosed temporal composite, with conservative masks and a single-frame fallback. This is a compelling bridge from everyday Photo to advanced motion art.

**3. A pocket print laboratory.** Film, development, paper and scan become independent creative choices. The same portrait can glow on a warm paper interpretation or become a cool, deep-black gallery print without unrelated sliders fighting each other. Exposure-dependent color, measured neutral ramps, format-aware grain and highlight-responsive halation give it coherence. Every recipe has a passport identifying measured calibration, datasheet modeling or artist authorship. The first release needs a small excellent reference set, then the wider 243-profile catalogue can gain quality evidence gradually. The existing spectral implementation gives this idea unusually strong anchors.

**4. Portrait light that protects a person.** Drag a broad window light across a face while freckles, hair and expression remain intact. Begin with restrained low-frequency fill applied to original detail, constrained by matte, estimated normals and uncertainty. Add editable focus and layered bokeh, with manual repair for glasses or loose hair. A later guided multi-view/flash-pair capture can collect more evidence for stronger lighting edits. Large new shadows, new reflections and unseen backgrounds remain research or explicitly generative operations. The beautiful default is believable light and identity preservation, with dramatic art available deliberately.

**5. A night sky that grows before your eyes.** On a tripod, watch an actual calibrated sky stack improve, inspect rejected frames and stop when satisfied. The project retains source subframes and checkpoints, so a notification or interruption does not erase the session. Develop stars naturally, create a separate star-trail interpretation or keep an observed meteor candidate. A mountain-and-sky composite stores two alignment systems and an editable horizon. This delivers a satisfying observing experience as well as an image. The first implementation should prove a main-lens sky-only stack before expanding to tracking or difficult foregrounds.

**6. A film camera for genuine HDR cinema.** A short film through a sunset room preserves window detail, skin and specular reflections in a scene-linear path, with an attractive viewing film and an intentional SDR companion. Focus racks, exposure scopes, audio and calibrated stabilization make the result repeatable. The editor can redevelop the take because the grading source and viewing look are distinct. The phone's measured sensor latitude and encoder support set the limits; an HDR tag cannot create them. This is major engineering with a clear path and a more meaningful payoff than a nominally larger output file.

**7. Light Loops and moving photographs.** A still portrait becomes a restrained three-second studio-light orbit; a rainy scene keeps its subject still while captured water moves. Both use immutable inputs, periodic animation and the same film graph as photographs. Start with reliable offline SDR export, a seam inspector and actual measured latency. Later add HDR, richer particles or higher frame rates when profiling supports them. The present LightLoop class is a prototype to connect and replace incrementally. These effects can be ambitious without being forced into the live viewfinder before the hardware is ready.

**8. One project, several finished works.** Record a scene once, edit a wide short film, derive a manually adjustable vertical composition and select a matching still contact sheet. Shared color, source timing, gyro data, masks and recipe versions travel through the project. A photo and a clip from the same session should feel as though they came from the same photographic instrument. This requires both editors, caches, proxies and consistent export, but creates a durable advantage: users spend their effort expressing intent rather than repairing differences between modes.

## Seventy capabilities serve eight coherent workflows

The tables below are a **proposed product map**, not a claim of implementation. **Build** means established methods with reusable app foundations; it still requires engineering and testing. **Advanced** means substantial integration or calibration. **Research** means a central quality, model or runtime risk must be demonstrated. Each row is a distinct capability; related controls are grouped to avoid counting every button as innovation. The camera surface can remain Photo, Portrait, Video and Astro, with context-specific Pro controls; the library opens Photo Studio or Video Studio. Action, macro, panorama and creative recipes need not all become permanent top-level modes.

### Photo and Pro Photo should capture the intended moment

The RAW ring and existing capture state machines are reusable foundations. Current GPU merge aligns luma-pyramid tiles and accumulates Bayer cells; it does not yet prove joint subpixel reconstruction. Learned kernel prediction and burst super-resolution are valid research comparators, with separate model, data, license and runtime evaluations. ([Current merge interface](../phase1-skeleton/src/main/cpp/gpu_merge.h#L1), [kernel-prediction burst denoising](https://research.google/pubs/burst-denoising-with-kernel-prediction-networks/), [Deep Burst SR official implementation](https://github.com/goutamgmb/deep-burst-sr))

| # | Capability and visible benefit | Mechanism, dependency and fallback | Maturity |
|---|---|---|---|
| 1 | **Intent-aware Photo:** the app responds differently to a running pet and a still building | Motion/noise/clipping policy drives shutter, gain and burst; uncertain motion favors a sharp reference | Build |
| 2 | **Decisive-moment contact sheet:** choose the expression around the shutter press | Score ring frames for blur/focus while preserving time and user choice; cap history by memory/heat | Build |
| 3 | **Motion-safe HDR:** windows and signs survive without duplicate faces | Normalize short/long contributors, track saturation/occlusion; reject unreliable tiles to reference | Advanced |
| 4 | **Night with atmosphere:** clean color while midnight still looks dark | Motion-limited capture, calibrated low-light WB and restrained chroma; retain dark uncertain shadows | Advanced |
| 5 | **Reconstructed detail:** real gains in architecture and tele texture | Subpixel RAW reconstruction with confidence and anti-aliasing; revert to ordinary resolution for moving/repeating texture | Research |
| 6 | **Truthful Pro Photo:** independent ISO/shutter/focus/WB/EV and metering locks | Show applied values, bracket policy and RAW retention; disable unsupported controls rather than simulating an iris | Build |
| 7 | **Verified brackets:** dependable exposure and focus sequences | Match each image to actual applied metadata, journal completion; preserve partial stacks on cancellation | Build |
| 8 | **Close-up focus stacks:** products and flowers sharp across depth | Controlled focus sweep, scale/breathing alignment and confidence merge; tripod first, single-frame fallback for movement | Advanced |
| 9 | **Panorama master:** printable landscapes with coherent film color | Locked development, calibrated distortion and seam confidence; reveal parallax/moving-subject limits | Advanced |
| 10 | **Lighting-aware anti-banding:** fewer LED/indoor stripes | Detect row/time flicker and choose safe exposure where possible; manual shutter/frequency override for difficult PWM | Advanced |
| 11 | **A consistent lens family:** stable skin and exposure across wide/UW/tele | Cross-lens color/noise calibration and measured low-light quality advice; avoid unsupported multi-camera blending | Build |
| 12 | **Tripod detail and exposure rehearsal:** predict tradeoffs, then spend time usefully | Stability detection, verified long exposures and bounded blur/noise preview; label prediction uncertainty, test OIS policy | Advanced |

The professional experience should expose enough information to make decisions without making the user run the ISP. Show focus confidence, RAW clipping and an estimated motion consequence when relevant. A measured per-lens quality advisor can explain why a darker tele view will be noisier, then respect the photographer's choice. A close-focus assistant should report practical working distance rather than promise an unavailable optical macro ratio. Nikon's focus-shift workflow supplies a useful precedent for deliberate capture sequences, but each phone lens still needs controllable focus and calibration. ([Nikon focus shift](https://onlinemanual.nikonimglib.com/zf/en/psm_focus_shift_shooting_149.html))

### Film and Photo Studio should preserve the negative and improve with use

Convincing film rendering needs more than a lookup curve. Kodak and Fujifilm publish characteristic and image-structure data under specified conditions, and Kodak documents print film separately from camera negative. The final appearance also depends on exposure, processing, paper/scan and output. Our model can be coherent and beautiful while declaring unknown dye spectra or material parameters. RGB-to-spectrum reconstruction selects a plausible spectral representation; it cannot uniquely recover the actual illumination and surface spectra, especially under narrowband LEDs. ([PORTRA 400 technical sheet](https://kodakprofessional.com/sites/default/files/wysiwyg/pro/resources/e4050_portra_400.pdf), [Velvia 50 bulletin](https://asset.fujifilm.com/www/in/files/2020-07/fcc8016d9ffc8503faacbc39c9b827c4/films_velvia-50_datasheet_01.pdf), [Kodak 2383/3383](https://www.kodak.com/content/products-brochures/motion-picture/KODAK-VISION-Color-Print-Film-2383-3383-technical-information.pdf))

| # | Capability and visible benefit | Mechanism, dependency and fallback | Maturity |
|---|---|---|---|
| 13 | **Reusable digital negative:** revisit capture quality and development later | Immutable RAW or declared linear master plus metadata/recipe; explicit full/compact retention tiers | Build |
| 14 | **Roll redevelopment:** one coherent mood across a trip or story | Shared recipe with local corrections and pinned versions; preserve old render when profiles migrate | Build |
| 15 | **Neutral/creative twins:** understand the look without a second exposure | Two views of one graph, generated on demand; avoid unnecessary duplicate raster storage | Build |
| 16 | **Independent film/development/print/scan:** meaningful photographic choices | Extend spectral/print machinery with defined stage order; begin with a small validated combination set | Advanced |
| 17 | **Film passports:** choose by behavior and evidence | Reference brackets, skin/neutral ramps, print-size texture and provenance tier; authored profiles remain labeled | Build |
| 18 | **Exposure-conditioned development:** pastel, dense or pushed interpretations | Separate captured exposure, virtual exposure and development; preserve monotonic neutral response where intended | Advanced |
| 19 | **Highlight-responsive halation:** luminous neon with clean blacks | Scene-linear emission/saturation masks, optical scale and bounded energy; reduce effect on weak evidence | Advanced |
| 20 | **Format-aware grain:** texture consistent in preview, export and print | Continuous coordinates, exposure dependence and deterministic seed; fast preview with measured final approximation | Advanced |
| 21 | **Bespoke monochrome:** filtration, silver density and paper grade | Calibrated RGB approximation with separate tonal controls; infrared appearance labeled artistic without IR evidence | Build |
| 22 | **Selective darkroom:** curves, local exposure/color and texture-preserving corrections | Reversible source-coordinate masks and perceptual/linear node contracts; reset any uncertain automatic selection | Advanced |
| 23 | **Proof wall:** compare SDR, HDR, actual-size texture and print intent | One master with explicit output transforms and clipping/gamut aids; preserve intentional SDR fallback | Advanced |
| 24 | **Recipe contact sheets and references:** discover coherent alternatives quickly | Matched-exposure alternatives; optional reference-inspired palette/texture fitting, never inferred chemistry certainty | Build / Research |
| 25 | **Portable edits and history:** save, reopen, undo and hand off confidently | Versioned graph, source hashes, sidecars and atomic saves; missing assets open recoverably | Build |
| 26 | **A visual learning view:** learn exposure, film and lighting through comparison | Show bounded before/after examples and useful tool explanations; keep the default capture surface quiet | Build |

Grain should belong to virtual film area and final enlargement, rather than becoming an identical screen-space noise overlay at every resolution. Continuous-domain grain research provides one model; production approximations and reference-code licensing require evaluation. Halation should respond to bright light and material assumptions, instead of painting every white edge red. CineStill's explanation of internal reflection and anti-halation backing gives a useful physical distinction between halation and generic bloom. ([Continuous film-grain model](https://www.ipol.im/pub/art/2017/192/), [CineStill FAQ](https://cinestillfilm.com/pages/frequently-asked-questions))

Color management is the connective tissue. Scene reconstruction, creative look and output rendering should be distinct, with precision and gamut behavior specified. ACES 2 offers relevant rendering and gamut-management principles, but the app should claim conformance only after implementing and testing the applicable transforms. An HDR preview also needs an intentional SDR interpretation, because an image will travel through messaging, browsers, print and different displays. ([ACES 2 overview](https://docs.acescentral.com/background/about-aces-2/), [ACES gamut handling](https://docs.acescentral.com/system-components/output-transforms/technical-details/gamut-compression/))

### Portrait and the creative studio should combine fidelity with expressive depth

Depth and matting provide complementary signals. Relative monocular disparity orders surfaces; a matte models partial subject coverage. Neither is complete scene geometry. Google's synthetic-depth-of-field research used segmentation plus dual-pixel evidence that a third-party phone app cannot assume it receives. Dr.Bokeh identifies occlusion and color bleeding as rendering problems requiring richer treatment. Our portrait mode should use uncertainty to moderate blur, rather than hiding poor edges behind more smoothing. ([Synthetic mobile depth of field](https://arxiv.org/abs/1806.04171), [Dr.Bokeh](https://arxiv.org/html/2308.08843v1))

| # | Capability and visible benefit | Mechanism, dependency and fallback | Maturity |
|---|---|---|---|
| 27 | **Natural portrait edges:** hair, veils and glasses remain believable | Layered depth/matte/occlusion blur with confidence; weaker blur or manual repair in uncertain regions | Advanced |
| 28 | **Editable focus and aperture:** adjust emphasis after capture | Retain full RGB, disparity, matte and confidence; restrict blur when hidden background is unknown | Advanced |
| 29 | **Measured lens character:** restrained bokeh shape and field variation | Calibrated point-spread approximations plus near/far layers; crop/blur limits preserve facial detail | Research |
| 30 | **Detail-preserving portrait light:** soft fill with stable identity | Low-frequency lighting field applied to original detail; constrain direction/strength when geometry is weak | Advanced / Research |
| 31 | **Guided pocket light stage:** stronger light edits from richer capture | Still-subject arc or supported flash/no-flash pairs; fuse evidence, fall back on motion/illumination change | Research |
| 32 | **Depth print studio:** amber relief, cyan/crimson silhouettes, contour art | Real retained disparity plus independent depth curves/palettes; artistic output, no thermal/IR measurement claim | Advanced |
| 33 | **Light calligraphy:** paint editable luminous paths around a subject | Depth-aware strokes before film/bloom with local occlusion repair; restrict to believable 2.5D visibility | Research |
| 34 | **Captured motion layers:** sharp people with flowing rain or traffic | Aligned recorded history, temporal masks and anchor frame; disclose composite, retain ordinary still | Research |
| 35 | **Stable silver-dust animation:** a silhouette dissolves into light | Separate particle state/read-only source, real animation clock and lens-aware compositing; offline first | Research |
| 36 | **Quiet skin and mixed-light controls:** preserve texture and distinct complexions | Bounded local color/luminance adjustments, no default reshaping; conservative chroma when illumination is unsupported | Advanced |
| 37 | **Depth, matte and light repair:** fix a strand or transparent edge once | Editable source-coordinate layers and confidence brush; corrections replay through crop, blur and relighting | Build |
| 38 | **Seamless Light Loops:** export a repeatable studio-light orbit | Shared GPU graph, immutable image/depth, periodic motion/grain and seam preview; measured SDR export first | Advanced |

Portrait Light research offers a useful practical direction: predict a smooth light adjustment while preserving high-frequency photographic detail. Stronger relighting systems such as Lite2Relight explore learned representations and light-stage data; their papers do not establish available production weights or phone speed. Our first target should be gentle fill and plausible light direction. Material-aware reflections, large illumination changes and physically consistent hidden shadows belong behind separate research gates. ([Google Portrait Light](https://www.research.google/blog/portrait-light-enhancing-portrait-lighting-with-machine-learning/), [Lite2Relight](https://arxiv.org/abs/2407.10487))

The existing still editor estimates depth from brightness and vertical position, and saves a developed JPEG copy. It must be replaced or extended to reuse actual capture depth and the native film graph. Otherwise the same portrait can acquire incompatible geometry and color when moved from camera to editor. Preserve a neutral original and make the creative studio explicit: simulated light, time composites and particles are deliberate artistic operations, not new measurements of the scene. ([Current pseudo-depth](../phase1-skeleton/src/main/java/com/s24film/camera/DarkroomProcessor.java#L103), [current editor save](../phase1-skeleton/src/main/java/com/s24film/camera/EditorActivity.java#L303))

### Astro should behave like a recoverable observing session

Astro deserves its own workflow because acquisition time, calibration and interruption handling differ from an ordinary photograph. Google's Night Sight Astro work demonstrates stationary multi-frame acquisition, hot-pixel/outlier treatment and dim-scene composition support. Its historical Pixel exposure durations are evidence for the approach, not settings we can promise on the S24+. Siril's calibration and registration documentation provides a useful discipline: match calibration conditions, detect stars and choose a justified transform before stacking. ([Night Sight astrophotography](https://research.google/blog/astrophotography-with-night-sight-on-pixel-phones/), [Siril calibration](https://siril.readthedocs.io/en/stable/preprocessing/calibration.html), [Siril registration](https://siril.readthedocs.io/en/stable/preprocessing/registration.html))

| # | Capability and visible benefit | Mechanism, dependency and fallback | Maturity |
|---|---|---|---|
| 39 | **Night-sky planning:** compose around target altitude, Moon and twilight | Tested ephemeris calculations with location/time; weather/light-pollution estimates separately dated, offline behavior clear | Advanced |
| 40 | **Adaptive subexposures:** cleaner stars without arbitrary trail rules | Probe applied shutter, star shape/background/clipping and motion; choose actual lens/session-supported settings | Advanced |
| 41 | **Hot-pixel and dark calibration:** cleaner faint-signal data | Per-lens defect maps and optional matched darks; reject mismatched calibration rather than adding noise | Advanced |
| 42 | **Resumable live sky stack:** watch useful integration accumulate | Journal subframes, score quality, register stars and checkpoint; stop/save and recover from interruption | Advanced |
| 43 | **Separate sky and foreground:** stable mountains with pinpoint stars | Independent registration, retained layers and editable horizon; disclose nightscape composite | Research |
| 44 | **Star trails from the same session:** choose still stars or luminous arcs | Maximum-light/gap-aware rendering of captured subframes; preserve source sequence and time span | Build / Advanced |
| 45 | **Meteor and transient keeper:** retain events robust averages remove | Event candidates alongside clean stack, user review and source frames; uncertainty remains visible | Research |
| 46 | **Astro timelapse:** a real record of the session | Consistent development and timestamps, optional flicker reduction; thermal pauses and missing frames remain inspectable | Advanced |
| 47 | **Tracked and lucky-frame workflows:** useful support for external optics | Separate motion models and sharp-frame selection; capability/scale limits, no fabricated planetary detail | Research |
| 48 | **Sky development and diagnostics:** star color, restrained gradients and trustworthy detail | Scene-linear background handling, star-shape/SNR/coverage review; avoid deleting faint stars or diffuse structure | Advanced |

The initial session should use a stationary main camera, conservative verified exposure and a sky-only output. Save each subframe durably with applied gain/shutter, lens identity, time and available thermal proxy. Score star width/elongation, cloud/background variation and overlap. Register star correspondences with distortion awareness, retaining residuals and coverage. A free warp that improves a thumbnail while altering stellar geometry is unacceptable for the faithful output. A tracker changes which objects move; it must be a separate capture assumption, not inferred merely from a stable phone.

Dark subtraction addresses reproducible pattern/thermal components under matched conditions, not random noise generally. Unmatched darks can damage the result; flats can double-apply existing lens shading. Sensor temperature may be unavailable, so a device temperature value must be labeled a proxy. Calibration assets and recipes should remain available for reprocessing. ([RawTherapee dark-frame documentation](https://rawpedia.pixls.us/dark-frame/))

Sky and landscape occupy different alignment systems. Sky registration smears the land; foreground registration can trail stars. A premium nightscape project therefore contains a sky stack, foreground stack/reference and horizon confidence, rather than concealing the blend in a single opaque operation. Leaves, wires and bright halos need repair tools or a weaker composite. Keep meteor candidates separately because a robust clean average can suppress real transient light along with outliers. An overlay may identify constellations in the guide; the final faithful photograph derives its stars from recorded frames.

On-device ephemerides can help with positions and observing coordinates; they cannot predict a clear sky or guarantee visible detail. Astropy illustrates the separation between astronomical position calculations and location/time-dependent altitude/azimuth. Phone filters, optics, heat, sky brightness and image scale constrain nebulae and planets. Tracked deep-sky work can remain an advanced research direction, with external optics and long integration where appropriate. ([Astropy ephemerides](https://docs.astropy.org/en/stable/coordinates/solarsystem.html), [AltAz coordinates](https://docs.astropy.org/en/stable/api/astropy.coordinates.AltAz.html))

### Video and Pro Video should be reliable filmmaking tools

The controls that matter are predictable exposure/focus, useful monitoring, sound, timing and uninterrupted recording. Blackmagic's official camera specifications offer a workflow benchmark for shutter angle, guides, focus/exposure aids, audio and clip organization, subject to platform/device distinctions. Our controls should be derived from this phone's actual capabilities. RAW clipping warnings should be distinguished from a film viewing look's black/white choices, and false-color thresholds need our own calibration rather than another manufacturer's scale. ([Blackmagic Camera specifications](https://www.blackmagicdesign.com/products/blackmagiccamera/techspecs), [ARRI false-color specification](https://www.arri.com/resource/blob/390448/871b733469a2f2c2099ca51b1516bcd1/arri-logc-false-color-specification-data.pdf))

| # | Capability and visible benefit | Mechanism, dependency and fallback | Maturity |
|---|---|---|---|
| 49 | **Pro Video cockpit:** deliberate shutter angle, rate, WB, EI/ISO and locks | Separate monitoring from capture, display applied settings; expose only validated format combinations | Build |
| 50 | **Exposure/color scopes:** know why an image clips or changes | RAW-channel clipping, waveform, parade, vectorscope and calibrated zones; distinguish source and viewed rendering | Advanced |
| 51 | **True HDR film cinema:** preserve captured highlight differences | Dedicated scene-linear video target/output transform and validated Main10/HLG; deliberate SDR fallback | Advanced |
| 52 | **Clean grading source with viewing look:** change development later | Pre-look master plus recipe/proxy; create proxy offline if concurrent encoders exceed budget | Advanced |
| 53 | **Calibrated stabilization:** smooth motion with visible crop cost | Camera/gyro time alignment, lens/readout calibration and tested OIS/EIS policy; conservative fallback | Advanced |
| 54 | **Focus choreography:** repeat a near-to-far transition | A/B/C focus marks, easing and calibrated breathing correction; manual diopter rack where AF metadata is weak | Advanced |
| 55 | **Motion character:** crisp, natural or stylized movement by intent | Actual shutter policy, optional offline blur/step-print; disclose synthetic motion and protect occlusions | Advanced / Research |
| 56 | **Temporal portrait and rotational light:** stable bokeh/light through motion | Temporally coherent depth/matte and tracking; offline first, reduced effect when confidence drops | Research |
| 57 | **First-class sound:** levels and route changes understood before a take | Meters, timestamp mapping, source/monitoring controls where supported; visible silent/missing-route state | Build / Advanced |
| 58 | **Explicit prerecord:** save an unexpected laugh or event | Bounded armed encoded ring with visible camera/mic state; cap memory, energy and retention | Advanced |
| 59 | **Night cinema with restraint:** quieter shadows without trails or wax | Calibrated temporal denoise and motion confidence; lightweight preview, optional offline final pass | Research |
| 60 | **Take journal and sustained mode:** dependable long-form work | Reel/take marks, metadata and measured thermal profiles; reduce optional preview before recording constraints | Advanced |

Gyro stabilization needs camera/IMU timing, lens calibration, readout information and crop policy. Correcting angular movement cannot reliably remove blur already integrated during exposure, and rolling-shutter compensation depends on valid timing. Sony's breathing-compensation workflow likewise illustrates that focus correction depends on lens information and costs field of view. We should show these tradeoffs in preview and retain gyro/calibration data for later improvement. ([Gyroflow stabilization](https://raw.githubusercontent.com/gyroflow/docs.gyroflow.xyz/main/getting-started/basic-usage/stabilization.md), [Gyroflow filming limits](https://raw.githubusercontent.com/gyroflow/docs.gyroflow.xyz/main/getting-started/common-filming-tips-and-issues.md), [Sony breathing compensation](https://helpguide.sony.net/di-app/cp/v1/en/Content/Lens_breathing.htm))

OIS-only, EIS-only, combined and off states need per-mode tests; Android explicitly warns of undesirable interactions. Actual audio timestamps also matter: buffer arrival is not a reliable substitute for capture time. The current audio/cosmic-effect helpers start unconditionally on resume; make them dependencies of selected effects or recording, with clear permission and activity behavior. Simulated cosmic events belong in an artistic effect, not a sensor-detection claim. ([Android stabilization control](https://developer.android.com/reference/android/hardware/camera2/CaptureRequest#CONTROL_VIDEO_STABILIZATION_MODE), [AudioRecord timestamps](https://developer.android.com/reference/android/media/AudioRecord#getTimestamp(android.media.AudioTimestamp,int)), [current lifecycle](../phase1-skeleton/src/main/java/com/s24film/camera/MainActivity.java#L1828))

### Video Studio should finish a film without destroying its source

Android Media3 supplies composition, playback, effects and export building blocks, not a finished professional editor product. We still need a project database, timeline interface, render integration, undo history, caches, source management and tested color/timing contracts. HDR processing support is conditional on formats, effects and device capabilities; every required path must be verified in a pinned library version. ([Media3 multi-asset editing](https://developer.android.com/media/media3/transformer/multi-asset), [HDR and supported formats](https://developer.android.com/media/media3/transformer/supported-formats))

| # | Capability and visible benefit | Mechanism, dependency and fallback | Maturity |
|---|---|---|---|
| 61 | **A real timeline:** trim, split, reorder and shape a story | Non-destructive clips, snapping/ripple behavior, undo and separate audio lanes; originals immutable | Build |
| 62 | **Shared color page:** photo and film belong to one visual world | Same exposure/WB/curves/film/print graph and scopes; explicit working/output transforms | Advanced |
| 63 | **Keyframes and tracked corrections:** light, crop and masks evolve intentionally | Versioned parameter curves plus optional tracking, editable failures; static/manual keys first | Advanced |
| 64 | **Time and rhythm:** speed ramps, holds, reverse and optional slow motion | Captured-frame retiming with audio treatment; interpolated frames separately labeled and confidence reviewed | Build / Research |
| 65 | **Sound finishing and captions:** intelligible dialogue and deliberate rhythm | Clip gain, fades, ducking, markers and editable subtitle tracks; optional local transcription later | Advanced |
| 66 | **Fast proxies, faithful final:** responsive editing without changed output | Shared graph, proxy/cache tiers and final-quality frame check; approximated nodes clearly indicated | Advanced |
| 67 | **Several aspect ratios from one take:** wide, vertical and square delivery | Safe-area capture guides, keyframeable crop/tracking and manual overrides; show source-resolution limits | Advanced |
| 68 | **Stabilization and motion finishing:** choose the crop and feel after capture | Reuse gyro/raw timing/calibration and temporal analyses; preserve unwarped source and recoverable settings | Advanced |
| 69 | **Verified export:** a file that actually plays as intended | Decode checks, track/duration/color verification, SDR/HDR presets and storage-aware completion | Build |
| 70 | **Portable projects and explicit synthetic studio:** future-proof creative work | Originals/graph/looks/gyro package; generative fill/interpolation isolated, provenance retained, compatibility tested | Advanced / Research |

Frame interpolation can produce useful slow motion, but its intermediate images are synthesized. FILM demonstrates an approach for interpolating near-duplicate images; that does not guarantee live mobile performance or correct occluded motion. Offer captured-frame retiming first, and test limbs, flashes, fast pans, rain and transparency before enabling interpolation automatically. Reference-inspired grades, object removal or generative extension can also be valuable, with originals preserved and an explicit creative workflow. ([FILM author project](https://film-net.github.io/), [official implementation](https://github.com/google-research/frame-interpolation))

## A shared scene graph turns prototypes into a durable product

### Store evidence, intent and interpretation separately

The key architectural investment is a **versioned scene asset**. It contains original source references/hashes, capture metadata, camera/calibration identity, coordinate mappings and optional RAW burst, gyro, depth, matte and confidence layers. A recipe describes what to do with that evidence. A rendering cache stores disposable results. A delivery file is an export. Separating these four things allows a film recipe, mask or output transform to change without overwriting the source or requiring all analysis again.

Retention must be explicit. A lightweight photo can keep a developed JPEG and recipe, with limited redevelopment. A full digital negative can retain selected RAWs or an honestly described merged-linear master plus analysis. An Astro session can retain all useful subframes. A film project can retain clean clips, gyro and proxies. Offer estimated storage and safe cleanup per asset class. A merged master is not always equivalent to keeping every RAW observation; lost motion alternatives and clipped samples cannot be recovered by naming the file “RAW.”

Each graph node should declare its input/output color space, encoding, precision, dimensions, alpha convention, coordinate transform, temporal history, calibration/model version and deterministic seed. Scene-linear light operations, perceptual color tools and display finishing are distinct node types. Geometry changes must carry masks, depth and grain scale through the same mapping. A proxy can use a cheaper implementation, but its differences need a documented quality contract and a final-quality inspection frame.

The native graph should serve still capture, live preview, photo editing, video masters and export. Maintain CPU reference paths for selected operations, deterministic test assets and explicit cache invalidation. Recompute only downstream nodes when a light moves; reuse immutable reconstructed image/depth for Light Loops. A video timeline composes graph instances over time, while an Astro project adds acquisition and registration state. This is a substantial architecture change, but it avoids separate renderers that slowly disagree about color, bokeh and film texture.

Practical usability needs equal ambition. Treat fast reliable startup, immediate shutter acknowledgement and predictable save status as proposed product requirements. Provide configurable one-handed controls, reachable shutter/lens/lock actions, readable outdoor and dim-night views, accessible touch targets and clear text labels alongside color cues. Expert panels should preserve their layout and remembered settings without surprising the next capture. Shareable recipes need version/dependency checks and reference thumbnails so importing a look does not silently change its meaning. Project portability should include a missing-assets report and a relink action. Measure these workflows with real users; an exceptional image is less valuable when the moment is missed while navigating menus.

Metadata deserves the same discipline as pixels. Preserve requested and applied exposure separately, sensor timestamps and estimated exposure timing, physical lens, crop/orientation, black/white level, WB/color transform, noise/shading identity and camera/gyro clock mapping. Camera timestamp source and rolling-shutter skew are API properties whose availability and semantics must be checked. Unknown clock relationships should be recorded as estimated mappings with residuals. ([Camera timestamp source](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics#SENSOR_INFO_TIMESTAMP_SOURCE), [rolling-shutter skew](https://developer.android.com/reference/android/hardware/camera2/CaptureResult#SENSOR_ROLLING_SHUTTER_SKEW))

Use atomic project saves and a recovery journal. Every long operation needs cancellation, a resumable state or a clean fallback. Check free space before a long recording or Astro session, reserve a bounded recovery margin and handle space exhaustion without corrupting previously saved work. Never announce a successful photo or clip before durable output validation. A missing model should yield a good ordinary photograph; a missing source should open a recoverable project; a thermal limit should preserve the take already recorded. Camera and codec buffers must continue draining while expensive work runs elsewhere.

### Quality tiers preserve ambition on finite hardware

The runtime needs a measured capability database per lens/format: legal RAW/YUV/PRIVATE combinations, exposure and frame-duration limits, actual gyro rate, timestamp quality, encoder profiles, HDR display behavior and thermal response. Track advertised, observed and validated states separately. Maximum-resolution RAW, simultaneous cameras, vendor extensions, NPU delegation and high-speed capture each require their own evidence. Android's characteristic and stream specifications support discovery, while actual combined workloads need testing. ([Camera characteristics](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics), [AOSP stream configuration](https://source.android.com/docs/core/camera/stream-config))

Use a fallback ladder: reliable capture, lightweight interactive view, high-quality still/final rendering and optional heavy offline effects. A 12MP RAW16 frame is approximately 24 MB; at 30 frames/s that alone represents roughly 720 MB/s before extra copies or processing. A 12MP RGBA16F image is approximately 96 MB. These are arithmetic illustrations, not measured app traffic. Multiple histories, pyramids and model tensors can quickly dominate memory and power, so bounded pools, backpressure and explicit ownership are mandatory.

The thermal assistant should use measured profiles and Android's available thermal signals. Reduce optional preview analyses first, then warn or stop safely if needed; do not silently change saved frame rate, dimensions or look during a take. Test cold and warm starts, charging, different ambient temperatures and long recording sessions. “Sustainable” and “maximum” profiles are useful only once observed endurance supports them. ([Android Thermal API](https://developer.android.com/games/optimize/adpf/thermal), [MediaCodec contract](https://developer.android.com/reference/android/media/MediaCodec))

Real-time world lighting is a later research tier. Start with screen-space or rotationally anchored light and name it accurately. Persistent room-space position needs visual-inertial tracking, scene geometry, drift handling, occlusion and relocalization. Micro-baseline depth fusion also needs known translation or another scale cue; gyro rotation alone cannot create metric scale. Multiview capture can improve evidence, but human motion, unknown light and weak texture remain hard cases. Offline rendering is a legitimate flagship strategy while those risks are explored.

### Privacy, authenticity and licenses are product requirements

Keep core capture and development available offline. Explain model downloads, storage tiers, location use and any optional cloud/generative processing at the point of meaningful choice. Microphone analysis should run only for selected recording/effect workflows. Strip location from delivery when requested while preserving private originals. Prerecord requires an explicit armed state and clear retention behavior. Beauty controls should preserve identity by default and remain undoable.

Store descriptive processing history: captured-frame correction, multiframe/time composite, stylization and generated content are useful categories. They are not moral rankings or forensic truth guarantees. XMP provides extensible metadata; a custom project schema still needs versioning and interoperability rules. C2PA can bind signed assertions to assets, but a signature does not prove a scene is true. Introduce standardized credentials only with a genuine signing and verification implementation. ([Adobe XMP](https://developer.adobe.com/xmp/docs/), [C2PA specification](https://spec.c2pa.org/specifications/specifications/2.4/specs/C2PA_Specification.html))

Select models and implementations through a pinned license/provenance ledger. Depth Anything V2 Small and MODNet have permissive code/model leads, while larger Depth Anything generic models use different terms; converted artifacts need their own source trace. Research papers do not automatically provide production weights. Gyroflow and some grain/film reference implementations use copyleft or distinct data terms. Scientific ideas, code, weights, datasets and output LUTs must be checked separately before reuse. This report makes no legal conclusion about the current repository's derivative status. ([Depth Anything V2](https://github.com/DepthAnything/Depth-Anything-V2), [MODNet](https://github.com/ZHKKKe/MODNet), [Gyroflow license](https://raw.githubusercontent.com/gyroflow/gyroflow/master/LICENSE), [spektrafilm repository](https://github.com/andreavolpato/spektrafilm))

## Five proof scenes and measurable gates define excellence

### The flagship demonstrations should expose the whole workflow

**A person in a rainy neon street** tests capture, skin, clipping, film and delivery together. The app selects a short sharp reference, merges trustworthy background observations, keeps neon color where it was recorded and applies restrained halation before final rendering. Portrait uncertainty weakens blur around glasses and hair. The user can choose a natural still, a developed print or a disclosed flowing-background composite. Success means a recognizable moment, believable skin and clean edges across the entire frame, with an SDR share that remains intentional.

**A moving child or pet indoors** tests whether computational capture helps ordinary life. Freeze intent favors keeper rate over the smoothest shadows. The ring offers neighboring expressions; no automatic beauty replacement changes the moment invisibly. Longer noisy-scene contributors must not produce double paws or hands. A better result can contain more grain than a static demo and still be the correct photographic decision. Record why a conservative fallback was selected so tuning improves from evidence.

**A mountain under the Milky Way** tests Astro endurance and honesty. The view helps framing, a session journals real subframes, and the stack grows without invented points. The sky-only output is the first proof. A later nightscape keeps foreground and sky as layers, with visible time span and horizon refinement. Useful results survive interruption and cancellation; hot-pixel treatment preserves faint stars. Tracked/deep-sky extensions should be judged separately from an ordinary stationary phone session.

**A short film through a sunset interior** tests professional continuity. Exposure/focus controls behave predictably, skin and window highlights survive the genuine HDR branch, audio remains synchronized and the take does not silently change format as the phone warms. A focus transition can be repeated. The editor grades a clean source, adds sound and creates an SDR companion plus a checked HDR master. A deliberately handheld look remains possible; stabilization is a creative choice with a visible crop cost.

**A travel roll revisited six months later** tests the product's lasting value. Originals and recipes reopen, an updated film model does not silently alter historical edits, a shared print treatment spreads through the roll and local corrections survive. The user proofs texture at export size, repairs a portrait edge once and derives a Light Loop without rebuilding every analysis. The test is successful when the app behaves as a dependable photographic archive and studio, not just a capture demo.

### Build a benchmark that can disprove our favorite ideas

Create a consented, versioned corpus across all lenses: daylight/cloud/tungsten/LED/mixed light, neutral and saturated targets, several complexions, fine fabric/foliage/text, glass/chrome/hair, backlit portraits, moving hands/pets, night signs, static architecture and real clear/cloudy skies. Keep a held-out set that does not tune parameters. Capture firmware, actual settings, calibration identity, ambient conditions and reference method. External RAW material such as the HDR+ dataset can supplement this, subject to its own terms; it cannot replace device-specific examples. ([HDR+ dataset](https://www.hdrplusdata.org/dataset.html))

Compare equal acquisition time, output size and similar conditions. Separate neutral capture from film rendering and final output. Measure noise/variance, clipping, reconstructed detail/aliasing, color/neutral error, merge ghosts, focus success and subjective preference. PSNR/SSIM help where an aligned reference exists, but cannot alone judge an altered expression, invented texture or pleasing skin. Include blind comparisons with Samsung's camera and selected dedicated-camera references while stating lens, exposure and processing differences. Claim advantages for tested scenarios, not universal superiority.

| Gate | Evidence required before promotion | Failure response |
|---|---|---|
| Build and data consistency | Every subprocess fails closed; shaders regenerate; asset counts/hashes agree; APK contents/signature/alignment verify | Block release and keep last known good artifact |
| Renderer correctness | Full-frame/non-divisible-size coverage, finite values, stable repeated output and correct barriers | Disable effect, use immutable input/output and repair dispatch |
| Acquisition reliability | Metadata/image pairing, requested/applied lag, lens/pause/resume stress, storage-full/cancel/mic-denied behavior | Preserve ordinary capture and durable partial results |
| Image quality | Held-out chart/skin/motion/detail comparisons at equal time budget | Confidence-gated local fallback or reject the method |
| Portrait/light | Hair/glass/fur/near-occlusion tests, identity/detail retention and controlled-light references | Reduce blur/light, expose repair layer |
| Video fidelity | Decoded detail, monotonic PTS, duration/track checks, A/V sync and source-to-output HDR ramps | Honest lower supported mode or stop safely |
| Stabilization | Lens/clock/readout calibration, pans/walks/parallax, OIS/EIS states and reported crop | Conservative correction or gyro-sidecar export |
| Astro | Star centroids/shape, faint-source SNR, hot-pixel false positives, recovery and sky/land seams | Preserve source frames and sky-only result |
| Editor parity | Save/reopen/undo/migration, proxy-to-final comparison, crop/mask alignment, missing-source recovery | Retain project/original and show recoverable status |
| Sustained performance | Latency percentiles, peak memory, energy, thermal trends and long-session drop/stop behavior | Reduce optional analysis or defer final work offline |

Capture timing should distinguish launch-to-viewfinder, shutter-to-reference, preview and durable save. Record p50/p95/p99 rather than one favorable average. Video tests should decode exported frames and compare them with the intended source, not trust a preview surface or metadata tag. Use flash/clap references for timing, long takes for drift and warm-device tests for endurance. Astro needs both a faint point-source test and real skies so defect correction cannot pass by deleting stars.

Profile each stage and the whole workload. A model's paper latency, a GPU's marketing throughput or one short cold-phone run is insufficient evidence. No fixed 60 fps relight, maximum-resolution RAW, subsecond HDR loop or universal NPU path is promised here. A research effect should be removed from default capture if users prefer the conservative baseline on held-out scenes or reject its waiting/storage/power cost. Sophisticated mathematics earns a place through better photographs.

## A dependency led roadmap keeps the ambition executable

### Advance through evidence rather than a fictional sprint calendar

| Stage | Deliverable and dependencies | Exit evidence |
|---|---|---|
| **A. Capability and correctness laboratory** | Device manifest; reproducible fail-closed build; source/asset checks; frame metadata/ownership; dispatch/race repair; explicit effect lifecycle | Clean artifact provenance, all-lens/session stress results, full-frame diagnostic outputs and baseline corpus |
| **B. Excellent Photo and a reusable negative** | Calibrated natural master, adaptive capture, robust HDR, decisive moments and scene-asset schema; small validated film/print set | Better held-out photographs at equal budgets, durable saves, stable preview/export and recipe replay |
| **C. Portrait and Photo Studio** | Shared graph/editor, retained depth/matte/confidence, layered blur/repair, roll redevelopment and print proofing | Difficult-edge/identity tests, project recovery, calibrated creative reference set and user workflow validation |
| **D. Genuine Pro Video and Video Studio** | Dedicated detail/HDR branch, scopes/audio/timing, basic timeline, color/proxy/export; calibrated stabilization/focus | Decoded HDR/detail proofs, long-take continuity, A/V sync, crop/readout tests and editor parity |
| **E. Astro and offline signatures** | Resumable sky stack, matched calibration, then sky/land/event/trail projects; shared-graph Light Loops and motion layers | Honest star geometry, checkpoint recovery, clean seams, measured export costs and preserved sources |
| **F. Advanced research promotion** | Joint RAW reconstruction, guided light-stage capture, temporal portrait/world tracking, sophisticated particles and learned reconstruction | Each beats an established fallback with documented quality, licensing and device budgets |

These stages express dependencies, not a prohibition on useful parallel work. Astro registration can prototype offline while the scene asset is designed. Video timing and codec tests can proceed while film calibration improves. The shared graph, metadata and capability contracts must converge before multiple branches claim finished product quality. No responsible calendar estimate exists until device spikes and ownership of the major editor work are known.

The first concrete engineering milestone should be **a trustworthy captured scene that can be reopened and rendered twice with the same result**. It includes applied metadata, a neutral master, one selected film/print recipe, correct full-frame GPU processing and a checked delivery file. Add one difficult-motion scene, one portrait and one highlight-rich scene to prove it. That milestone is small enough to review yet valuable enough to support Photo, both editors, Astro and video architecture. It also reveals whether current calibration and color assumptions deserve to become permanent interfaces.

The ten highest-value investments are adaptive capture, a calibrated natural master, motion-safe HDR, decisive-moment selection, reusable negatives, coherent film/print development, confidence-aware portraits, genuine HDR video, serious non-destructive editors and resumable Astro. Their value compounds: stronger capture feeds better film, persistent assets feed better edits, and a shared renderer makes creative experiments reusable. Light Loops, motion painting and guided light stages become the expressive front of a dependable instrument. The meaning of “peak” is an expanding set of demonstrated strengths, with honest boundaries and photographs that keep getting better as the system matures.

### Selected primary sources

The bibliography below is curated from the three research workstreams. Living documentation and repositories were reviewed for this research on 14 November 2026; implementation must pin exact versions and licenses. Historical papers establish methods rather than S24+ benchmarks. Local source anchors above identify audited implementation details separately.

| Source | Why it matters |
|---|---|
| [HDR+ RAW burst photography, 2016](https://research.google/pubs/burst-photography-for-high-dynamic-range-and-low-light-imaging-on-mobile-cameras/) | Alignment/merge before final rendering |
| [Handheld very-low-light photography, 2019](https://research.google/pubs/handheld-mobile-photography-in-very-low-light/) | Motion-aware exposure and night rendering |
| [HDR+ with bracketing, 2021](https://research.google/blog/hdr-with-bracketing-on-pixel-phones/) | Short/long observations and noise tradeoffs |
| [Handheld multi-frame super-resolution, 2019](https://research.google/pubs/handheld-multi-frame-super-resolution/) | Reconstruction from shifted RAW samples |
| [Kernel-prediction burst denoising, 2018](https://research.google/pubs/burst-denoising-with-kernel-prediction-networks/) | Learned fusion comparator |
| [Deep Burst SR official code](https://github.com/goutamgmb/deep-burst-sr) | Reproduction and license lead |
| [HDR+ dataset](https://www.hdrplusdata.org/dataset.html) | External RAW regression material |
| [Night Sight astrophotography, 2019](https://research.google/blog/astrophotography-with-night-sight-on-pixel-phones/) | Stationary multiframe sky acquisition |
| [Siril calibration](https://siril.readthedocs.io/en/stable/preprocessing/calibration.html) | Calibration masters and matching |
| [Siril registration](https://siril.readthedocs.io/en/stable/preprocessing/registration.html) | Star alignment choices |
| [RawTherapee dark frames](https://rawpedia.pixls.us/dark-frame/) | Fixed-pattern correction limits |
| [Astropy ephemerides](https://docs.astropy.org/en/stable/coordinates/solarsystem.html) | Astronomical position calculations |
| [Astropy AltAz](https://docs.astropy.org/en/stable/api/astropy.coordinates.AltAz.html) | Location/time observing coordinates |
| [Camera2 sessions and requests](https://developer.android.com/media/camera/camera2/capture-sessions-requests) | Acquisition/control model |
| [Camera characteristics](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics) | Per-camera manual/sensor limits |
| [StreamConfigurationMap](https://developer.android.com/reference/android/hardware/camera2/params/StreamConfigurationMap) | Format, size and timing discovery |
| [AOSP stream configuration](https://source.android.com/docs/core/camera/stream-config) | Combination constraints |
| [Android stabilization controls](https://developer.android.com/reference/android/hardware/camera2/CaptureRequest#CONTROL_VIDEO_STABILIZATION_MODE) | OIS/EIS interaction rules |
| [CaptureResult readout skew](https://developer.android.com/reference/android/hardware/camera2/CaptureResult#SENSOR_ROLLING_SHUTTER_SKEW) | Rolling-shutter timing |
| [MediaCodec](https://developer.android.com/reference/android/media/MediaCodec) | Codec buffers and timestamps |
| [AudioRecord timestamps](https://developer.android.com/reference/android/media/AudioRecord#getTimestamp(android.media.AudioTimestamp,int)) | Audio synchronization |
| [Media3 multi-asset editing](https://developer.android.com/media/media3/transformer/multi-asset) | Timeline playback/export building blocks |
| [Media3 supported formats](https://developer.android.com/media/media3/transformer/supported-formats) | HDR precision, formats and fallback |
| [Android Thermal API](https://developer.android.com/games/optimize/adpf/thermal) | Sustained-workload adaptation |
| [Khronos AHardwareBuffer import](https://docs.vulkan.org/refpages/latest/refpages/source/VK_ANDROID_external_memory_android_hardware_buffer.html) | External memory and synchronization caveats |
| [Sony global-shutter engineering, 2025](https://www.sony.com/en/SonyInfo/technology/stories/entries/9M3_global-shutter/) | Readout physics and tradeoffs |
| [Nikon focus-shift manual](https://onlinemanual.nikonimglib.com/zf/en/psm_focus_shift_shooting_149.html) | Deliberate focus-bracket workflow |
| [Nikon NX Studio](https://www.nikonusa.com/content/nx-studio) | Developable-source workflow |
| [ARRI dynamic range, 2022](https://www.arri.com/resource/blob/295460/e10ff8a5b3abf26c33f8754379b57442/2022-09-28-arri-dynamic-range-whitepaper-data.pdf) | EI versus sensor latitude |
| [ARRI LogC4 specification](https://www.arri.com/resource/blob/278790/f3318e8c9c65617d8c5ca3f8b3e32051/2023-05-arri-logc4-specification-data.pdf) | Defined encoding and gamut |
| [ARRI false-color specification](https://www.arri.com/resource/blob/390448/871b733469a2f2c2099ca51b1516bcd1/arri-logc-false-color-specification-data.pdf) | Calibrated monitoring philosophy |
| [Blackmagic Camera specifications](https://www.blackmagicdesign.com/products/blackmagiccamera/techspecs) | Professional capture workflow reference |
| [Sony breathing compensation](https://helpguide.sony.net/di-app/cp/v1/en/Content/Lens_breathing.htm) | Lens metadata and crop tradeoffs |
| [Gyroflow stabilization](https://raw.githubusercontent.com/gyroflow/docs.gyroflow.xyz/main/getting-started/basic-usage/stabilization.md) | Stabilization dependencies |
| [Gyroflow filming limitations](https://raw.githubusercontent.com/gyroflow/docs.gyroflow.xyz/main/getting-started/common-filming-tips-and-issues.md) | Captured blur and processing limits |
| [PORTRA 400 datasheet](https://kodakprofessional.com/sites/default/files/wysiwyg/pro/resources/e4050_portra_400.pdf) | Sensitometry and image structure |
| [Velvia 50 bulletin](https://asset.fujifilm.com/www/in/files/2020-07/fcc8016d9ffc8503faacbc39c9b827c4/films_velvia-50_datasheet_01.pdf) | Reversal-film response reference |
| [Kodak 2383/3383](https://www.kodak.com/content/products-brochures/motion-picture/KODAK-VISION-Color-Print-Film-2383-3383-technical-information.pdf) | Separate print-material response |
| [Jakob and Hanika spectral reconstruction, 2019](https://rgl.epfl.ch/publications/Jakob2019Spectral) | Plausible spectra and ambiguity |
| [Continuous grain model, 2017](https://www.ipol.im/pub/art/2017/192/) | Resolution-aware texture research |
| [CineStill FAQ](https://cinestillfilm.com/pages/frequently-asked-questions) | Halation/backing distinction |
| [ACES 2](https://docs.acescentral.com/background/about-aces-2/) | Rendering architecture reference |
| [ACES gamut compression](https://docs.acescentral.com/system-components/output-transforms/technical-details/gamut-compression/) | Output gamut handling |
| [Synthetic depth of field, 2018](https://arxiv.org/abs/1806.04171) | Portrait evidence and blur rendering |
| [Dr.Bokeh](https://arxiv.org/html/2308.08843v1) | Layering, occlusion and color bleeding |
| [Google Portrait Light](https://www.research.google/blog/portrait-light-enhancing-portrait-lighting-with-machine-learning/) | Detail-preserving lighting field |
| [Lite2Relight, 2024](https://arxiv.org/abs/2407.10487) | Advanced relighting research |
| [Depth Anything V2](https://github.com/DepthAnything/Depth-Anything-V2) | Relative/metric model distinction and terms |
| [MODNet](https://github.com/ZHKKKe/MODNet) | Portrait matting and provenance |
| [FILM](https://film-net.github.io/) | Frame-interpolation research |
| [Adobe XMP](https://developer.adobe.com/xmp/docs/) | Extensible metadata |
| [C2PA](https://spec.c2pa.org/specifications/specifications/2.4/specs/C2PA_Specification.html) | Signed provenance assertions |

