package com.s24film.camera;

import android.util.AtomicFile;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Private edit instructions only. Source pixels and exported copies never share a recipe. */
final class PhotoEditRecipe {
    static final int VERSION = 1;
    static final int MAX_BYTES = 8192;
    // Process-wide ordering, independent of any editor's expensive render/export queue.
    // A close flush is queued before the next editor's load, even across Activity instances.
    static final java.util.concurrent.ScheduledExecutorService IO =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r, "PhotoRecipeIO");
                thread.setDaemon(true);
                return thread;
            });

    /** Called only from a background worker; never waits for image rendering or UI work. */
    static Loaded loadOrdered(File filesDir, File source) throws Exception {
        return IO.submit(() -> load(filesDir, source)).get();
    }
    static final class Loaded {
        final DarkroomProcessor.Params params;
        final boolean writable;
        final String notice;
        Loaded(DarkroomProcessor.Params p, boolean writable, String notice) {
            this.params = p; this.writable = writable; this.notice = notice;
        }
    }

    private static String identity(File source) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                source.getCanonicalPath().getBytes(StandardCharsets.UTF_8));
        StringBuilder key = new StringBuilder();
        for (byte b : digest) key.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return key.toString();
    }

    static AtomicFile location(File filesDir, File source) throws Exception {
        return new AtomicFile(new File(new File(filesDir, "photo-edits"), identity(source) + ".json"));
    }

    static synchronized Loaded load(File filesDir, File source) {
        DarkroomProcessor.Params defaults = new DarkroomProcessor.Params();
        if (!source.isFile()) return new Loaded(defaults, false, "Cannot open photo");
        try {
            AtomicFile storage = location(filesDir, source);
            if (!storage.getBaseFile().exists() && !new File(storage.getBaseFile() + ".bak").exists())
                return new Loaded(defaults, true, null);
            byte[] bytes;
            try (java.io.FileInputStream in = storage.openRead();
                 java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                byte[] chunk = new byte[1024]; int n;
                while ((n = in.read(chunk)) != -1) {
                    if (out.size() + n > MAX_BYTES) throw new IOException("Recipe too large");
                    out.write(chunk, 0, n);
                }
                bytes = out.toByteArray();
            }
            JSONObject json = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            // Never overwrite settings created by a newer app, including on Reset.
            if (schemaVersion(json) > VERSION)
                return new Loaded(defaults, false, "These edits need a newer app. You can still export a copy.");
            if (!identity(source).equals(json.getString("source"))) throw new JSONException("Wrong source");
            if (json.getLong("length") != source.length() || json.getLong("modified") != source.lastModified())
                return new Loaded(defaults, true, "Photo changed; starting with original settings");
            return new Loaded(decode(json), true, null);
        } catch (Exception e) {
            return new Loaded(defaults, true, "Could not restore edits; starting with original settings");
        }
    }

    static synchronized void save(File filesDir, File source, DarkroomProcessor.Params p) throws Exception {
        if (!source.isFile()) throw new IOException("Source missing");
        // Check again on disk so an older editor cannot overwrite a newer recipe.
        if (!load(filesDir, source).writable) throw new IOException("Recipe is read-only");
        JSONObject json = encode(p);
        json.put("source", identity(source));
        json.put("length", source.length()); json.put("modified", source.lastModified());
        byte[] bytes = json.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IOException("Recipe too large");
        AtomicFile storage = location(filesDir, source);
        File dir = storage.getBaseFile().getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create edit directory");
        FileOutputStream out = null;
        try {
            out = storage.startWrite(); out.write(bytes); storage.finishWrite(out);
        } catch (Exception e) {
            if (out != null) storage.failWrite(out);
            throw e;
        }
    }

    static JSONObject encode(DarkroomProcessor.Params p) throws JSONException {
        JSONObject j = new JSONObject();
        j.put("version", VERSION);
        j.put("ev", p.ev); j.put("contrast", p.contrast); j.put("sat", p.sat);
        j.put("warmth", p.warmth); j.put("tint", p.tint); j.put("fade", p.fade);
        j.put("vignette", p.vignette); j.put("grain", p.grain); j.put("mono", p.mono);
        j.put("rot", p.rot); j.put("crop", p.crop); j.put("depthPreset", p.depthPreset);
        j.put("lightX", p.lightX); j.put("lightY", p.lightY); j.put("lightZ", p.lightZ);
        j.put("lightEv", p.lightEv); j.put("rimPower", p.rimPower); j.put("depthArtMix", p.depthArtMix);
        // Validate snapshots before publishing them, too.
        decode(j);
        return j;
    }

    static DarkroomProcessor.Params decode(JSONObject j) throws JSONException {
        if (schemaVersion(j) != VERSION) throw new JSONException("Unsupported version");
        DarkroomProcessor.Params p = new DarkroomProcessor.Params();
        p.ev = number(j, "ev", -1, 1); p.contrast = number(j, "contrast", -1, 1);
        p.sat = number(j, "sat", -1, 1); p.warmth = number(j, "warmth", -1, 1);
        p.tint = number(j, "tint", -1, 1); p.fade = number(j, "fade", 0, 1);
        p.vignette = number(j, "vignette", 0, 1); p.grain = number(j, "grain", 0, 1);
        Object mono = j.get("mono");
        if (!(mono instanceof Boolean)) throw new JSONException("Invalid mono");
        p.mono = (Boolean) mono;
        p.rot = integer(j, "rot", 0, 3); p.crop = integer(j, "crop", 0, DarkroomProcessor.CROP_NAMES.length - 1);
        p.depthPreset = integer(j, "depthPreset", 0, 15);
        p.lightX = number(j, "lightX", 0.02f, 0.98f); p.lightY = number(j, "lightY", 0.02f, 0.98f);
        p.lightZ = number(j, "lightZ", 0, 1); p.lightEv = number(j, "lightEv", -3, 3);
        p.rimPower = number(j, "rimPower", 0.5f, 5); p.depthArtMix = number(j, "depthArtMix", 0, 1);
        return p;
    }

    private static float number(JSONObject j, String key, float min, float max) throws JSONException {
        Object raw = j.get(key);
        if (!(raw instanceof Number)) throw new JSONException("Invalid " + key);
        double v = ((Number) raw).doubleValue();
        if (Double.isNaN(v) || Double.isInfinite(v) || v < min || v > max) throw new JSONException("Invalid " + key);
        return (float) v;
    }

    private static int integer(JSONObject j, String key, int min, int max) throws JSONException {
        Object raw = j.get(key);
        if (!(raw instanceof Number)) throw new JSONException("Invalid " + key);
        double v = ((Number) raw).doubleValue();
        if (v < min || v > max || v != Math.rint(v)) throw new JSONException("Invalid " + key);
        return (int) v;
    }

    private static int schemaVersion(JSONObject j) throws JSONException {
        Object raw = j.get("version");
        if (!(raw instanceof Number)) throw new JSONException("Invalid version");
        double value = ((Number) raw).doubleValue();
        if (value < 1 || value > Integer.MAX_VALUE || value != Math.rint(value))
            throw new JSONException("Invalid version");
        return (int) value;
    }
}
