# Photography audit 01 · Rear camera at 1×

The first reference is a standard Camera2 JPEG captured by a separate, non-exported test activity. It bypasses the Studio pipeline entirely. The phone still applies vendor processing. This is neither an unprocessed sensor measurement nor a user-facing camera mode.

## How the two paths differ

* Studio launches the recovered MainActivity. The camera engine meters RAW frames, applies manual sensor requests for its film exposure program and supplies the renderer with film and lens selections. The native renderer generates the still master. The primary DEX attaches StillWorker to the existing save queue. In automatic Photo mode the worker can change tone and color before JPEG compression. FinderMatch uses a separate approximation for preview.
* The earlier source tree in phase1-skeleton also turns platform AE off in CameraEngine.applyManualExposure. Changes there do not affect the current Studio APK. The build retains the original DEX and native libraries. A rebuild verified that the Studio payload matched the signed local baseline, excluding signatures.
* NeutralRun requests the first rear camera, standard automatic exposure and white balance, default template autofocus, no flash and no camera effect. It waits for AE and AWB convergence, matches each result to its image by sensor timestamp, and exports only the primary JPEG. It does not call any Studio film, lens or finishing code.

## S24+ indoor reference · 15 December 2026

Each row represents three consecutive exposures of a stationary scene, taken in separate sessions. The comparison uses SDR data with a common center crop. Brightness is mean luma on an 8-bit scale. Color fluctuation estimates temporal variation of red minus blue in the darker region. Studio Portra intentionally has a distinct rendering.

| Path | ISO | Exposure | Dark region | Bright region | Color fluctuation |
| --- | ---: | ---: | ---: | ---: | ---: |
| Samsung Photo | 2000 | 10 ms | 45.97 | 162.43 | 1.11 |
| Camera2 JPEG | 632 | 30.0 ms | 40.36 | 163.82 | 1.32 |
| Studio Portra 400 | 400 | 42.3 ms | 53.17 | 209.09 | 1.63 |

In this run the neutral first preview result arrived in 897 ms from the test activity launch. Median request-to-JPEG availability was 333 ms. ISO and exposure matched between preview and still in all three neutral shots. Studio's median tap-to-roll update was 1167 ms. That includes additional work and has a different endpoint. It cannot establish a shutter lag difference.

The bright region is close between Camera2 and Samsung despite different exposure settings. Studio is substantially brighter. The observation does not isolate a specific stage. Next compare paired, exposure-matched captures at the sensor, native master and finished JPEG stages. Hold zoom, field of view and processing settings constant. Check skin, backlight and motion before changing global exposure targets. A single indoor comparison cannot establish parity.

## Reproduce on a development phone

Build checks/build.ps1 with the local Studio development key. Use an unlocked phone, select it with ANDROID_SERIAL and keep the rear camera on a stationary test target. NeutralRun captures three images. Grant camera access to studio.checks for this run only if it does not already have access. Restore the original permission state afterwards. The test app does not need the microphone.

```powershell
adb shell am instrument -w studio.checks/.NeutralRun
adb pull /sdcard/Android/data/studio.checks/cache/neutral local/
python checks/compare_cabinet.py
```

Confirm COMPLETE before pulling. The comparison also expects three matching samsung1.jpg through samsung3.jpg and studio1.jpg through studio3.jpg in local/neutral. Its fixed image regions only apply to the reference framing. Change those regions for any other scene. Output photos, comparison HTML, device identifiers, signing keys, application binaries and raw logs stay local.

## Exposure-matched follow-up

Studio and Camera2 both reported ISO 400 and 42.275 ms for all three shots per series. Studio reported 1× zoom and unity film gain. Samsung Photo is an independent auto reference, at ISO 2000 and 10 ms. This test uses the same framing as the first comparison and resamples to 800 × 450 so the sparse master grid can be compared.

| Stage | Dark wood | Blue wall |
| --- | ---: | ---: |
| Samsung Photo | 46.0 | 162.4 |
| Matched Camera2 JPEG | 38.5 | 158.9 |
| Portra master before correction | 41.0 | 217.6 |
| Previous finished JPEG | 53.4 | 209.5 |
| Portra master in updated run | 41.0 | 217.6 |
| Updated finished JPEG | 48.0 | 194.3 |

