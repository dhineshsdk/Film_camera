package com.s24film.camera;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Host regression tests: javac CaptureManifest.java CaptureManifestTest.java, then run main. */
public final class CaptureManifestTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        check(!CaptureManifest.validJpeg(null, 0), "null JPEG");
        check(!CaptureManifest.validJpeg(new byte[0], 0), "empty JPEG");
        byte[] jpeg = {(byte)255, (byte)216, 42, (byte)255, (byte)217};
        check(CaptureManifest.validJpeg(jpeg, jpeg.length), "JPEG envelope");
        check(!CaptureManifest.validJpeg(jpeg, jpeg.length - 1), "truncated JPEG");
        check(!CaptureManifest.validJpeg(jpeg, jpeg.length + 1), "bad length");

        String json = CaptureManifest.json("photo.jpg", null, 1250, 123456789L,
            1.8f, 6.7f, 987654321L, 90, "Film\"\\\n\u0001", 400, "master");
        check(json.contains("\"version\":1"), "schema version");
        check(json.contains("\"sensorIso\":1250"), "actual ISO independent of EI");
        check(json.contains("\"exposureIndex\":400"), "film rating");
        check(json.contains("\"dng\":null,\"sourceTier\":\"JPEG\""), "JPEG source tier");
        check(json.contains("Film\\\"\\\\\\n\\u0001"), "JSON escaping");
        String rawJson = CaptureManifest.json("p.jpg", "p.dng", null, null,
            Float.NaN, null, null, 0, null, 0, "viewfinder");
        check(rawJson.contains("\"sourceTier\":\"JPEG+DNG\""), "RAW companion tier");
        check(rawJson.contains("\"aperture\":null"), "nonfinite metadata");

        Path directory = Files.createTempDirectory(new File(".build_cache").toPath(), "capture-integrity-test-");
        try {
            File target = directory.resolve("capture.json").toFile();
            CaptureManifest.write(target, json);
            check(Files.readString(target.toPath()).equals(json), "sidecar publication");
            try {
                CaptureManifest.write(target, "replacement");
                throw new AssertionError("Existing sidecar was replaced");
            } catch (java.nio.file.FileAlreadyExistsException expected) {}
            check(Files.readString(target.toPath()).equals(json), "existing file preserved");
            try (java.util.stream.Stream<Path> files = Files.list(directory)) {
                check(files.count() == 1, "failed write partial cleanup");
            }
            File empty = directory.resolve("empty.partial").toFile();
            Files.createFile(empty.toPath());
            try {
                CaptureManifest.publish(empty, directory.resolve("empty.jpg").toFile());
                throw new AssertionError("Empty output published");
            } catch (IOException expected) {}
            check(!Files.exists(directory.resolve("empty.jpg")), "no empty final output");
            Files.delete(empty.toPath());
            Files.delete(target.toPath());
        } finally {
            Files.delete(directory);
        }
        System.out.println("Capture manifest/integrity checks passed");
    }
}

