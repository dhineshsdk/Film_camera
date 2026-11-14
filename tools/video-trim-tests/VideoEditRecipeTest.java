package com.s24film.camera;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.*;

public final class VideoEditRecipeTest {
    private static int checks;
    private interface Attempt { void run() throws Exception; }
    private static void check(boolean pass, String message) {
        checks++;
        if (!pass) throw new AssertionError(message);
    }
    private static void invalid(JSONObject valid, String field, Object value) throws Exception {
        JSONObject changed = new JSONObject(valid.toString()); changed.put(field, value);
        boolean rejected = false;
        try { VideoEditRecipe.decode(changed); } catch (JSONException e) { rejected = true; }
        check(rejected, "Accepted invalid " + field + "=" + value);
    }
    private static void rejected(Attempt action, String message) throws Exception {
        boolean rejected = false;
        try { action.run(); } catch (IOException e) { rejected = true; }
        check(rejected, message);
    }
    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory(new File(args[0]).toPath(), "video-settings-");
        try {
            File source = temp.resolve("clip.mp4").toFile(), files = temp.resolve("private").toFile();
            byte[] original = {1, 2, 3, 4}; Files.write(source.toPath(), original);
            long length = source.length(), modified = source.lastModified(), duration = 10000000;
            VideoEditRecipe.Selection selection = new VideoEditRecipe.Selection(1200000, 8400000, duration, false);
            JSONObject json = VideoEditRecipe.encode(selection);
            check(selection.same(VideoEditRecipe.decode(new JSONObject(json.toString()))), "Schema roundtrip");
            invalid(json, "version", 2); invalid(json, "version", "1"); invalid(json, "version", 1.5);
            invalid(json, "startUs", -1); invalid(json, "startUs", 1.5); invalid(json, "startUs", "1200000");
            invalid(json, "endUs", 1200000); invalid(json, "endUs", duration + 1);
            invalid(json, "durationUs", 0); invalid(json, "durationUs", VideoEditRecipe.MAX_DURATION_US + 1);
            invalid(json, "keepAudio", "false"); invalid(json, "keepAudio", 0);
            JSONObject missing = new JSONObject(json.toString()); missing.remove("keepAudio");
            boolean incomplete = false;
            try { VideoEditRecipe.decode(missing); } catch (JSONException e) { incomplete = true; }
            check(incomplete, "Incomplete schema accepted");

            VideoEditRecipe.Loaded loaded = VideoEditRecipe.load(files, source, duration);
            check(loaded.selection.startUs == 0 && loaded.selection.endUs == duration && loaded.selection.keepAudio,
                    "Default must be whole clip with sound on");
            VideoEditRecipe.save(files, source, length, modified, selection);
            loaded = VideoEditRecipe.load(files, source, duration);
            check(loaded.writable && loaded.notice == null && loaded.selection.same(selection), "Disk roundtrip");
            check(Arrays.equals(original, Files.readAllBytes(source.toPath())), "Source modified");
            check(VideoEditRecipe.location(files, source).getBaseFile().equals(
                    VideoEditRecipe.location(files, new File(source.getParentFile(), "./clip.mp4")).getBaseFile()), "Canonical source differs");
            File copy = temp.resolve("clip_trim_copy.mp4").toFile(); Files.write(copy.toPath(), original);
            check(VideoEditRecipe.load(files, copy, duration).selection.keepAudio, "Export inherited mute");

            File recipe = VideoEditRecipe.location(files, source).getBaseFile();
            byte[] saved = Files.readAllBytes(recipe.toPath());
            JSONObject future = new JSONObject(new String(saved, StandardCharsets.UTF_8)); future.put("version", 2);
            byte[] futureBytes = future.toString().getBytes(StandardCharsets.UTF_8);
            Files.write(recipe.toPath(), futureBytes);
            check(!VideoEditRecipe.load(files, source, duration).writable, "Future version writable");
            rejected(() -> VideoEditRecipe.save(files, source, length, modified, selection), "Overwrote future version");
            check(Arrays.equals(futureBytes, Files.readAllBytes(recipe.toPath())), "Future bytes changed");
            Files.write(recipe.toPath(), new byte[VideoEditRecipe.MAX_BYTES + 1]);
            check(!VideoEditRecipe.load(files, source, duration).writable, "Unbounded settings accepted");
            Files.write(recipe.toPath(), "{broken".getBytes(StandardCharsets.UTF_8));
            loaded = VideoEditRecipe.load(files, source, duration);
            check(loaded.writable && loaded.notice != null && loaded.selection.keepAudio, "Corrupt recipe did not default");
            Files.write(recipe.toPath(), saved);
            check(VideoEditRecipe.load(files, source, duration + 1).selection.startUs == 0, "Duration mismatch reused range");
            Files.write(source.toPath(), new byte[]{8});
            check(VideoEditRecipe.load(files, source, duration).selection.startUs == 0, "Changed source reused settings");
            rejected(() -> VideoEditRecipe.save(files, source, length, modified, selection), "Stale editor saved onto changed clip");
            check(Arrays.equals(saved, Files.readAllBytes(recipe.toPath())), "Stale save changed settings");
            File missingSource = temp.resolve("missing.mp4").toFile();
            check(!VideoEditRecipe.load(files, missingSource, duration).writable, "Missing source writable");

            // Queue a close flush before a reopen load, independent of a blocked export worker.
            Files.write(source.toPath(), original);
            long newModified = source.lastModified();
            VideoEditRecipe.Selection newer = new VideoEditRecipe.Selection(2000000, 7000000, duration, true);
            CountDownLatch blocked = new CountDownLatch(1), release = new CountDownLatch(1);
            PhotoEditRecipe.IO.execute(() -> {
                blocked.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            check(blocked.await(5, TimeUnit.SECONDS), "Ordered queue did not start");
            java.util.concurrent.Future<?> flush = PhotoEditRecipe.IO.submit(() -> {
                try { VideoEditRecipe.save(files, source, source.length(), newModified, newer); }
                catch (Exception e) { throw new RuntimeException(e); }
            });
            java.util.concurrent.ExecutorService opener = java.util.concurrent.Executors.newSingleThreadExecutor();
            try {
                java.util.concurrent.Future<VideoEditRecipe.Loaded> reopen = opener.submit(() -> VideoEditRecipe.loadOrdered(files, source, duration));
                release.countDown(); flush.get(5, TimeUnit.SECONDS);
                check(reopen.get(5, TimeUnit.SECONDS).selection.same(newer), "Reopen raced the close flush");
            } finally { release.countDown(); opener.shutdownNow(); }

            for (int request = 0; request < 2; request++)
                for (int track = 0; track < 2; track++)
                    for (int samples = 0; samples < 2; samples++)
                        check(VideoTrimExporter.includeAudio(request == 1, track == 1, samples == 1)
                                == (request == 1 && track == 1 && samples == 1), "Audio inclusion policy changed");
            check(!VideoTrimExporter.includeAudio(false, true, true), "Explicit mute kept audio");
            System.out.println("Video edit settings checks passed: " + checks);
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(temp)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.delete(path); } catch (IOException e) { throw new RuntimeException(e); }
                });
            }
        }
    }
}