The large wall difference exists by native master output. It cannot be attributed to a specific RAW, white balance, color matrix or film operation from these samples. The Camera2 JPEG also has vendor processing. No global AE or AWB changes were made.

The automatic low-light finish for the exact kodak_portra_400 tag now uses a smaller shadow lift and a stronger shoulder. It preserves the endpoints and approximates the same middle range on the finder. Existing behavior remains for other tags and for manual controls. The largest difference between the revised finder and JPEG across the three overlay-free patches was 3.7 luma levels or less. Other scenes, HDR display rendering and moving subjects remain unverified.

### Capture protocol

Use the same unlocked development phone and framing. The checks app needs temporary camera access for NeutralRun. Restore its previous permission state afterward. The Studio trace saves real photos. It adds sampling and IO before the save worker, so exclude trace runs from latency measurements.

```powershell
adb shell am instrument -w -e test clean -e count 3 -e trace 1 -e finder 1 studio.checks/.OpticsRun
adb shell am instrument -w -e iso 400 -e ns 42275000 studio.checks/.NeutralRun
python checks/trace_cabinet.py
```

Collect the inputs before running the Python command. Keep the previous and revised Studio outputs in local/trace and local/corrected respectively, and the manual Camera2 results in local/matched. In each directory store the matching instrumentation output as session.log. Use the filenames studio1.jpg through studio3.jpg for the corresponding DCIM photos. Pull master1.ppm through master3.ppm from the Studio external cache after each run. In the revised run also copy finder1.png through finder3.png as preview1.png through preview3.png. Pull frame1.jpg through frame3.jpg from the checks external cache under matched. The Samsung reference comes from local/neutral as above. Select ISO and ns using the MASTER values from the source run. The script rejects inconsistent exposures and unexpected master orientation.

## Neutral in Studio 8.2.1

In the Glass Photo finder, tap the film name, then Neutral. Studio pauses the film session and opens a rear 1× Camera2 session with 3:4 preview, continuous focus and automatic exposure and white balance. Tap to meter and focus. The focus area clears after 3.5 seconds. Press the shutter or volume key to save a primary SDR JPEG to DCIM/Magix through MediaStore. Film and system Back return to the previous stock. A pending capture delays that return until publication completes. A failed save leaves the viewfinder open.

Neutral uses the vendor JPEG processing path. It skips Studio RAW development, film profiles, lens simulation, depth effects, custom aspect crops and the low-light JPEG finish. It does not promise the same HDR or computational processing as Samsung Photo. The JPEG parser deliberately exports only the primary image. The first implementation targets the rear 4:3 stream on the S24+.

### Sensor audit

Three Portra 400 captures at ISO 400 and 42.275 ms reported a 1023 white level, static black level 0, no dynamic black data and Camera2 tone mode 1. Auto scene white balance was active. Renderer red gains were 1.451–1.456 against camera values of 1.417–1.423. Blue gains were 2.312–2.319 against 2.356–2.362. The engine constrains the neutral point using the DNG color model and sends the corresponding forward matrix to Vulkan. The platform color correction transform is not interchangeable with this forward matrix. The result metadata does not expose the film shader's internal tone curve.

No sensor calibration changes were applied. The static fallback is a reported value, not a measured optical black point. These traces cannot rule out color transform or tone curve differences later in the pipeline.

### Studio 8.2.1 device results

The on-screen shutter and volume key published three 4000 × 3000 photos. Tap-to-publication times were 638, 498 and 438 ms, including the JPEG and MediaStore write. These are not sensor shutter lag measurements. The two additional immediate-return shots decoded successfully after testing the Film button and Android Back. Tap metering changed ISO from 1034 on wood to 570 on the wall at roughly 1/33 second.

| Three-shot mean | ISO | Exposure | Wood | Wall | Luma ≥250 | Color fluctuation |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Samsung Photo | 2000 | 1/100 s | 46.90 | 163.52 | 0.03% | 1.15 |
| Studio Neutral | 608 | 1/33 s | 40.24 | 162.01 | 0.50% | 1.35 |

