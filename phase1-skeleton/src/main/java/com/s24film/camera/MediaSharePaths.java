package com.s24film.camera;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;

/** Small Android-independent allowlist for sharing direct photo/video children of one folder. */
final class MediaSharePaths {
    private static final String PREFIX = "/media/";
    private MediaSharePaths() { }

    static String mimeType(File file) throws IOException {
        String name = file.getName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        if (name.endsWith(".mp4")) return "video/mp4";
        throw new IOException("Only JPEG photos and MP4 videos can be shared");
    }

    static File allowedFile(File root, File candidate) throws IOException {
        validateName(candidate.getName());
        mimeType(candidate);
        File canonicalRoot = root.getCanonicalFile();
        File file = candidate.getCanonicalFile();
        if (!canonicalRoot.isDirectory() || !canonicalRoot.equals(file.getParentFile())
                || !file.isFile() || !file.canRead() || file.length() <= 0)
            throw new IOException("Photo or video is unavailable");
        validateName(file.getName());
        mimeType(file);
        return file;
    }

    static String pathFor(File root, File candidate) throws IOException {
        File file = allowedFile(root, candidate);
        // Opaque URL-safe names avoid decoded path segments and work with Unicode/spaces.
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(
                file.getName().getBytes(StandardCharsets.UTF_8));
    }

    static File resolve(File root, String encodedPath) throws IOException {
        if (encodedPath == null || !encodedPath.startsWith(PREFIX)) throw new IOException("Invalid share URI");
        String token = encodedPath.substring(PREFIX.length());
        if (token.length() == 0 || token.length() > 2048 || !token.matches("[A-Za-z0-9_-]+"))
            throw new IOException("Invalid share URI");
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(token);
            if (!Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(token))
                throw new IOException("Invalid share URI");
            String name = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            validateName(name);
            return allowedFile(root, new File(root, name));
        } catch (IllegalArgumentException | CharacterCodingException e) {
            throw new IOException("Invalid share URI", e);
        }
    }

    private static void validateName(String name) throws IOException {
        if (name.length() == 0 || name.startsWith(".") || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0
                || name.indexOf('%') >= 0 || name.indexOf(':') >= 0)
            throw new IOException("Invalid media name");
        for (int i = 0; i < name.length(); i++)
            if (Character.isISOControl(name.charAt(i))) throw new IOException("Invalid media name");
    }
}
