package com.s24film.camera;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.ClipData;
import android.net.Uri;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.MediaScannerConnection;
import android.media.MediaMetadataRetriever;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Photo and video library for DCIM/S24Film; tap to edit, hold for sharing/deletion. */
public class LibraryActivity extends Activity implements AdapterView.OnItemClickListener,
        AdapterView.OnItemLongClickListener, View.OnClickListener {
    private static final File DIR = new File("/sdcard/DCIM/S24Film");
    private static final int COLS = 3;

    private final List<File> mediaFiles = new ArrayList<>();
    private final ExecutorService loader = Executors.newFixedThreadPool(2);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> cache = new LruCache<>(80);
    private GridAdapter adapter;
    private TextView count;
    private int cell;
    private volatile boolean destroyed;
    private int refreshGeneration;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        cell = getResources().getDisplayMetrics().widthPixels / COLS;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF000000);
        root.setPadding(0, dp(28), 0, 0);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(4), dp(8), dp(4));
        top.addView(button("Back", 1));
        count = new TextView(this);
        count.setTextColor(Color.WHITE);
        count.setTextSize(17);
        count.setTypeface(Typeface.DEFAULT_BOLD);
        count.setGravity(Gravity.CENTER);
        count.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(count);
        top.addView(button("Gallery", 2));
        root.addView(top);

        GridView grid = new GridView(this);
        grid.setNumColumns(COLS);
        grid.setHorizontalSpacing(0);
        grid.setVerticalSpacing(0);
        adapter = new GridAdapter(this);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(this);
        grid.setOnItemLongClickListener(this);
        root.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        refreshGeneration++;
        loader.shutdownNow();
        super.onDestroy();
    }

    private int dp(int v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }

    private Button button(String text, int tag) {
        Button t = new Button(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setAllCaps(false);
        t.setBackgroundColor(0xFF2A2A2A);
        t.setMinWidth(0); t.setMinimumWidth(0); t.setMinHeight(0); t.setMinimumHeight(0);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setTag(tag);
        t.setOnClickListener(this);
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)));
        return t;
    }

    private static boolean isVideo(File file) {
        return file.getName().toLowerCase(Locale.ROOT).endsWith(".mp4");
    }

    private void refresh() {
        final int generation = ++refreshGeneration;
        loader.execute(() -> {
            List<File> found = new ArrayList<>();
            File[] files = DIR.listFiles();
            if (files != null) {
                Arrays.sort(files, new Newest());
                for (File f : files) {
                    String name = f.getName().toLowerCase(Locale.ROOT);
                    if (f.isFile() && (name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".mp4"))) found.add(f);
                }
            }
            ui.post(() -> {
                if (destroyed || generation != refreshGeneration) return;
                mediaFiles.clear(); mediaFiles.addAll(found);
                int videos = 0;
                for (File file : mediaFiles) if (isVideo(file)) videos++;
                int photos = mediaFiles.size() - videos;
                count.setText(mediaFiles.isEmpty() ? "No photos or videos yet" : photos + " photos | " + videos + " videos");
                adapter.notifyDataSetChanged();
            });
        });
    }

    static class Newest implements Comparator<File> {
        @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
    }

    @Override
    public void onClick(View v) {
        if ((Integer) v.getTag() == 1) { finish(); return; }
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage("com.sec.android.gallery3d");
            if (i != null) startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, "Gallery unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
        if (pos < 0 || pos >= mediaFiles.size()) return;
        open(mediaFiles.get(pos));
    }

    private void open(File selected) {
        Intent i = new Intent(this, isVideo(selected) ? VideoEditorActivity.class : EditorActivity.class);
        i.putExtra(EditorActivity.EXTRA_PATH, selected.getAbsolutePath());
        startActivity(i);
    }

    @Override
    public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
        if (pos < 0 || pos >= mediaFiles.size()) return true;
        File f = mediaFiles.get(pos);
        new AlertDialog.Builder(this)
            .setTitle(f.getName())
            .setItems(new String[]{"Open", "Share", "Delete"}, (dialog, item) -> {
                if (destroyed) return;
                if (item == 0) open(f);
                else if (item == 1) share(f);
                else confirmDelete(f);
            })
            .setNegativeButton("Cancel", null)
            .show();
        return true;
    }

    private void share(File file) {
        loader.execute(() -> {
            try {
                Uri uri = MediaShareProvider.uriFor(file);
                String mime = MediaSharePaths.mimeType(file);
                ui.post(() -> {
                    if (destroyed) return;
                    try {
                        Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType(mime);
                        send.putExtra(Intent.EXTRA_STREAM, uri);
                        send.setClipData(ClipData.newRawUri("Shared photo or video", uri));
                        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        Intent chooser = Intent.createChooser(send, "Share " + file.getName());
                        chooser.setClipData(send.getClipData());
                        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(chooser);
                    } catch (RuntimeException e) {
                        Toast.makeText(this, "No sharing app is available", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (java.io.IOException e) {
                ui.post(() -> {
                    if (!destroyed) Toast.makeText(this, "This photo or video cannot be shared", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void confirmDelete(File f) {
        new AlertDialog.Builder(this)
            .setTitle("Delete " + f.getName() + "?")
            .setMessage(isVideo(f) ? "Removes this video. Gyro logs stay unchanged." : "Removes the JPEG and its DNG (if any).")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete", new Delete(this, f))
            .show();
    }

    static class Delete implements DialogInterface.OnClickListener {
        private final LibraryActivity a; private final File f;
        Delete(LibraryActivity a, File f) { this.a = a; this.f = f; }
        @Override public void onClick(DialogInterface d, int w) {
            if (a.destroyed) return;
            a.loader.execute(() -> {
                String n = f.getName();
                int dot = n.lastIndexOf('.');
                File dng = new File(f.getParentFile(), (dot > 0 ? n.substring(0, dot) : n) + ".dng");
                boolean deleted = f.delete();
                if (!isVideo(f) && deleted && dng.exists()) dng.delete();
                MediaScannerConnection.scanFile(a.getApplicationContext(), isVideo(f)
                        ? new String[]{f.getAbsolutePath()}
                        : new String[]{f.getAbsolutePath(), dng.getAbsolutePath()}, null, null);
                a.cache.evictAll();
                a.ui.post(() -> {
                    if (a.destroyed) return;
                    if (!deleted) Toast.makeText(a, "Could not delete file", Toast.LENGTH_SHORT).show();
                    a.refresh();
                });
            });
        }
    }

    // ---- Grid ----------------------------------------------------------------------------------
    static class GridAdapter extends BaseAdapter {
        private final LibraryActivity a;
        GridAdapter(LibraryActivity a) { this.a = a; }
        @Override public int getCount() { return a.mediaFiles.size(); }
        @Override public Object getItem(int i) { return a.mediaFiles.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View convert, ViewGroup parent) {
            FrameLayout tile = (FrameLayout) convert;
            ImageView iv;
            TextView badge;
            if (tile == null) {
                tile = new FrameLayout(a);
                tile.setLayoutParams(new AbsListViewLP(a.cell));
                iv = new ImageView(a);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackgroundColor(0xFF111111);
                iv.setPadding(1, 1, 1, 1);
                tile.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                badge = new TextView(a);
                badge.setText("VIDEO"); badge.setTextSize(11); badge.setTextColor(Color.WHITE);
                badge.setBackgroundColor(0xB0000000); badge.setPadding(a.dp(5), a.dp(2), a.dp(5), a.dp(2));
                FrameLayout.LayoutParams label = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.RIGHT);
                tile.addView(badge, label);
            } else {
                iv = (ImageView) tile.getChildAt(0); badge = (TextView) tile.getChildAt(1);
            }
            File file = a.mediaFiles.get(i);
            String path = file.getAbsolutePath();
            String key = path + ":" + file.length() + ":" + file.lastModified();
            iv.setTag(key);
            badge.setVisibility(isVideo(file) ? View.VISIBLE : View.GONE);
            tile.setContentDescription((isVideo(file) ? "Video " : "Photo ") + file.getName());
            Bitmap cached = a.cache.get(key);
            if (cached != null) {
                iv.setImageBitmap(cached);
            } else {
                iv.setImageDrawable(null);
                a.loader.execute(new Thumb(a, iv, path, key));
            }
            return tile;
        }
    }

    static class AbsListViewLP extends android.widget.AbsListView.LayoutParams {
        AbsListViewLP(int size) { super(size, size); }
    }

    static class Thumb implements Runnable {
        private final LibraryActivity a; private final ImageView iv; private final String path, key;
        Thumb(LibraryActivity a, ImageView iv, String path, String key) { this.a = a; this.iv = iv; this.path = path; this.key = key; }
        @Override public void run() {
            if (a.destroyed || Thread.currentThread().isInterrupted()) return;
            try {
                Bitmap b;
                if (isVideo(new File(path))) {
                    try (MediaMetadataRetriever retriever = new MediaMetadataRetriever()) {
                        retriever.setDataSource(path);
                        b = retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, a.cell, a.cell);
                    }
                } else {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(path, o);
                    int s = 1;
                    while (Math.min(o.outWidth, o.outHeight) / (s * 2) >= a.cell) s *= 2;
                    o = new BitmapFactory.Options(); o.inSampleSize = s;
                    b = BitmapFactory.decodeFile(path, o);
                }
                if (b != null) {
                    if (a.destroyed) { b.recycle(); return; }
                    a.cache.put(key, b);
                    a.ui.post(() -> { if (!a.destroyed && key.equals(iv.getTag())) iv.setImageBitmap(b); });
                }
            } catch (Exception ignored) { }
        }
    }

}