The bright wall is similar. Shadows, near-white pixels and color variation still differ. Further tests need moving subjects, backlight and a neutral gray target. To regenerate the cabinet comparison, put live1.jpg through live3.jpg and samsung1.jpg through samsung3.jpg in local/neutral821 and run `python checks/compare_cabinet.py --neutral`.

### Studio 8.2.2 indoor comparison

Galaxy S24+ rear 1×, three photos per mode. Patches use SDR luma on a 0–255 scale. Color fluctuation estimates frame-to-frame red minus blue variation in the wood, including motion.

| Mode | ISO | Wood | Wall | Luma ≥250 | Color fluctuation | Median press to sensor | Median press to publication |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Samsung Photo | 2000 | 45.97 | 163.42 | 0.03% | 1.01 | — | — |
| 8.2.1 Neutral | 562 | 37.24 | 158.51 | 0.31% | 1.24 | — | 455 ms |
| 8.2.2 Standard | 615 | 39.46 | 162.18 | 0.48% | 1.32 | 144 ms | 411 ms |
| 8.2.2 Balanced | 530 | 47.08 | 163.52 | 0.11% | 1.44 | 139 ms | 536 ms |

Samsung exposed for 10 ms and Studio for about 30 ms. Balanced requests about −0.2 EV and processes one YUV frame on the save worker. It better matched brightness here, with softer texture, higher color fluctuation and slower publication. Standard remains the initial choice. The preview lift approximates the saved curve. Outdoor and moving subjects need testing.

Tap metering produced ISO 853 on wood and 514 on the wall. A shutter press during focus waits up to 350 ms from the focus tap. Immediate Back saved and returned to Film. Six stock captures completed with battery temperature rising from 35.4 to 36.7 °C and Android thermal status 0 at both ends. Sustained heat remains untested.

Run python checks/compare_cabinet.py --balanced with local/day17 containing samsung, before, standard and balanced JPEGs numbered 1 through 3 per prefix. Keep images and reports local.

### Studio 8.2.3 Fusion

Three rear 1× shots per mode on the same indoor cabinet. Run python checks/compare_cabinet.py --fusion with samsung, balanced and fusion files numbered 1–3 in local/fusion. The phone saved 4000 × 3000 Studio JPEGs and 4000 × 2252 Samsung JPEGs. Compare center crops only.

| Mode | Wood | Wall | Color fluctuation | Curtain edge contrast | Median press to sensor | Median press to publication |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Samsung Photo | 45.93 | 162.63 | 0.91 | 10.72 | — | — |
| Balanced | 47.39 | 163.52 | 1.35 | 7.51 | 140 ms | 437 ms |
| Fusion | 47.08 | 163.01 | 1.03 | 8.90 | 134 ms | 608 ms |

Fusion captured three YUV frames spanning 66 ms. About 90% of blocks passed the motion check before pixel filtering. The merge skips high-contrast luma blocks and limits edge enhancement to 12 levels in the image interior. Android thermal status moderate or higher or heap limits below 192 MiB select a single frame. Missing follow-up frames also fall back to the reference after a bounded wait.

Color fluctuation includes small camera shifts. Edge contrast measures horizontal luma differences and responds to noise and sharpening as well as texture. Samsung used 10 ms exposures versus 30 ms in Studio. The merge rejects differences without spatial registration. Test hand shake, moving subjects and extended use before considering a default change.

### Studio 8.2.4 Fusion

Fusion searches up to 24 pixels along each axis using distributed textured samples. It applies integer translation only when matching error drops by more than 20% and residual error is low. The motion gate runs after registration. Unmatched edges keep the reference. Moderate texture keeps 75% reference weight, and the coherent edge adjustment is capped at nine luma levels. Save workers reuse three activity-scoped buffers and parallelize packing, merge and tone processing. JPEG quality remains 96.

Galaxy S24+ rear 1× fixed scene, three shots per mode. Framing differs from the prior session. Compare within this table only.

| Mode | Wood | Wall | Color fluctuation | Edge contrast | Median press to sensor | Median press to publication |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Samsung | 48.10 | 166.93 | 1.06 | 10.91 | — | — |
| 8.2.3 | 50.05 | 166.10 | 0.89 | 11.33 | 149 ms | 788 ms |
| 8.2.4 | 50.52 | 166.53 | 0.97 | 11.12 | 140 ms | 631 ms |

