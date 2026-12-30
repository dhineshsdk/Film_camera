# JPEG assembly, idle RAW and Vulkan validation

This lab candidate leaves Studio intact. LabDex checks the pinned engine and the count of rewrites. The control flag restores the old JPEG array path as well as the original finish and scheduling. Use -OriginalJpeg alone to compare packaging with the same scheduler and finish.

## Save

The original saver calls Bitmap.compress at quality 98, expands a 2 MiB stream, materializes it, then copies it into and out of a second stream to add EXIF. JpegBlocks captures encoder output in 256 KiB blocks, retaining at most 2 MiB per worker for reuse. The original metadata builder gets the SOI and first APP0 segment, or six bytes if APP0 is absent. Its pinned implementation reads only that header and copies subsequent bytes. The lab joins the resulting prefix and unchanged remaining bytes into a single final array for the original MediaStore and file writers. Malformed headers use the complete input. The gain map, encoder settings, orientation, publication order and queue ownership stay unchanged. Recheck the metadata builder before changing the pinned base.

Two desktop runs each reconstructed 53 files totaling 305,167,604 bytes with no mismatches. The replay removes each actual first EXIF segment and uses it in a stand-in for the Android builder. It exercises stream assembly with 4096-byte writes and compares every output byte. It also checks 48 synthetic boundary cases. Median assembly times were 5.22 to 2.02 ms and 5.61 to 2.09 ms. These figures exclude compression, Android metadata generation and storage. The earlier 508 ms Android encode-and-write interval cannot be converted into a new phone estimate from these measurements.

The LabJpeg log records bitmapEncodeMs and jpegPackMs via profile.py. Bitmap timing starts after the stream constructor and includes the encoder writes. Packaging includes the original EXIF builder. Check output size and compare elapsed save time including storage on the phone.

## RAW and heat

The previous phone trace rejected the direct DMA-BUF attempt. A RAW_SENSOR hardware buffer with usage 0x20003 cannot simply be declared a Vulkan BLOB data buffer. See the [Android hardware buffer rules](https://docs.vulkan.org/spec/latest/chapters/memory.html). No source-compatible replacement for the pinned renderer is available. The APK retains its existing cached upload. No zero-copy fix is claimed.

In the independent diagnostic, unsupported or misaligned host import now takes a coherent mapped staging path with a full GPU copy and byte comparison. Stage 10 is staging success, stage 9 is host import success. On Windows the diagnostic forces staging for JVM memory. Four recorded planes of 24,969,600 bytes each passed the desktop Vulkan round trip, including the 384-byte tail. Android driver behavior needs separate validation.

After sustained eligible idle (12 seconds or more), the lab requests at most approximately 12, 8 or 6 frames/s at cool, warm or hotter stages. The previous targets were 16, 10 and 8. A longer sensor minimum is preserved. Interaction, shutter request, video and active stacks bypass the new slowdown. This reduces requested work before the upload. A less fluid idle finder is expected. Sensor cadence, wake latency, exposure and actual sustained temperature still need measurements.

## Reproduce offline

From Hyperion, use the project's JDK 21, Zig, Android tools and pinned studio inputs. Use a fresh output directory and keep local captures private.

```powershell
$out="build/jpeg"
./checks/rawlab/build.ps1 -out $out
$jdk=(Resolve-Path ../.build_cache/jdk21*).Path
& "$jdk/bin/javac.exe" --release 17 -cp "$out/classes" -d "$out/tests" checks/rawlab/JpegReplay.java
$images=Get-ChildItem local/rawlab/*/shot*.jpg | ForEach-Object FullName
& "$jdk/bin/java.exe" -Xmx512m -cp "$out/classes;$out/tests" com.s24film.camera.JpegReplay @images
$raw=Get-ChildItem local/rawlab/*/shot*.raw | ForEach-Object FullName
./checks/rawlab/replay-vulkan.ps1 -Out $out -Frames $raw
./checks/rawlab/replay-finish.ps1 -Out $out
```

The desktop Vulkan test has a separate classpath because its JNI entry point shares the Android adapter name. Do not package the test classes.
