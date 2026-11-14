package com.s24film.camera;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Versioned capture facts; this does not describe a RAW redevelopment recipe. */
final class CaptureManifest {
    private CaptureManifest() {}

    static String json(String jpegName, String dngName, Integer iso, Long exposureNs,
                       Float aperture, Float focalMm, Long sensorTimestampNs,
                       int rotationDeg, String lookTag, int exposureIndex, String renderSource) {
        return "{\"version\":1,\"jpeg\":" + quote(jpegName)
            + ",\"dng\":" + quote(dngName) + ",\"sourceTier\":"
            + quote(dngName == null ? "JPEG" : "JPEG+DNG")
            + ",\"sensorIso\":" + number(iso) + ",\"exposureTimeNs\":" + number(exposureNs)
            + ",\"aperture\":" + number(aperture) + ",\"focalLengthMm\":" + number(focalMm)
            + ",\"sensorTimestampNs\":" + number(sensorTimestampNs)
            + ",\"jpegRotationDegrees\":" + rotationDeg + ",\"jpegExifOrientation\":1"
            + ",\"lookTag\":" + quote(lookTag) + ",\"exposureIndex\":" + exposureIndex
            + ",\"renderSource\":" + quote(renderSource) + "}";
    }

    private static String number(Number value) {
        if (value == null || !Double.isFinite(value.doubleValue())) return "null";
        return value.toString();
    }

    private static String quote(String value) {
        if (value == null) return "null";
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
                    else out.append(c);
            }
        }
        return out.append('\"').toString();
    }

    static void write(File target, String json) throws IOException {
        File partial = File.createTempFile(".capture-", ".partial", target.getParentFile());
        try {
            try (FileOutputStream out = new FileOutputStream(partial)) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
                out.flush();
                out.getFD().sync();
            }
            publish(partial, target);
        } finally {
            Files.deleteIfExists(partial.toPath());
        }
    }

    // Same-directory publication uses the filesystem rename; no REPLACE_EXISTING means that an
    // existing photograph/sidecar is never replaced. Callers sync and close the partial first.
    static void publish(File partial, File target) throws IOException {
        if (partial.length() <= 0) throw new IOException("Capture output is empty");
        Files.move(partial.toPath(), target.toPath());
    }

    static boolean validJpeg(byte[] bytes, int length) {
        return bytes != null && length >= 4 && length <= bytes.length
            && (bytes[0] & 255) == 255 && (bytes[1] & 255) == 216
            && (bytes[length - 2] & 255) == 255 && (bytes[length - 1] & 255) == 217;
    }
}