The first new save took 777 ms. Device temperature, task startup and CPU scheduling varied. The edge score includes sharpening and noise. The crops still show smoother fabric than Samsung. The synthetic ridge test retains 14 of 16 levels when neighbors retain only eight.

The final handheld trio saved in 557, 538 and 544 ms. Between 73% and 79% of blocks passed the motion gate. No nonzero whole-frame shift was accepted, so the live run does not demonstrate a correction. A local replay of a handheld frame with added noise recovered known translations up to 23 pixels horizontally with 0.0005 radian simulated rotation. At 0.001 radians the estimator declined the tested nonzero shifts. Local rotation, rolling shutter and subpixel motion remain limitations. Android reported light thermal pressure during testing.

Run python checks/compare_cabinet.py --align using local/align with samsung, previous, aligned, nativehand and hand JPEGs numbered 1 through 3 per prefix. Handheld views are excluded from the measurements.

### Studio 8.2.5 automatic stills

PhotoPolicy classifies light using sensor ISO and exposure duration. Automatic Film trims a sustained elevated RAW reference in dim interiors after four valid samples. Its existing recovery guards exclude manual exposure, EV compensation, push, tap metering, lock, video and stacking. Processed Neutral adapts compensation and tone strength, with thresholds to avoid cycling near the light boundary. Film and Camera2 still own their respective exposure controllers. Standard retains the native JPEG.

Fusion now filters shadow chroma across eight neighboring samples where color changes are small. Film uses ISO-dependent chroma filtering and caches repeated reference rows. Film starts idle pacing sooner. Neutral selects supported preview frame rates with a 15 or 20 fps ceiling on the test device, returning to the original range on interaction. Use python checks/compare_cabinet.py --unified with samsung, old, new, porold and pornew JPEGs numbered 1–3 in local/unified.

| Three-shot means at 1× | Wood | Wall | Color fluctuation | Edge contrast | Median tap to sensor | Median publication |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Samsung Photo | 46.31 | 160.21 | 1.05 | 9.42 | — | — |
| Fusion 8.2.4 | 48.45 | 163.37 | 1.02 | 9.65 | 134 ms | 619 ms |
| Fusion 8.2.5 | 48.86 | 162.73 | 1.04 | 9.17 | 149 ms | 641 ms |
| Portra 400 8.2.4 | 56.03 | 206.43 | 2.43 | 7.11 | — | — |
| Portra 400 8.2.5 | 42.18 | 181.31 | 1.35 | 5.36 | — | — |

The film reference moved from 0.0857 to 0.0673. Portra exposure changed from 1/19 to 1/30 s between builds. The resulting photo is darker, and the change in exposure and film grain affects both fluctuation and edge contrast. The intermediate run measured wood 47.88 and wall 192.67, indicating sensitivity to initial conditions. Fusion showed similar fluctuation to Samsung and slightly slower publication than 8.2.4. Samsung used 10 ms at ISO 2000 and Fusion used 30 ms at ISO 540. Results are specific to this scene.

On the final S24+ build, the dark and bright meter fault tests recovered to RAW targets 0.055 and 0.0673. In a 130-second mixed test with five Fusion photos, battery telemetry went from 39.7 to 39.4 °C with Android thermal status 1 throughout. The app battery broadcast lagged behind shell telemetry, so Android thermal status remains an independent fallback. The phone requested 15 fps at idle and restored 15–30 fps on interaction. Three wake-up shots measured 343, 294 and 340 ms to the first sensor timestamp, compared with 140 and 151 ms for the next two active shots. All five saved. This is a short run with USB connected. Sustained thermal behavior, other stocks, daylight and moving subjects still require separate checks.

### Studio 8.2.6 HDR and texture

Neutral HDR is optional on manual-sensor devices with the existing Fusion stream. The first three YUV exposures feed the normal motion-gated merge. The fourth requests a quarter of the preview integration time. A timestamp check and the recorded ISO-time ratio validate the short frame. If reliable, the pipeline matches brightness percentiles for registration, retains reference color and uses short-exposure luminance in highlights. Disagreement reduces the weight. Low confidence or missing short data keeps the base photo. The result is a tone-mapped SDR JPEG. No display gain map is generated.

