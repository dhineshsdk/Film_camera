# Magix photography development

This folder contains the Studio 8.3.0 Java overrides, Android packaging tools and regression tests. The parent repository also contains an earlier Camera2/Vulkan codebase. Treat it as a separate implementation until native interfaces and image output have been compared. The Studio build does not compile those native sources.

## Neutral photo

In Glass Photo, tap the film name and choose Neutral. Shoot a rear 1× JPEG with automatic metering, tap focus and no Studio film effects. Tap Film to return to your stock. On supported cameras, tap Standard beside the shutter to try Balanced. It remembers your last successful selection. Balanced lifts shadows and compresses bright tones in a single frame. Preview brightness is approximate. Tap Balanced to select Fusion for a steady scene. Fusion estimates small whole-frame shifts and combines three frames where they agree and preserves the first frame in regions with large differences. On supported manual-sensor cameras, tap Fusion to select HDR. It combines three regular exposures with one shorter exposure for bright subjects. The result is an SDR JPEG. Tap HDR to return to Standard. When HDR is unavailable, Fusion cycles directly to Standard.

Automatic Film and processed Neutral photos share light, exposure headroom and noise thresholds. Standard stays on the camera JPEG path. Neutral reduces preview frame rate when idle on supported devices. The first shot after idling can take longer. Fusion falls back to a single processed frame at moderate Android thermal pressure or a reported battery temperature of 40.5 °C or above.

Studio 8.2.7 resets tap metering after 3.5 seconds by explicitly sending zero-weight AF and AE regions. Processed Neutral modes sample the preview for bright windows and dark interiors. HDR uses a shorter highlight frame and blends aligned color in bright areas. See the daylight results in docs/Photography-01.md.

## Adaptive Film daylight

In automatic Photo, enable adaptive exposure and JPEG processing for any stock. Bright windows with a darker interior can activate RAW highlight protection. Studio meters before the original stock grade and uses the graded black level and median to lift shadows on the JPEG master. The finder approximates the shadow lift. In Glass and Hybrid, the photo shutter automatically requests a native four-frame Film bracket on qualifying backlit scenes. Hold still for about two seconds. Disable Auto HDR in Glass settings for the faster protected single exposure. HDR requires adaptive exposure, a fresh sensor sample, an idle capture queue and thermal headroom. This path uses the Film sensor and renderer, separately from the four-frame Neutral HDR mode. Manual ISO or shutter, EV compensation, push, tap metering, exposure lock, video and stacks bypass the new adjustment.

## Local build

Use PowerShell 7 on Windows with Python 3, NumPy, JDK 21 and Android API 34. From this folder run `./build.ps1`. The build accepts -Sdk and -Jdk or uses the local tool cache in the repository root. The cached layout is .build_cache/android-14 for Android build tools, .build_cache/android-34/android.jar and .build_cache/jdk21*/bin for Java.

The original Hyperion 7.0 APK must be supplied privately at local/Hyperion-7.0.apk. The SHA-256 pin is checked by package.py. Packaging preserves the native libraries and original DEX, adds Studio overrides and generates film assets. For an in-place update use the existing local/studio.keystore. Without it the script generates a new development key that cannot update existing installs signed by a different key.

Run `./checks/offline.ps1` after building on the development PC. The full suite uses the cached layout above plus local/reference/WavefrontOpticsConfig.java, local/Film-audit.csv and private historical regression data in local/run and local/ui-v8-evidence. These checks do not capture photos. The separate Android instrumentation in checks can use the physical camera and save media.

## Development order

1. Establish a neutral camera baseline and compare exposure, color, focus, dynamic range, capture latency and preview accuracy with Samsung Photo.
2. Measure low-light capture and motion before adding frame fusion and denoising.
3. Calibrate film response and lens rendering against the neutral master.
4. Optimize responsiveness and heat, then revisit the UI. Track latency and thermal regressions at every step. Video work is deferred.

Keep local captures, device traces, APKs, signing material and generated files outside Git.

[Read the neutral capture audit and reproduction steps](docs/Photography-01.md).

[Read the native Film engine audit and rebuild decisions](docs/Native-engine-audit.md).
