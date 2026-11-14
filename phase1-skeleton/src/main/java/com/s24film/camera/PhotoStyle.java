package com.s24film.camera;

import android.util.AtomicFile;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** App-private style clipboard. Framing, depth and lighting never belong to a style. */
final class PhotoStyle {
    static final int VERSION = 1, MAX_BYTES = 2048;
    private static final String[] FIELDS = {
        "ev", "contrast", "sat", "warmth", "tint", "fade", "vignette", "grain", "mono"
    };

    static AtomicFile location(File filesDir) {
        return new AtomicFile(new File(filesDir, "photo-style.json"));
    }

    static JSONObject encode(DarkroomProcessor.Params p) throws JSONException {
        JSONObject j = new JSONObject();
        j.put("version", VERSION);
        j.put("ev", p.ev); j.put("contrast", p.contrast); j.put("sat", p.sat);
        j.put("warmth", p.warmth); j.put("tint", p.tint); j.put("fade", p.fade);
        j.put("vignette", p.vignette); j.put("grain", p.grain); j.put("mono", p.mono);
        decode(j);
        return j;
    }

    static DarkroomProcessor.Params decode(JSONObject j) throws JSONException {
        if (version(j) != VERSION) throw new JSONException("Unsupported style version");
        JSONObject recipe = PhotoEditRecipe.encode(new DarkroomProcessor.Params());
        for (String field : FIELDS) recipe.put(field, j.get(field));
        return PhotoEditRecipe.decode(recipe);
    }

    /** Apply validated tone settings while preserving the destination photo's own geometry/light. */
    static void apply(DarkroomProcessor.Params style, DarkroomProcessor.Params destination) throws JSONException {
        DarkroomProcessor.Params p = decode(encode(style));
        destination.ev = p.ev; destination.contrast = p.contrast; destination.sat = p.sat;
        destination.warmth = p.warmth; destination.tint = p.tint; destination.fade = p.fade;
        destination.vignette = p.vignette; destination.grain = p.grain; destination.mono = p.mono;
    }

    private static int version(JSONObject j) throws JSONException {
        Object raw = j.get("version");
        if (!(raw instanceof Number)) throw new JSONException("Invalid style version");
        double value = ((Number) raw).doubleValue();
        if (value < 1 || value > Integer.MAX_VALUE || value != Math.rint(value))
            throw new JSONException("Invalid style version");
        return (int) value;
    }

    private static boolean exists(AtomicFile storage) {
        return storage.getBaseFile().exists() || new File(storage.getBaseFile() + ".bak").exists();
    }

    private static JSONObject read(AtomicFile storage) throws Exception {
        try (java.io.FileInputStream in = storage.openRead();
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[512]; int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > MAX_BYTES) throw new IOException("Style too large");
                out.write(buffer, 0, count);
            }
            return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        }
    }

    static synchronized DarkroomProcessor.Params load(File filesDir) throws Exception {
        AtomicFile storage = location(filesDir);
        if (!exists(storage)) throw new IOException("No style copied yet. Use Copy style first.");
        try {
            JSONObject j = read(storage);
            if (version(j) > VERSION) throw new IOException("This style needs a newer app.");
            return decode(j);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Saved style could not be read. Copy a style again.", e);
        }
    }

    static synchronized void save(File filesDir, DarkroomProcessor.Params p) throws Exception {
        byte[] bytes = encode(p).toString().getBytes(StandardCharsets.UTF_8);
        AtomicFile storage = location(filesDir);
        if (exists(storage)) {
            JSONObject existing = null;
            try {
                existing = read(storage);
            } catch (JSONException ignored) { /* Explicit Copy repairs malformed JSON. */ }
            catch (Exception e) {
                // An oversized or inaccessible file may belong to a newer schema.
                throw new IOException("Saved style cannot be replaced on this device.", e);
            }
            if (existing != null) {
                int existingVersion = VERSION;
                try { existingVersion = version(existing); } catch (JSONException ignored) { }
                if (existingVersion > VERSION) throw new IOException("This style needs a newer app and cannot be replaced here.");
            }
        }
        if (!filesDir.isDirectory() && !filesDir.mkdirs()) throw new IOException("Cannot keep style on this device.");
        FileOutputStream out = null;
        try {
            out = storage.startWrite(); out.write(bytes); storage.finishWrite(out);
        } catch (Exception e) {
            if (out != null) storage.failWrite(out);
            throw e;
        }
    }
}
