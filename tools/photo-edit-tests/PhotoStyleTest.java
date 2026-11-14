package com.s24film.camera;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import org.json.*;

/** Real JSON/disk roundtrips plus a whitelist check for destination geometry and lighting. */
public final class PhotoStyleTest {
    private static int checks;
    private static void check(boolean pass, String message) {
        checks++;
        if (!pass) throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("photo-style-test-").toFile();
        try {
            boolean missing = false;
            try { PhotoStyle.load(root); } catch (IOException e) { missing = e.getMessage().contains("Copy style"); }
            check(missing, "Missing style did not explain Copy style");
            DarkroomProcessor.Params source = new DarkroomProcessor.Params();
            source.ev = .7f; source.contrast = -.5f; source.sat = .2f; source.warmth = -.3f;
            source.tint = .6f; source.fade = .4f; source.vignette = .8f; source.grain = 1; source.mono = true;
            source.crop = 4; source.rot = 3; source.depthPreset = 15; source.lightEv = -3;
            PhotoEditRecipe.IO.submit(() -> { PhotoStyle.save(root, source); return null; }).get();
            DarkroomProcessor.Params copied = PhotoEditRecipe.IO.submit(() -> PhotoStyle.load(root)).get();
            check(PhotoStyle.encode(source).toString().equals(PhotoStyle.encode(copied).toString()), "Persisted style changed");
            JSONObject encoded = PhotoStyle.encode(source);
            check(encoded.length() == 10 && !encoded.has("crop") && !encoded.has("lightEv"), "Non-style fields persisted");

            DarkroomProcessor.Params destination = new DarkroomProcessor.Params();
            destination.rot = 1; destination.crop = 2; destination.depthPreset = 9;
            destination.lightX = .11f; destination.lightY = .88f; destination.lightZ = .9f;
            destination.lightEv = 2; destination.rimPower = 4; destination.depthArtMix = .2f;
            JSONObject before = PhotoEditRecipe.encode(destination);
            PhotoStyle.apply(copied, destination);
            JSONObject after = PhotoEditRecipe.encode(destination);
            for (String key : new String[]{"rot", "crop", "depthPreset", "lightX", "lightY", "lightZ", "lightEv", "rimPower", "depthArtMix"})
                check(before.get(key).toString().equals(after.get(key).toString()), "Paste changed " + key);
            check(PhotoStyle.encode(destination).toString().equals(encoded.toString()), "Paste missed tone setting");
            check(source.rot == 3 && source.crop == 4 && source.lightEv == -3, "Copy changed source photo");

            File file = PhotoStyle.location(root).getBaseFile();
            byte[] valid = Files.readAllBytes(file.toPath());
            DarkroomProcessor.Params invalid = source.copy(); invalid.fade = 2;
            boolean rejected = false;
            try { PhotoStyle.save(root, invalid); } catch (JSONException e) { rejected = true; }
            check(rejected && Arrays.equals(valid, Files.readAllBytes(file.toPath())), "Invalid copy damaged saved style");
            rejected = false;
            try { PhotoStyle.apply(invalid, destination); } catch (JSONException e) { rejected = true; }
            check(rejected && PhotoEditRecipe.encode(destination).toString().equals(after.toString()), "Invalid paste partially changed photo");
            for (String field : new String[]{"ev", "contrast", "sat", "warmth", "tint", "fade", "vignette", "grain", "mono"}) {
                JSONObject bad = new JSONObject(encoded.toString()); bad.put(field, "invalid");
                boolean invalidField = false;
                try { PhotoStyle.decode(bad); } catch (JSONException e) { invalidField = true; }
                check(invalidField, "Accepted invalid style " + field);
                bad = new JSONObject(encoded.toString()); bad.remove(field);
                invalidField = false;
                try { PhotoStyle.decode(bad); } catch (JSONException e) { invalidField = true; }
                check(invalidField, "Accepted missing style " + field);
            }
            JSONObject future = new JSONObject(encoded.toString()); future.put("version", 2);
            byte[] futureBytes = future.toString().getBytes(StandardCharsets.UTF_8);
            Files.write(file.toPath(), futureBytes);
            boolean futureLoad = false, futureSave = false;
            try { PhotoStyle.load(root); } catch (IOException e) { futureLoad = e.getMessage().contains("newer app"); }
            try { PhotoStyle.save(root, source); } catch (IOException e) { futureSave = true; }
            check(futureLoad && futureSave && Arrays.equals(futureBytes, Files.readAllBytes(file.toPath())), "Future style overwritten");
            byte[] oversized = new byte[PhotoStyle.MAX_BYTES + 1];
            Arrays.fill(oversized, (byte) ' ');
            System.arraycopy(futureBytes, 0, oversized, 0, futureBytes.length);
            Files.write(file.toPath(), oversized);
            boolean oversizedSave = false;
            try { PhotoStyle.save(root, source); } catch (IOException e) { oversizedSave = true; }
            check(oversizedSave && Arrays.equals(oversized, Files.readAllBytes(file.toPath())), "Oversized unknown style overwritten");
            Files.write(file.toPath(), "{broken".getBytes(StandardCharsets.UTF_8));
            boolean corrupt = false;
            try { PhotoStyle.load(root); } catch (IOException e) { corrupt = true; }
            check(corrupt, "Corrupt style accepted");
            PhotoStyle.save(root, source);
            check(PhotoStyle.load(root).mono, "Explicit Copy could not repair corrupt style");
            System.out.println("Photo style checks passed: " + checks);
        } finally {
            try (java.util.stream.Stream<java.nio.file.Path> paths = Files.walk(root.toPath())) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.delete(path); } catch (IOException e) { throw new RuntimeException(e); }
                });
            }
        }
    }
}
