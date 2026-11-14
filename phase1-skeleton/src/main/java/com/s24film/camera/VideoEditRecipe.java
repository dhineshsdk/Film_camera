package com.s24film.camera;

import android.util.AtomicFile;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Private requested trim and sound settings; exported media never inherits source settings. */
final class VideoEditRecipe {
    static final int VERSION = 1, MAX_BYTES = 4096;
    static final long MAX_DURATION_US = 24L * 60 * 60 * 1000000;
    static final class Selection {
        final long startUs, endUs, durationUs;
        final boolean keepAudio;
        Selection(long startUs, long endUs, long durationUs, boolean keepAudio) {
            if (durationUs <= 0 || durationUs > MAX_DURATION_US || startUs < 0 || endUs <= startUs || endUs > durationUs)
                throw new IllegalArgumentException("Invalid trim range");
            this.startUs = startUs; this.endUs = endUs; this.durationUs = durationUs; this.keepAudio = keepAudio;
        }
        boolean same(Selection other) {
            return other != null && startUs == other.startUs && endUs == other.endUs
                    && durationUs == other.durationUs && keepAudio == other.keepAudio;
        }
    }
    static final class Loaded {
        final Selection selection;
        final boolean writable;
        final String notice;
        Loaded(Selection selection, boolean writable, String notice) {
            this.selection = selection; this.writable = writable; this.notice = notice;
        }
    }

    static Loaded loadOrdered(File filesDir, File source, long durationUs) throws Exception {
        return PhotoEditRecipe.IO.submit(() -> load(filesDir, source, durationUs)).get();
    }
    private static String identity(File source) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(source.getCanonicalPath().getBytes(StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder();
        for (byte value : hash) result.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
        return result.toString();
    }
    static AtomicFile location(File filesDir, File source) throws Exception {
        return new AtomicFile(new File(new File(filesDir, "video-edits"), identity(source) + ".json"));
    }
    static synchronized Loaded load(File filesDir, File source, long durationUs) {
        Selection defaults = new Selection(0, durationUs, durationUs, true);
        if (!source.isFile()) return new Loaded(defaults, false, "Clip is unavailable");
        try {
            AtomicFile storage = location(filesDir, source);
            if (!storage.getBaseFile().exists() && !new File(storage.getBaseFile() + ".bak").exists())
                return new Loaded(defaults, true, null);
            JSONObject json;
            try (java.io.FileInputStream in = storage.openRead();
                 java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream()) {
                byte[] chunk = new byte[512]; int size;
                while ((size = in.read(chunk)) != -1) {
                    if (bytes.size() + size > MAX_BYTES)
                        return new Loaded(defaults, false, "These settings cannot be restored. You can still export a copy.");
                    bytes.write(chunk, 0, size);
                }
                json = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            }
            if (version(json) > VERSION)
                return new Loaded(defaults, false, "These settings need a newer app. You can still export a copy.");
            if (!identity(source).equals(json.getString("source"))) throw new JSONException("Wrong source");
            if (whole(json, "length") != source.length() || whole(json, "modified") != source.lastModified())
                return new Loaded(defaults, true, "Clip changed; starting with the full range");
            Selection selection = decode(json);
            if (selection.durationUs != durationUs) throw new JSONException("Duration changed");
            return new Loaded(selection, true, null);
        } catch (Exception e) {
            return new Loaded(defaults, true, "Could not restore settings; starting with the full range");
        }
    }
    static synchronized void save(File filesDir, File source, long expectedLength, long expectedModified,
                                  Selection selection) throws Exception {
        if (!source.isFile() || source.length() != expectedLength || source.lastModified() != expectedModified)
            throw new IOException("Clip changed");
        if (!load(filesDir, source, selection.durationUs).writable) throw new IOException("Settings are read-only");
        JSONObject json = encode(selection);
        json.put("source", identity(source)); json.put("length", expectedLength); json.put("modified", expectedModified);
        byte[] bytes = json.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IOException("Settings too large");
        AtomicFile storage = location(filesDir, source);
        File directory = storage.getBaseFile().getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot keep settings");
        FileOutputStream out = null;
        try {
            out = storage.startWrite(); out.write(bytes); storage.finishWrite(out);
        } catch (Exception e) {
            if (out != null) storage.failWrite(out);
            throw e;
        }
    }
    static JSONObject encode(Selection selection) throws JSONException {
        JSONObject json = new JSONObject();
        json.put("version", VERSION); json.put("startUs", selection.startUs);
        json.put("endUs", selection.endUs); json.put("durationUs", selection.durationUs);
        json.put("keepAudio", selection.keepAudio);
        return json;
    }
    static Selection decode(JSONObject json) throws JSONException {
        if (version(json) != VERSION) throw new JSONException("Unsupported version");
        Object audio = json.get("keepAudio");
        if (!(audio instanceof Boolean)) throw new JSONException("Invalid sound setting");
        try {
            return new Selection(whole(json, "startUs"), whole(json, "endUs"), whole(json, "durationUs"), (Boolean) audio);
        } catch (IllegalArgumentException e) { throw new JSONException("Invalid trim range"); }
    }
    private static long whole(JSONObject json, String key) throws JSONException {
        Object raw = json.get(key);
        if (!(raw instanceof Number)) throw new JSONException("Invalid " + key);
        double value = ((Number) raw).doubleValue();
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0 || value > 9007199254740991L || value != Math.rint(value))
            throw new JSONException("Invalid " + key);
        return ((Number) raw).longValue();
    }
    private static long version(JSONObject json) throws JSONException {
        long value = whole(json, "version");
        if (value < 1) throw new JSONException("Invalid version");
        return value;
    }
}