Run python checks/compare_cabinet.py --hdr with local/hdr826 containing three numbered JPEGs per prefix (samsung, old, fusion, hdr). The comparison uses the same wood and wall patches and a crop of the bright curtain. Exclude the initial thermally limited series that produced two single-frame captures.

| Three-shot means | Wood | Wall | Near white | Wood luma variation | Color variation | Edge contrast | Median press to sensor | Median publication |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Samsung Photo | 46.75 | 167.23 | 0.07% | 6.70 | 1.20 | 11.42 | — | — |
| Fusion 8.2.5 | 48.81 | 167.38 | 0.21% | 1.66 | 0.84 | 11.38 | 140 ms | 577 ms |
| Fusion 8.2.6 | 49.60 | 168.01 | 0.22% | 1.47 | 1.16 | 10.60 | 128 ms | 552 ms |
| HDR 8.2.6 | 49.80 | 168.34 | 0.01% | 1.49 | 1.04 | 10.51 | 142 ms | 608 ms |

All three HDR shots recorded 30.006 ms and 7.501 ms exposures at roughly ISO 515. Samsung used 10 ms at ISO 1600. Near-white counts reflect tone mapping and clipping. Luma variation includes movement and texture. Fusion reduced shadow luma variation but color variation rose and edge contrast fell. The short exposure preserves differences in the synthetic saturation test. The curtain crops show darker highlights, with some fine texture still appearing smoother than Samsung. Test moving subjects and daylight separately.

At light thermal pressure, the S24+ now requests 24 fps while idle and resumes 15–30 fps on interaction. Higher pressure retains the lower idle range and single-frame fallback. Three separate HDR wake-ups measured 195, 188 and 174 ms to first exposure and 760, 644 and 616 ms to publication. The earlier 8.2.5 Fusion wake-up median was 340 ms at 15 fps. These are different capture modes and short tests. Battery temperature sampled before each new wake-up was 39.5, 39.5 and 39.6 °C. During initial baseline testing the phone reached 40.8 °C and the single-frame fallback engaged.

### Studio 8.2.7 open-window daylight

Galaxy S24+, rear 1×. Three automatic photographs per row. The Samsung repeats bracketed testing to track daylight changes. SDR crops were centered to 4000 × 2252. Wood spans x 90–689 and y 1100–1809. Window spans x 2550–2929 and y 200–1729. The last two columns measure standard deviation of horizontal luma differences and average max-minus-min RGB in the window. They are sensitive to focus, noise, foliage motion and sharpening. Neither indicates color accuracy or dynamic range in stops.

| Mode | Wood luma | Window luma | Window ≥250 | Edge contrast | RGB spread |
| --- | ---: | ---: | ---: | ---: | ---: |
| Samsung before | 67.27 | 193.63 | 12.49% | 19.04 | 42.61 |
| HDR 8.2.6 | 69.09 | 215.17 | 14.76% | 10.55 | 40.89 |
| HDR 8.2.7 | 62.99 | 189.29 | 11.65% | 15.13 | 46.00 |
| Samsung after | 70.73 | 193.21 | 12.38% | 20.19 | 41.77 |

With the camera still, the older wardrobe tap sequence recorded ISO 100, 101 and 106 after approximately 1.5, 8 and 16 seconds, compared with ISO 48 before. In 8.2.7 the same sequence recorded 74, 36 and 36, compared with 36 before. A bright-window tap recorded 26, 36 and 37. The tap reset sends explicit zero-weight metering regions on supported cameras. First exposure after each tap retained spot metering.

The processed Neutral preview samples a 96 × 72 image at most once per 1.1 seconds in bright active scenes. Separate enter and exit thresholds limit cycling. The device applied four negative compensation steps and recorded about 20 ms and 4 ms exposures for automatic HDR. Short-exposure luma and bounded chroma contributions restore some of the washed-out foliage. Samsung retained finer branches and the Studio wardrobe patch was darker. Median publication time was 739 ms. Moving subjects, skin tones and other handsets need separate validation. Film rendering is unchanged.

### Studio 8.2.8 Portra daylight

