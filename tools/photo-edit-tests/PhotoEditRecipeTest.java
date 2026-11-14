package com.s24film.camera;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import org.json.*;

/** Host regression checks against production recipe code and Android-compatible org.json. */
public final class PhotoEditRecipeTest {
    private static int checks;
    private static void check(boolean pass, String message) {
        checks++;
        if (!pass) throw new AssertionError(message);
    }
    private static void invalid(JSONObject j, String field, Object value) throws Exception {
        JSONObject changed = new JSONObject(j.toString()); changed.put(field, value);
        boolean rejected = false;
        try { PhotoEditRecipe.decode(changed); } catch (JSONException expected) { rejected = true; }
        check(rejected, "Accepted invalid " + field + ": " + value);
    }
    private static void geometry() {
        check(Arrays.equals(DarkroomProcessor.geometryBounds(3000, 4000, 0, 2), new int[]{0, 125, 3000, 3750}),
                "Portrait 4:5 became landscape");
        check(Arrays.equals(DarkroomProcessor.geometryBounds(4000, 3000, 0, 2), new int[]{125, 0, 3750, 3000}),
                "Landscape 4:5 did not adapt to 5:4");
        check(Arrays.equals(DarkroomProcessor.geometryBounds(4000, 3000, 1, 2), new int[]{0, 125, 3000, 3750}),
                "Crop orientation ignored rotation");
        check(Arrays.equals(DarkroomProcessor.geometryBounds(1000, 1000, 0, 2), new int[]{100, 0, 800, 1000}),
                "Square source did not use literal 4:5");
        double[] ratios = {0, 1, 4d / 5d, 3d / 2d, 16d / 9d};
        for (int[] source : new int[][]{{3000, 4000}, {4000, 3000}, {1000, 1000}, {4031, 3023}, {1, 1}, {1, 19}, {19, 1}}) {
            for (int rotation = 0; rotation < 4; rotation++) {
                int w = (rotation & 1) == 0 ? source[0] : source[1];
                int h = (rotation & 1) == 0 ? source[1] : source[0];
                for (int crop = 0; crop < ratios.length; crop++) {
                    int[] b = DarkroomProcessor.geometryBounds(source[0], source[1], rotation, crop);
                    check(b[0] >= 0 && b[1] >= 0 && b[2] > 0 && b[3] > 0
                            && b[0] + b[2] <= w && b[1] + b[3] <= h, "Crop outside rotated source");
                    check(Math.abs((w - b[2]) - 2 * b[0]) <= 1 && Math.abs((h - b[3]) - 2 * b[1]) <= 1,
                            "Crop not centred");
                    if (crop == 0) {
                        check(Arrays.equals(b, new int[]{0, 0, w, h}), "Original discarded pixels after rotation");
                    } else {
                        double ratio = ratios[crop];
                        if (h > w) ratio = Math.min(ratio, 1 / ratio);
                        else if (w > h) ratio = Math.max(ratio, 1 / ratio);
                        check(Math.abs(b[2] - b[3] * ratio) <= Math.max(1, ratio) + 0.001,
                                "Crop ratio differs by more than pixel rounding");
                        if (w != h && crop != 1) check(w > h ? b[2] >= b[3] : b[2] <= b[3],
                                "Crop changed rotated frame orientation");
                    }
                }
            }
        }
    }
    public static void main(String[] args) throws Exception {
        geometry();
        File root = Files.createTempDirectory("photo-recipe-test-").toFile();
        try {
            File source = new File(root, "original.jpg");
            byte[] original = {1, 4, 9, 16}; Files.write(source.toPath(), original);
            File privateDir = new File(root, "private");
            DarkroomProcessor.Params p = new DarkroomProcessor.Params();
            p.ev = -1; p.contrast = 1; p.sat = -0.5f; p.warmth = 0.25f; p.tint = -0.75f;
            p.fade = 1; p.vignette = 0.4f; p.grain = 0.6f; p.mono = true;
            p.rot = 3; p.crop = 4; p.depthPreset = 15;
            p.lightX = 0.02f; p.lightY = 0.98f; p.lightZ = 1; p.lightEv = -3;
            p.rimPower = 5; p.depthArtMix = 0.3f;
            JSONObject json = PhotoEditRecipe.encode(p);
            JSONObject roundTrip = PhotoEditRecipe.encode(PhotoEditRecipe.decode(new JSONObject(json.toString())));
            java.util.Iterator<String> keys = json.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                check(json.get(key).toString().equals(roundTrip.get(key).toString()), "Roundtrip " + key);
            }
            for (String key : new String[]{"ev", "contrast", "sat", "warmth", "tint"}) {
                invalid(json, key, -1.01); invalid(json, key, 1.01); invalid(json, key, "0.5");
            }
            for (String key : new String[]{"fade", "vignette", "grain", "lightZ", "depthArtMix"}) {
                invalid(json, key, -0.01); invalid(json, key, 1.01);
            }
            invalid(json, "rot", 0.5); invalid(json, "rot", 4); invalid(json, "crop", 5);
            invalid(json, "depthPreset", 16); invalid(json, "mono", "true");
            invalid(json, "lightX", 0); invalid(json, "lightY", 1); invalid(json, "lightEv", 3.01);
            invalid(json, "rimPower", 0.49); invalid(json, "rimPower", 5.01);
            invalid(json, "version", 1.5); invalid(json, "version", "1"); invalid(json, "version", 2);
            JSONObject missing = new JSONObject(json.toString()); missing.remove("grain");
            boolean rejected = false;
            try { PhotoEditRecipe.decode(missing); } catch (JSONException e) { rejected = true; }
            check(rejected, "Missing field accepted");

            PhotoEditRecipe.save(privateDir, source, p);
            PhotoEditRecipe.Loaded loaded = PhotoEditRecipe.load(privateDir, source);
            check(loaded.writable && loaded.notice == null && loaded.params.mono && loaded.params.crop == 4
                    && loaded.params.lightEv == -3 && loaded.params.depthPreset == 15, "Disk roundtrip");
            check(Arrays.equals(original, Files.readAllBytes(source.toPath())), "Original modified");
            File alias = new File(root, "./original.jpg");
            check(PhotoEditRecipe.location(privateDir, source).getBaseFile().equals(
                    PhotoEditRecipe.location(privateDir, alias).getBaseFile()), "Canonical identity differs");
            File exported = new File(root, "original_ed.jpg"); Files.write(exported.toPath(), original);
            check(PhotoEditRecipe.load(privateDir, exported).params.crop == 0, "Export inherited edits");

            // Closing an editor queues persistence independently of its blocked image worker.
            java.util.concurrent.ExecutorService render = java.util.concurrent.Executors.newSingleThreadExecutor();
            java.util.concurrent.ExecutorService reopen = java.util.concurrent.Executors.newSingleThreadExecutor();
            java.util.concurrent.CountDownLatch releaseRender = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch renderStarted = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch releaseIO = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch ioStarted = new java.util.concurrent.CountDownLatch(1);
            try {
                render.submit(() -> { renderStarted.countDown(); releaseRender.await(); return null; });
                check(renderStarted.await(5, java.util.concurrent.TimeUnit.SECONDS), "Render did not start");
                PhotoEditRecipe.IO.submit(() -> { ioStarted.countDown(); releaseIO.await(); return null; });
                check(ioStarted.await(5, java.util.concurrent.TimeUnit.SECONDS), "Recipe IO did not start");
                DarkroomProcessor.Params closed = p.copy(); closed.ev = 0.75f;
                java.util.concurrent.Future<?> flush = PhotoEditRecipe.IO.submit(() -> {
                    PhotoEditRecipe.save(privateDir, source, closed); return null;
                });
                java.util.concurrent.Future<PhotoEditRecipe.Loaded> reopened = reopen.submit(
                        () -> PhotoEditRecipe.loadOrdered(privateDir, source));
                releaseIO.countDown();
                flush.get(5, java.util.concurrent.TimeUnit.SECONDS);
                check(reopened.get(5, java.util.concurrent.TimeUnit.SECONDS).params.ev == 0.75f,
                        "Reopened editor missed queued close flush");
                check(releaseRender.getCount() == 1, "Recipe IO waited for render/export");
                DarkroomProcessor.Params latest = p.copy(); latest.ev = -0.25f;
                PhotoEditRecipe.IO.submit(() -> { PhotoEditRecipe.save(privateDir, source, latest); return null; })
                        .get(5, java.util.concurrent.TimeUnit.SECONDS);
                check(PhotoEditRecipe.loadOrdered(privateDir, source).params.ev == -0.25f,
                        "Later editor changes lost");
            } finally {
                releaseIO.countDown(); releaseRender.countDown();
                render.shutdownNow(); reopen.shutdownNow();
            }

            // AtomicFile's .new staging file must never be shared by concurrent writers.
            java.util.concurrent.ExecutorService writers = java.util.concurrent.Executors.newFixedThreadPool(4);
            try {
                java.util.List<java.util.concurrent.Future<?>> writes = new java.util.ArrayList<>();
                for (int writer = 0; writer < 4; writer++) {
                    final int index = writer;
                    writes.add(writers.submit(() -> {
                        for (int edit = 0; edit < 10; edit++) {
                            DarkroomProcessor.Params snapshot = new DarkroomProcessor.Params();
                            snapshot.ev = index / 4f;
                            PhotoEditRecipe.save(privateDir, source, snapshot);
                            PhotoEditRecipe.Loaded seen = PhotoEditRecipe.load(privateDir, source);
                            if (seen.notice != null || !seen.writable) throw new AssertionError("Concurrent recipe corruption");
                        }
                        return null;
                    }));
                }
                for (java.util.concurrent.Future<?> write : writes) write.get(10, java.util.concurrent.TimeUnit.SECONDS);
                check(PhotoEditRecipe.loadOrdered(privateDir, source).notice == null, "Concurrent recipe writes failed");
            } finally {
                writers.shutdownNow();
            }

            check(PhotoDecodeSize.sample(8176, 6132, 4096) == 2, "50MP export decoded at full size");
            check(PhotoDecodeSize.sample(4097, 3000, 4096) == 2, "Just-over-limit image not sampled");
            check(PhotoDecodeSize.sample(4096, 3000, 4096) == 1, "Exact-limit image sampled unnecessarily");
            check(PhotoDecodeSize.sample(6132, 8176, 1400) == 8, "Portrait preview not bounded");
            int[] fit = PhotoDecodeSize.fit(4097, 3073, 4096);
            check(fit[0] == 4096 && fit[1] <= 3073, "Codec remainder not scaled below cap");
            int[] small = PhotoDecodeSize.fit(320, 240, 4096);
            check(small[0] == 320 && small[1] == 240, "Small image upscaled");
            for (int width : new int[]{1, 1400, 4096, 4097, 8176, 16353}) {
                for (int limit : new int[]{1, 1400, 4096}) {
                    int sample = PhotoDecodeSize.sample(width, width / 2 + 1, limit);
                    check((sample & (sample - 1)) == 0, "Non-power-of-two sample");
                    check(((long) Math.max(width, width / 2 + 1) + sample - 1) / sample <= limit,
                            "Sample exceeds decode cap");
                }
            }

            File recipe = PhotoEditRecipe.location(privateDir, source).getBaseFile();
            byte[] valid = Files.readAllBytes(recipe.toPath());
            p.grain = 2;
            boolean saveRejected = false;
            try { PhotoEditRecipe.save(privateDir, source, p); } catch (JSONException e) { saveRejected = true; }
            check(saveRejected && Arrays.equals(valid, Files.readAllBytes(recipe.toPath())), "Invalid save damaged recipe");
            p.grain = 0.6f;
            JSONObject future = new JSONObject(new String(valid, StandardCharsets.UTF_8)); future.put("version", 2);
            byte[] futureBytes = future.toString().getBytes(StandardCharsets.UTF_8);
            Files.write(recipe.toPath(), futureBytes);
            loaded = PhotoEditRecipe.load(privateDir, source);
            check(!loaded.writable && loaded.params.crop == 0 && loaded.notice != null, "Future version handling");
            boolean protectedFuture = false;
            try { PhotoEditRecipe.save(privateDir, source, p); } catch (IOException e) { protectedFuture = true; }
            check(protectedFuture && Arrays.equals(futureBytes, Files.readAllBytes(recipe.toPath())), "Future recipe overwritten");

            Files.write(recipe.toPath(), "{broken".getBytes(StandardCharsets.UTF_8));
            loaded = PhotoEditRecipe.load(privateDir, source);
            check(loaded.writable && loaded.params.crop == 0 && loaded.notice != null, "Corruption did not reset safely");
            Files.write(recipe.toPath(), new byte[PhotoEditRecipe.MAX_BYTES + 1]);
            check(PhotoEditRecipe.load(privateDir, source).notice != null, "Oversized recipe accepted");
            Files.write(recipe.toPath(), valid);
            Files.write(source.toPath(), new byte[]{2});
            check(PhotoEditRecipe.load(privateDir, source).params.crop == 0, "Changed source inherited stale edits");
            File missingSource = new File(root, "missing.jpg");
            check(!PhotoEditRecipe.load(privateDir, missingSource).writable, "Missing source writable");
            check(!missingSource.exists(), "Missing source created");
            System.out.println("Photo edit recipe checks passed: " + checks);
        } finally {
            try (java.util.stream.Stream<java.nio.file.Path> paths = Files.walk(root.toPath())) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.delete(path); } catch (IOException e) { throw new RuntimeException(e); }
                });
            }
        }
    }
}
