# RAW Lab processing candidate

The production APK stays unchanged. The lab builds two replacements from the existing engine sources with prepare.py. LabDex checks primary interfaces and rejects extra definitions. The third DEX supplies the adjusted ShadowFinish and PreviewBudget. Existing overrides in the first two DEX files keep their original precedence.

## Scope

The automatic film shadow finish uses the original lookup table, ISO policy and aligned finder chroma. The native kernel gates luma and chroma separately using horizontal, vertical and diagonal contrast. It uses a thread-local direct scratch buffer of 24 bytes per column (73,440 bytes at width 3060). JNI copies rows without pinning an entire frame. The Java finish remains available if the native library or scratch allocation is unavailable. Manual controls, highlight protection via FilmTone, neutral capture, the Vulkan master, gain map, encoder quality and publication path are unchanged.

At governor samples eligible for preview reduction, the candidate caps live burst at two for 900 ms after the shadow finish starts, extending to 3.2 s during repeated use within four seconds. Warm or idle samples cap it at one and space out depth and scopes. Normal cool Apex is exempt. The existing 1.5 s governor tick can miss a single short save. These changes reduce requested preview work and may increase finder noise. GPU time and battery impact require on-device measurement. The native Vulkan import fallback remains in use.

## Offline verification

Build from Hyperion with the dependencies in Queued-HDR.md. Select an empty output folder. Use only the original fixed-scene, 3060 by 4080 Portra400 RGBA exports at ISO 400 and 21.137 ms for this particular benchmark.

```powershell
./checks/rawlab/build.ps1 -out build/processing
$frames = Get-ChildItem local/rawlab/quality/*.native,local/rawlab/repeat/*.native | ForEach-Object FullName
./checks/rawlab/replay-finish.ps1 -Out build/processing -Frames $frames
```

Omit -Frames for synthetic checks. The replay alternates Java and Windows JNI, two warmups and five timed passes per method and input. Input copies and file writes are outside the timer. No earlier finder image was recorded, so temporal color uses synthetic coverage only. The desktop JVM and compiler differ from Android ARM64. Results are for the finish alone.

| Input | Java ms | Native ms | Cabinet luma variation | Fabric luma variation |
|---|---:|---:|---:|---:|
| Single A | 272.66 | 225.85 | 1.732 to 1.339 | 9.548 to 9.562 |
| HDR A | 273.99 | 225.79 | 0.504 to 0.452 | 8.057 to 8.080 |
| Single B | 273.24 | 225.36 | 1.752 to 1.358 | 9.575 to 9.589 |
| HDR B | 276.48 | 227.68 | 0.497 to 0.440 | 7.670 to 7.696 |

Variation is the standard deviation of horizontal differences divided by the square root of two. It includes grain and scene texture. Cabinet mean moved by less than 0.09 on the 8-bit scale. Red-minus-green variation fell on singles and increased about 0.01 on HDR. The synthetic alternating stripes retained 9 levels of contrast versus 5 and flat standard deviation fell from 1.469 to 0.904. Tests cover alpha, neutral color, odd widths, temporal alignment and preview cooldown. The contact sheet shows cabinet, fabric, wall and lettering.

## Phone validation still pending

Use -Control for original scheduling and original finish, -OriginalFinish for queued scheduling with the old finish and preview policy, and neither for the full candidate. Confirm finishPath is native on eligible shots. Alternate order at matched battery temperature and brightness. Compare finish, encode and write, total latency, finder response, master GPU timing and temperature over equal durations. Include motion, low light, HDR display viewing and interacting with the finder while saving. Export runs add file I/O and should be separate from timing runs.