The open-window test exposed a problem before JPEG encoding. On the S24+ a four-point RAW target sweep produced the following measurements. Master values come from one RGB sample per 8 × 8 block of the native graded buffer before the still worker. JPEG figures use common 4000 × 2252 center crops. Individual frames have focus and scene variation.

| ISO 400 exposure | Window master | Window JPEG | Wood JPEG | Window RGB spread |
| --- | ---: | ---: | ---: | ---: |
| 2.64 ms | 228.79 | 228.77 | 52.35 | 18.39 |
| 2.10 ms | 226.21 | 226.26 | 41.14 | 20.13 |
| 1.32 ms | 199.93 | 200.08 | 31.16 | 30.58 |
| 1.05 ms | 187.29 | 187.44 | 24.34 | 33.41 |

Implementation uses the second-brightest of 25 RAW zones, dark-zone count, clipping fraction and ISO-time product. Require three consecutive qualifying samples to reduce the reference and four samples to release on contrast loss. A single specular zone cannot trigger protection. The controller restores its own previous target only if nothing else changed it. It retains the original exposure controller, Portra renderer and ISO rating. This is highlight preservation in a metered Film capture. There is no separate short-frame merge on this path.

The JPEG stage verifies session and stock, then uses a monotone luminance curve with fixed black and white. Three rolling rows separate fine grain from isolated shadow outliers. Color differences are scaled about luminance, preserving channel order. The preview overlay is approximate. The tests compare SDR renderings only. Gain-map appearance on an HDR display is unverified.

| Three-shot reference | ISO | Exposure | Wood | Window | Window ≥245 | RGB spread | Edge contrast |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Samsung before | 108 | 5.56 ms | 72.10 | 195.69 | 18.65% | 44.77 | 19.81 |
| Neutral HDR | 40 | 19.9 ms | 60.91 | 191.96 | 12.25% | 45.41 | 10.58 |
| Portra 8.2.7 | 400 | 3.33 ms | 69.38 | 241.64 | 58.75% | 10.14 | 2.82 |
| Portra 8.2.8 | 400 | 1.05 ms | 69.58 | 199.75 | 13.67% | 29.95 | 7.24 |
| Samsung repeat | 80 | 5.56 ms | 68.32 | 192.71 | 16.78% | 43.95 | 19.60 |

Measurements use the same window and wood regions as 8.2.7. The lower near-white share reflects both exposure and tone mapping. Samsung shows finer leaf detail. The tested Portra output retains a warmer rendering. Other scenes, skin tones and moving subjects require further evaluation.

The physical stock-switch test restored the prior reference of 0.18864 for Ektar 100, Eterna 250D, Vision3 500T, Velvia 50 and Tri-X 400. Each saved with the new processing disabled. Returning to Portra activated 0.07490 and the daylight finish. All six files published. Battery temperature ended at 39.6 °C.

### Studio 8.2.9 shared Film daylight

This supersedes the 8.2.8 stock restriction. FilmExposure considers 25 RAW zones, highlight fraction and exposure time times ISO. Three qualifying samples engage protection. Four invalid or low-contrast samples release it. A changed external reference takes priority. The camera session publishes the exposure loss to the finder and the save worker snapshots it at dispatch. The manual and mode exclusions above still apply.

The first shared pass raised Tri-X shadows too far and darkened Eterna. The revised pass limits the reduction to about one stop. FilmTone estimates the second percentile and median of the opaque graded image. These anchor a gradual shadow lift and limit it on bright grades. The three-row texture pass avoids smoothing across strong edges. The finder still uses an approximation. Film uses a single protected exposure and cannot reconstruct saturated RAW channels. Neutral HDR remains separate.

S24+ backlit window, one JPEG per profile per build, same centered crop as above. The Samsung reference was taken between development runs. Daylight varied. The window metric is the fraction at or above luma 245, which is affected by the film shoulder and does not directly measure sensor clipping.

