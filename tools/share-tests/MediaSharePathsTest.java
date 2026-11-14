package com.s24film.camera;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

public final class MediaSharePathsTest {
    private static int checks;
    private interface Attempt { void run() throws Exception; }
    private static void check(boolean okay, String message) {
        checks++;
        if (!okay) throw new AssertionError(message);
    }
    private static void rejected(Attempt action) throws Exception {
        boolean rejected = false;
        try { action.run(); } catch (IOException expected) { rejected = true; }
        check(rejected, "Unsafe path accepted");
    }
    private static String token(String name) {
        return "/media/" + Base64.getUrlEncoder().withoutPadding().encodeToString(name.getBytes(StandardCharsets.UTF_8));
    }
    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory(new File(args[0]).toPath(), "media-share-");
        try {
            File root = Files.createDirectory(temp.resolve("S24Film")).toFile();
            for (String name : new String[]{"IMG_123.jpg", "photo.JPEG", "VID_123.MP4", "photo with spaces.jpg", "photo_\u00e9.jpg"}) {
                File file = new File(root, name); Files.write(file.toPath(), new byte[]{1, 2, 3});
                String path = MediaSharePaths.pathFor(root, file);
                check(path.startsWith("/media/") && path.indexOf('%') < 0, "Encoded path segment emitted");
                check(MediaSharePaths.resolve(root, path).equals(file.getCanonicalFile()), "Roundtrip failed");
                check(MediaSharePaths.mimeType(file).equals(name.toLowerCase(java.util.Locale.ROOT).endsWith(".mp4")
                        ? "video/mp4" : "image/jpeg"), "Wrong MIME type");
            }
            for (String name : new String[]{"capture.json", "capture.dng", "secret.keystore", "still.png", ".hidden.jpg", "escaped%2fphoto.jpg"}) {
                File file = new File(root, name); Files.write(file.toPath(), new byte[]{1});
                rejected(() -> MediaSharePaths.pathFor(root, file));
                rejected(() -> MediaSharePaths.resolve(root, token(name)));
            }
            File empty = new File(root, "empty.jpg"); empty.createNewFile();
            rejected(() -> MediaSharePaths.pathFor(root, empty));
            rejected(() -> MediaSharePaths.resolve(root, token("missing.jpg")));
            File directory = new File(root, "folder.jpg"); directory.mkdir();
            rejected(() -> MediaSharePaths.pathFor(root, directory));
            File nested = new File(directory, "nested.jpg"); Files.write(nested.toPath(), new byte[]{1});
            rejected(() -> MediaSharePaths.pathFor(root, nested));
            File sibling = Files.createDirectory(temp.resolve("S24Film-extra")).toFile();
            File outside = new File(sibling, "outside.jpg"); Files.write(outside.toPath(), new byte[]{1});
            rejected(() -> MediaSharePaths.pathFor(root, outside));
            rejected(() -> MediaSharePaths.pathFor(root, root));
            for (String name : new String[]{"../S24Film-extra/outside.jpg", "../../secret.jpg", "/private/secret.jpg",
                    "..\\secret.jpg", "%2e%2e%2fsecret.jpg", "sub/photo.jpg", "x\u0000.jpg", "x\n.jpg", "C:secret.jpg"})
                rejected(() -> MediaSharePaths.resolve(root, token(name)));
            for (String path : new String[]{"/media/", "/other/aGVsbG8", "/media/%2e%2e", "/media/a/b",
                    "/media/aGVsbG8=", "/media/aGVsbG8?path=secret", "/media/aGVsbG8#x", "/media/_w", "/media/A"})
                rejected(() -> MediaSharePaths.resolve(root, path));
            rejected(() -> MediaSharePaths.resolve(root, null));
            String valid = MediaSharePaths.pathFor(root, new File(root, "IMG_123.jpg"));
            // Padded and percent-escaped aliases cannot broaden the URI grant to another spelling.
            rejected(() -> MediaSharePaths.resolve(root, valid + "="));
            rejected(() -> MediaSharePaths.resolve(root, valid.replace("/media/", "/media/%")));
            try {
                Path link = root.toPath().resolve("escape.jpg");
                Files.createSymbolicLink(link, outside.toPath());
                rejected(() -> MediaSharePaths.pathFor(root, link.toFile()));
                rejected(() -> MediaSharePaths.resolve(root, token("escape.jpg")));
            } catch (UnsupportedOperationException | java.nio.file.FileSystemException | SecurityException e) {
                System.out.println("Symlink escape checks skipped: host cannot create symlinks (" + e.getClass().getSimpleName() + ")");
            }
            check(Files.readAllBytes(outside.toPath())[0] == 1, "Outside file changed");
            System.out.println("Media share path checks passed: " + checks);
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(temp)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.delete(path); } catch (IOException e) { throw new RuntimeException(e); }
                });
            }
        }
    }
}
