package com.s24film.camera;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Log;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;

/** Owns exactly one pending media row; aborted writes never delete existing media. */
final class MediaStoreOutput implements AutoCloseable {
    private final ContentResolver resolver;
    private final Uri uri;
    private final File desired;
    private ParcelFileDescriptor descriptor;
    private boolean published;

    static MediaStoreOutput begin(Context context, File target, String mime) throws IOException {
        if (context == null) throw new IOException("Media storage needs an application context");
        File root = new File("/sdcard/DCIM/S24Film").getCanonicalFile();
        File file = target.getCanonicalFile();
        String rootPath = root.getPath() + File.separator;
        if (!file.getPath().startsWith(rootPath) || file.getName().startsWith(".")
                || file.exists()) throw new IOException("Invalid or occupied capture destination");
        boolean image = "image/jpeg".equals(mime) || "image/x-adobe-dng".equals(mime);
        String suffix = "image/jpeg".equals(mime) ? ".jpg" : "image/x-adobe-dng".equals(mime) ? ".dng" : ".mp4";
        if ((!image && !"video/mp4".equals(mime)) || !file.getName().endsWith(suffix))
            throw new IOException("Invalid media type");
        String subdir = root.toPath().relativize(file.getParentFile().toPath()).toString().replace('\\', '/');
        ContentResolver resolver = context.getApplicationContext().getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, file.getName());
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/S24Film/" + (subdir.isEmpty() ? "" : subdir + "/"));
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri collection = image ? MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("Cannot allocate media output");
        MediaStoreOutput output = new MediaStoreOutput(resolver, uri, file);
        try {
            output.descriptor = resolver.openFileDescriptor(uri, "rw");
            if (output.descriptor == null) throw new IOException("Cannot open media output");
            return output;
        } catch (IOException | RuntimeException e) { output.close(); throw e; }
    }

    private MediaStoreOutput(ContentResolver resolver, Uri uri, File desired) {
        this.resolver = resolver; this.uri = uri; this.desired = desired;
    }

    FileDescriptor fileDescriptor() { return descriptor.getFileDescriptor(); }

    FileOutputStream openStream() throws IOException {
        return new ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(fileDescriptor()));
    }

    File publish() throws IOException {
        fileDescriptor().sync();
        if (descriptor.getStatSize() <= 0) throw new IOException("Media output is empty");
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.IS_PENDING, 0);
        if (resolver.update(uri, values, null, null) != 1) throw new IOException("Cannot publish media output");
        // Publication is the success boundary. A metadata query failure must not delete a saved photo.
        published = true;
        try (Cursor cursor = resolver.query(uri, new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return new File(cursor.getString(0));
        } catch (RuntimeException e) { Log.w("S24FilmStorage", "Published media path query failed", e); }
        return desired;
    }

    @Override public void close() {
        if (descriptor != null) {
            try { descriptor.close(); } catch (IOException ignored) { }
            descriptor = null;
        }
        if (!published) {
            try { resolver.delete(uri, null, null); }
            catch (RuntimeException e) { Log.w("S24FilmStorage", "Could not remove aborted pending media", e); }
        }
    }
}
