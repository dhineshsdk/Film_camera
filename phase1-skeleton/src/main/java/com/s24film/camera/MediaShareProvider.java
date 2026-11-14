package com.s24film.camera;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.system.Os;
import android.system.OsConstants;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Read grants only, limited to direct JPEG/MP4 files in the app's public camera folder. */
public final class MediaShareProvider extends ContentProvider {
    static final String AUTHORITY = "com.s24film.camera.share";
    private static final File ROOT = new File("/sdcard/DCIM/S24Film");

    static Uri uriFor(File file) throws IOException {
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
                .encodedPath(MediaSharePaths.pathFor(ROOT, file)).build();
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        if (uri == null || !"content".equals(uri.getScheme()) || !AUTHORITY.equals(uri.getEncodedAuthority())
                || uri.getEncodedQuery() != null || uri.getEncodedFragment() != null)
            throw new FileNotFoundException("Invalid share URI");
        try { return MediaSharePaths.resolve(ROOT, uri.getEncodedPath()); }
        catch (IOException e) { throw new FileNotFoundException("Photo or video is unavailable"); }
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        try { return MediaSharePaths.mimeType(resolve(uri)); }
        catch (IOException e) { throw new IllegalArgumentException("Photo or video is unavailable"); }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        if (selection != null || selectionArgs != null || sortOrder != null)
            throw new IllegalArgumentException("Query arguments are not supported");
        String[] columns = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        if (columns.length > 2) throw new IllegalArgumentException("Unsupported columns");
        for (String column : columns)
            if (!OpenableColumns.DISPLAY_NAME.equals(column) && !OpenableColumns.SIZE.equals(column))
                throw new IllegalArgumentException("Unsupported column");
        try {
            File file = resolve(uri);
            MatrixCursor cursor = new MatrixCursor(columns, 1);
            Object[] row = new Object[columns.length];
            for (int i = 0; i < columns.length; i++)
                row[i] = OpenableColumns.DISPLAY_NAME.equals(columns[i]) ? file.getName() : file.length();
            cursor.addRow(row);
            return cursor;
        } catch (IOException e) { throw new IllegalArgumentException("Photo or video is unavailable"); }
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Shared media is read-only");
        File file = resolve(uri);
        FileDescriptor descriptor = null;
        ParcelFileDescriptor result = null;
        try {
            descriptor = Os.open(file.getAbsolutePath(), OsConstants.O_RDONLY | OsConstants.O_CLOEXEC | OsConstants.O_NOFOLLOW, 0);
            result = ParcelFileDescriptor.dup(descriptor);
            // Check the opened object as well as the requested path, closing replacement races.
            File opened = MediaSharePaths.allowedFile(ROOT, new File(Os.readlink("/proc/self/fd/" + result.getFd())));
            if (!opened.equals(file)) throw new IOException("Shared file changed");
            return result;
        } catch (Exception e) {
            if (result != null) try { result.close(); } catch (IOException ignored) { }
            throw new FileNotFoundException("Photo or video is unavailable");
        } finally {
            if (descriptor != null) try { Os.close(descriptor); } catch (Exception ignored) { }
        }
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException("Read-only provider"); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException("Read-only provider"); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException("Read-only provider"); }
}