| Profile | Window % 8.2.8 | Window % 8.2.9 | Wood 8.2.8 | Wood 8.2.9 |
| --- | ---: | ---: | ---: | ---: |
| Ektar 100 | 38.94 | 11.37 | 52.09 | 51.67 |
| Eterna 250D | 16.75 | 0.00 | 63.55 | 41.60 |
| Vision3 500T | 0.00 | 0.00 | 67.11 | 52.19 |
| Velvia 50 | 84.66 | 43.11 | 77.28 | 59.14 |
| Tri-X 400 | 22.97 | 0.06 | 64.47 | 67.34 |
| Portra 400 | 7.12 | 12.78 | 59.81 | 56.80 |
| Samsung Photo | — | 19.32 | — | 68.02 |

All six reported the same protection strength (0.777). The logged finish step took 115–179 ms. Battery temperature was 38.5 °C at the end. This short run does not establish sustained thermal performance. Samsung retained stronger foliage color and edge contrast. Portra highlights regressed against the previous dedicated setting, Velvia retained bright areas and Eterna shadows remain dark. Next investigate blending multiple exposures before film rendering, with motion rejection and a single-frame fallback. Avoid adding stock-specific metering rules.

Run checks/offline.ps1 for the scene controller, 1,024 fixed-scene curves and synthetic buffers graded with all 243 profiles. On a fixed backlit scene use the installed test runner with adb shell am instrument -w -e test stocks studio.checks/.OpticsRun to reproduce the six captures.

### Studio 8.3.0 automatic Film HDR

The recovered Film engine already contains a GPU stacker. Glass and Hybrid now use its HDR mode for protected backlit Auto Photo shutter clicks. It merges base, short (−2 EV), long (up to +2 EV) and return-to-base exposures before the native stock render. A one-shot restore flag returns control to the original capture mode. The shared graded finish uses bright-area occupancy and median brightness to adjust the shoulder and lower midtones. It preserves black and white endpoints. The finder remains an approximation.

Auto HDR defaults on and requires adaptive exposure. It skips stale samples, exposures over 16 ms, thermal stage 2 or higher, eco mode, warm battery readings at 40.5 °C or above, manual overrides, exposure lock, tap metering, requested flash, timer, lab modes and explicit stacks. Turn off Auto HDR in Glass settings for action. The underlying stack takes about two seconds and moving subjects may ghost. Rapid queued shots and direct engine calls bypass the new shutter decision.

On a fixed backlit scene, run the installed checks with adb shell am instrument -w -e test hdrStocks studio.checks/.OpticsRun. This saves six photos and checks bracket progression and reset. Confirm six GPU stack finish messages for four merged frames in the S24FilmVulkan log. All six completed on the S24+. Two Samsung Photo references bracketed the HDR tests. One JPEG per stock per version, using the preceding section's crops.

| Stock | Window ≥245 % before / HDR | Wood mean before / HDR | Window edge contrast before / HDR | Wood high-frequency RMS before / HDR |
| --- | --- | --- | --- | --- |
| Ektar 100 | 12.14 / 5.30 | 52.91 / 64.95 | 7.69 / 10.86 | 6.12 / 1.34 |
| Eterna 250D | 0 / 0.13 | 34.09 / 45.88 | 4.67 / 11.15 | 8.26 / 2.04 |
| Vision3 500T | 0 / 0.01 | 55.63 / 65.20 | 4.74 / 10.55 | 11.77 / 1.90 |
| Velvia 50 | 35.94 / 35.73 | 53.46 / 69.84 | 6.13 / 10.81 | 5.76 / 0.57 |
| Tri-X 400 | 0.04 / 0.88 | 69.47 / 76.65 | 4.93 / 10.63 | 5.09 / 1.81 |
| Portra 400 | 13.84 / 5.06 | 60.01 / 65.68 | 6.27 / 12.07 | 7.31 / 1.46 |
| Samsung earlier / repeat | 16.52 / 16.85 | 68.84 / 67.98 | 19.61 / 19.37 | 3.21 / 3.32 |

Wood variation uses the standard deviation of horizontal grayscale differences divided by sqrt(2) in x 260–479, y 1360–1619. Grain, texture, sharpness and noise all affect it. The result may include smoothing. Lighting varied. Samsung retained stronger foliage color and edge contrast. Median shutter-to-roll time increased from 1.13 to 3.25 s. Battery temperature reached 39 °C. Handheld motion, other devices and sustained thermal performance remain unverified.
