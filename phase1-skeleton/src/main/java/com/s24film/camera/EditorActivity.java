package com.s24film.camera;

import android.app.Activity;
import android.media.MediaScannerConnection;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.ExifInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;

/** Darkroom: private persistent edit instructions; Save exports a separate JPEG. */
public class EditorActivity extends Activity implements View.OnClickListener,
        SeekBar.OnSeekBarChangeListener, View.OnTouchListener {
    static final String EXTRA_PATH = "path";
    private static final int PREVIEW_MAX = 1400;
    private static final String[] PRESET_NAMES = {"Original", "Warm", "Cool", "Faded", "Punchy", "Noir", "Cine"};
    private static final String[] DEPTH_PRESETS = {
        "Depth: Off", "DA-1 Amber", "DA-2 Cyan", "DA-3 Aero", "DA-4 Delta", "DA-5 WKW", "3D Light", "Particles",
        "Tintype 1851", "Ambrotype", "Daguerreotype", "Newton Rings", "Knife-Edge", "Soap Bubble", "Cymatic Resonance", "Cosmic Spark"
    };
    // ev, contrast, sat, warmth, tint, fade, vignette, grain, mono
    private static final float[][] PRESETS = {
        {0, 0, 0, 0, 0, 0, 0, 0, 0},
        {0.05f, 0.05f, 0.05f, 0.45f, 0.05f, 0.05f, 0.15f, 0.15f, 0},
        {0, 0.05f, -0.05f, -0.45f, -0.05f, 0.05f, 0.15f, 0.15f, 0},
        {0.05f, -0.15f, -0.2f, 0.15f, 0, 0.55f, 0.2f, 0.25f, 0},
        {0, 0.35f, 0.4f, 0.1f, 0, 0, 0.25f, 0.1f, 0},
        {0, 0.3f, 0, 0, 0, 0.1f, 0.35f, 0.5f, 1},
        {-0.05f, 0.2f, -0.1f, 0.2f, 0.15f, 0.25f, 0.3f, 0.3f, 0},
    };
    private static final String[] SLIDERS = {
        "Exposure", "Contrast", "Saturation", "Warmth", "Tint", "Fade", "Vignette", "Grain",
        "3D Light Intensity", "3D Light Depth (Z)", "Rim Silhouette"
    };
    private static final boolean[] SIGNED = {
        true, true, true, true, true, false, false, false,
        true, false, false
    };

    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private DarkroomProcessor.Params params = new DarkroomProcessor.Params();
    private PhotoEditHistory history;
    private final List<SeekBar> bars = new ArrayList<>();
    private File file;
    private Bitmap preview;          // downsampled, orientation-corrected source
    private ImageView image;
    private Button btnMono, btnCrop, btnSave, btnUndo, btnRedo;
    private TextView status;
    private ScheduledFuture<?> pendingRecipe;
    private String lastRecipe;
    private String flushedRecipe;
    private boolean recipeWritable = true, recipeFailureShown, destroyed, ready, saving;
    private boolean recipeDirty;
    private volatile int generation;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null) { finish(); return; }
        file = new File(path);
        TextView loading = new TextView(this);
        loading.setText("Opening photo...");
        loading.setTextColor(Color.WHITE);
        loading.setBackgroundColor(Color.BLACK);
        loading.setGravity(Gravity.CENTER);
        setContentView(loading);
        worker.execute(() -> {
            PhotoEditRecipe.Loaded loaded;
            try {
                loaded = PhotoEditRecipe.loadOrdered(getFilesDir(), file);
            } catch (Exception e) {
                ui.post(() -> { if (!destroyed) finish(); });
                return;
            }
            final PhotoEditRecipe.Loaded restored = loaded;
            Bitmap decoded = decode(path, PREVIEW_MAX);
            ui.post(() -> {
                if (destroyed) {
                    if (decoded != null) decoded.recycle();
                    return;
                }
                if (decoded == null) {
                    Toast.makeText(this, "Cannot open photo", Toast.LENGTH_SHORT).show();
                    finish(); return;
                }
                preview = decoded;
                params = restored.params;
                history = new PhotoEditHistory(params);
                recipeWritable = restored.writable;
                lastRecipe = recipeText(params);
                buildUi();
                syncControls();
                ready = true;
                if (restored.notice != null) {
                    Toast.makeText(this, restored.notice, Toast.LENGTH_LONG).show();
                    if (!recipeWritable) status.setText("Edits cannot be kept here. Save exports a copy.");
                }
                render();
            });
        });
    }

    @Override protected void onStop() {
        if (ready) endEditGesture();
        if (ready && recipeDirty) flushRecipe();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (ready && recipeDirty) flushRecipe();
        destroyed = true;
        generation++;
        // Recipe writes use shared IO; let queued exports finish after the screen closes.
        worker.shutdown();
        super.onDestroy();
    }

    // ---- UI ------------------------------------------------------------------------------------
    private int dp(int v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }

    private Button chip(String text, int tag) {
        Button t = new Button(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(13);
        t.setAllCaps(false);
        t.setBackgroundColor(0xFF2A2A2A);
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setMinWidth(0); t.setMinimumWidth(0); t.setMinHeight(0); t.setMinimumHeight(0);
        t.setTag(tag);
        t.setOnClickListener(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        t.setLayoutParams(lp);
        return t;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF000000);
        root.setPadding(0, dp(28), 0, 0);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(chip("Back", 100));
        TextView title = new TextView(this);
        title.setText("Darkroom");
        title.setTextColor(Color.WHITE);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(title);
        btnSave = chip("Save", 101);
        top.addView(btnSave);
        root.addView(top);
        status = new TextView(this);
        status.setText("Edits kept on this device | Save exports a copy");
        status.setTextColor(0xFFBBBBBB);
        status.setTextSize(12);
        status.setGravity(Gravity.CENTER);
        root.addView(status);

        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setOnTouchListener(this);
        root.addView(image, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        HorizontalScrollView presets = new HorizontalScrollView(this);
        presets.setHorizontalScrollBarEnabled(false);
        LinearLayout pr = new LinearLayout(this);
        for (int i = 0; i < PRESET_NAMES.length; i++) pr.addView(chip(PRESET_NAMES[i], i));
        presets.addView(pr);
        root.addView(presets);

        HorizontalScrollView styles = new HorizontalScrollView(this);
        styles.setHorizontalScrollBarEnabled(false);
        LinearLayout styleRow = new LinearLayout(this);
        styleRow.addView(chip("Copy style", 106));
        styleRow.addView(chip("Paste style", 107));
        btnUndo = chip("Undo", 108);
        btnRedo = chip("Redo", 109);
        styleRow.addView(btnUndo);
        styleRow.addView(btnRedo);
        styles.addView(styleRow);
        root.addView(styles);

        HorizontalScrollView depthScroll = new HorizontalScrollView(this);
        depthScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout dl = new LinearLayout(this);
        for (int i = 0; i < DEPTH_PRESETS.length; i++) dl.addView(chip(DEPTH_PRESETS[i], 200 + i));
        depthScroll.addView(dl);
        root.addView(depthScroll);

        HorizontalScrollView tools = new HorizontalScrollView(this);
        tools.setHorizontalScrollBarEnabled(false);
        LinearLayout tl = new LinearLayout(this);
        tl.addView(chip("Rotate", 102));
        btnCrop = chip("Crop: Original", 103);
        tl.addView(btnCrop);
        btnMono = chip("B&W: off", 104);
        tl.addView(btnMono);
        tl.addView(chip("Reset", 105));
        tools.addView(tl);
        root.addView(tools);

        ScrollView sv = new ScrollView(this);
        LinearLayout sl = new LinearLayout(this);
        sl.setOrientation(LinearLayout.VERTICAL);
        sl.setPadding(dp(12), 0, dp(12), dp(8));
        for (int i = 0; i < SLIDERS.length; i++) {
            TextView t = new TextView(this);
            t.setText(SLIDERS[i]);
            t.setTextColor(0xFFBBBBBB);
            t.setTextSize(12);
            sl.addView(t);
            SeekBar s = new SeekBar(this);
            s.setMax(200);
            s.setProgress(SIGNED[i] ? 100 : 0);
            s.setTag(i);
            s.setOnSeekBarChangeListener(this);
            bars.add(s);
            sl.addView(s);
        }
        sv.addView(sl);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(210)));
        setContentView(root);
    }

    // ---- Events --------------------------------------------------------------------------------
    @Override
    public void onClick(View v) {
        int tag = (Integer) v.getTag();
        if (tag >= 200 && tag < 200 + DEPTH_PRESETS.length) {
            params.depthPreset = tag - 200;
            if (params.depthPreset == 14) {
                AudioCymatics.getInstance().playAcousticImprint(this);
            } else if (params.depthPreset == 15) {
                CosmicMuonDetector.getInstance().playGeigerClick();
            }
            render();
            return;
        }
        if (tag < PRESETS.length) {
            applyPreset(PRESETS[tag]);
        } else if (tag == 100) {
            finish();
        } else if (tag == 101) {
            save();
        } else if (tag == 102) {
            params.rot = (params.rot + 1) & 3;
            render();
        } else if (tag == 103) {
            params.crop = (params.crop + 1) % DarkroomProcessor.CROP_NAMES.length;
            btnCrop.setText("Crop: " + DarkroomProcessor.CROP_NAMES[params.crop]);
            render();
        } else if (tag == 104) {
            params.mono = !params.mono;
            btnMono.setText(params.mono ? "B&W: on" : "B&W: off");
            render();
        } else if (tag == 105) {
            params = new DarkroomProcessor.Params();
            syncControls();
            render();
        } else if (tag == 106) {
            copyStyle();
        } else if (tag == 107) {
            pasteStyle();
        } else if (tag == 108 || tag == 109) {
            DarkroomProcessor.Params restored = tag == 108 ? history.undo() : history.redo();
            if (restored != null) {
                params = restored;
                syncControls();
                render();
            }
        }
    }

    private void styleFeedback(String message) {
        if (destroyed) return;
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void copyStyle() {
        DarkroomProcessor.Params snapshot = params.copy();
        PhotoEditRecipe.IO.execute(() -> {
            try {
                PhotoStyle.save(getFilesDir(), snapshot);
                ui.post(() -> styleFeedback("Style copied on this device"));
            } catch (Exception e) {
                String message = e instanceof IOException ? e.getMessage() : "Could not copy style";
                ui.post(() -> styleFeedback(message == null ? "Could not copy style" : message));
            }
        });
    }

    private void pasteStyle() {
        PhotoEditRecipe.IO.execute(() -> {
            try {
                DarkroomProcessor.Params style = PhotoStyle.load(getFilesDir());
                ui.post(() -> {
                    if (destroyed || isFinishing()) return;
                    try {
                        boolean resumeGesture = history.inGesture();
                        history.endGesture(params);
                        PhotoStyle.apply(style, params);
                        syncControls();
                        render();
                        if (resumeGesture) {
                            history.beginGesture(params);
                            refreshHistoryButtons();
                        }
                        styleFeedback("Style pasted");
                    } catch (org.json.JSONException e) {
                        styleFeedback("Could not paste style");
                    }
                });
            } catch (Exception e) {
                String message = e instanceof IOException ? e.getMessage() : "Could not paste style";
                ui.post(() -> styleFeedback(message == null ? "Could not paste style" : message));
            }
        });
    }

    private void applyPreset(float[] p) {
        float[] vals = {p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7]};
        for (int i = 0; i < Math.min(bars.size(), vals.length); i++) {
            bars.get(i).setOnSeekBarChangeListener(null);
            bars.get(i).setProgress(SIGNED[i] ? Math.round(100 + vals[i] * 100) : Math.round(vals[i] * 200));
            bars.get(i).setOnSeekBarChangeListener(this);
        }
        params.mono = p[8] > 0;
        btnMono.setText(params.mono ? "B&W: on" : "B&W: off");
        readSliders();
        render();
    }

    private void syncControls() {
        float[] values = {params.ev, params.contrast, params.sat, params.warmth, params.tint,
                params.fade, params.vignette, params.grain, params.lightEv / 3f,
                params.lightZ, (params.rimPower - 0.5f) / 4.5f};
        for (int i = 0; i < values.length; i++) {
            SeekBar bar = bars.get(i);
            bar.setOnSeekBarChangeListener(null);
            bar.setProgress(Math.round(SIGNED[i] ? 100 + values[i] * 100 : values[i] * 200));
            bar.setOnSeekBarChangeListener(this);
        }
        btnMono.setText(params.mono ? "B&W: on" : "B&W: off");
        btnCrop.setText("Crop: " + DarkroomProcessor.CROP_NAMES[params.crop]);
    }

    private String recipeText(DarkroomProcessor.Params p) {
        try { return PhotoEditRecipe.encode(p).toString(); }
        catch (org.json.JSONException e) { return null; }
    }

    private void rememberEdits() {
        String current = recipeText(params);
        if (!recipeWritable || current == null || current.equals(lastRecipe)) return;
        lastRecipe = current;
        flushedRecipe = null;
        recipeDirty = true;
        if (pendingRecipe != null) pendingRecipe.cancel(false);
        DarkroomProcessor.Params snapshot = params.copy();
        status.setText("Keeping edits...");
        pendingRecipe = PhotoEditRecipe.IO.schedule(() -> writeRecipe(snapshot), 450, TimeUnit.MILLISECONDS);
    }

    private void flushRecipe() {
        if (!recipeWritable) return;
        if (pendingRecipe != null) pendingRecipe.cancel(false);
        // onDestroy can follow onStop after another editor has already opened this photo.
        // Do not queue the closed editor's same snapshot again after that newer session.
        if (lastRecipe != null && lastRecipe.equals(flushedRecipe)) return;
        flushedRecipe = lastRecipe;
        DarkroomProcessor.Params snapshot = params.copy();
        PhotoEditRecipe.IO.execute(() -> writeRecipe(snapshot));
    }

    private void writeRecipe(DarkroomProcessor.Params snapshot) {
        String savedText = recipeText(snapshot);
        try {
            PhotoEditRecipe.save(getFilesDir(), file, snapshot);
            ui.post(() -> {
                if (!destroyed && savedText != null && savedText.equals(lastRecipe)) {
                    recipeDirty = false;
                    status.setText("Edits saved | Save exports a copy");
                }
            });
        } catch (Exception e) {
            ui.post(() -> {
                if (destroyed) return;
                if (savedText != null && savedText.equals(flushedRecipe)) flushedRecipe = null;
                status.setText("Edits could not be kept. Save exports a copy.");
                if (!recipeFailureShown) {
                    recipeFailureShown = true;
                    Toast.makeText(this, "Could not keep edits on this device", Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    private void readSliders() {
        float[] v = new float[SLIDERS.length];
        for (int i = 0; i < v.length; i++) {
            int pr = bars.get(i).getProgress();
            v[i] = SIGNED[i] ? (pr - 100) / 100f : pr / 200f;
        }
        params.ev = v[0]; params.contrast = v[1]; params.sat = v[2]; params.warmth = v[3];
        params.tint = v[4]; params.fade = v[5]; params.vignette = v[6]; params.grain = v[7];
        if (v.length > 8) params.lightEv = v[8] * 3.0f;
        if (v.length > 9) params.lightZ = v[9];
        if (v.length > 10) params.rimPower = 0.5f + v[10] * 4.5f;
    }

    @Override public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) { readSliders(); render(); } }
    @Override public void onStartTrackingTouch(SeekBar s) {
        history.beginGesture(params);
        refreshHistoryButtons();
    }
    @Override public void onStopTrackingTouch(SeekBar s) { endEditGesture(); }

    private void endEditGesture() {
        history.endGesture(params);
        refreshHistoryButtons();
    }

    private void refreshHistoryButtons() {
        if (btnUndo != null) btnUndo.setEnabled(history.canUndo());
        if (btnRedo != null) btnRedo.setEnabled(history.canRedo());
    }

    /** Touch to move the virtual 3D Light, or hold to compare with unedited frame when depth is off. */
    @Override
    public boolean onTouch(View v, MotionEvent e) {
        if (params.depthPreset > 0) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                history.beginGesture(params);
                refreshHistoryButtons();
            }
            if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
                float x = e.getX() / Math.max(1f, v.getWidth());
                float y = e.getY() / Math.max(1f, v.getHeight());
                params.lightX = Math.max(0.02f, Math.min(0.98f, x));
                params.lightY = Math.max(0.02f, Math.min(0.98f, y));
                render();
                return true;
            }
            if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                endEditGesture();
                return true;
            }
        } else {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                generation++;
                image.setImageBitmap(DarkroomProcessor.geometry(preview, params));
                return true;
            } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                render();
                return true;
            }
        }
        return true;
    }

    // ---- Rendering -----------------------------------------------------------------------------
    private void render() {
        if (destroyed) return;
        history.record(params);
        refreshHistoryButtons();
        rememberEdits();
        int gen = ++generation;
        worker.execute(new RenderJob(this, params.copy(), gen));
    }

    static class RenderJob implements Runnable {
        private final EditorActivity a; private final DarkroomProcessor.Params p; private final int gen;
        RenderJob(EditorActivity a, DarkroomProcessor.Params p, int gen) { this.a = a; this.p = p; this.gen = gen; }
        @Override public void run() {
            if (gen != a.generation) return;
            Bitmap out = DarkroomProcessor.process(a.preview, p);
            a.ui.post(new Show(a, out, gen));
        }
    }

    static class Show implements Runnable {
        private final EditorActivity a; private final Bitmap bmp; private final int gen;
        Show(EditorActivity a, Bitmap bmp, int gen) { this.a = a; this.bmp = bmp; this.gen = gen; }
        @Override public void run() {
            if (!a.destroyed && gen == a.generation) a.image.setImageBitmap(bmp);
            else if (bmp != null) bmp.recycle();
        }
    }

    // ---- Save ----------------------------------------------------------------------------------
    private void save() {
        if (saving) return;
        saving = true;
        btnSave.setEnabled(false);
        status.setText("Exporting copy...");
        worker.execute(new SaveJob(this, params.copy()));
    }

    static class SaveJob implements Runnable {
        private final EditorActivity a; private final DarkroomProcessor.Params p;
        SaveJob(EditorActivity a, DarkroomProcessor.Params p) { this.a = a; this.p = p; }
        @Override public void run() {
            String msg;
            Bitmap full = null, out = null;
            try {
                full = decode(a.file.getAbsolutePath(), 4096);
                if (full == null) throw new IOException("Cannot open photo");
                out = DarkroomProcessor.process(full, p);
                String name = a.file.getName();
                int dot = name.lastIndexOf('.');
                String base = dot > 0 ? name.substring(0, dot) : name;
                File desired = new File(a.file.getParentFile(), base + "_ed_"
                        + java.util.UUID.randomUUID().toString().substring(0, 12) + ".jpg");
                File dest;
                try (MediaStoreOutput output = MediaStoreOutput.begin(a.getApplicationContext(), desired, "image/jpeg")) {
                    try (FileOutputStream fos = output.openStream()) {
                        if (!out.compress(Bitmap.CompressFormat.JPEG, 95, fos))
                            throw new IOException("JPEG export failed");
                        fos.flush();
                        fos.getFD().sync();
                    }
                    // Verify the pending JPEG through its owned descriptor before making it visible.
                    android.system.Os.lseek(output.fileDescriptor(), 0, android.system.OsConstants.SEEK_SET);
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFileDescriptor(output.fileDescriptor(), null, bounds);
                    if (bounds.outWidth != out.getWidth() || bounds.outHeight != out.getHeight()
                            || !"image/jpeg".equals(bounds.outMimeType)) throw new IOException("JPEG verification failed");
                    dest = output.publish();
                }
                // The published copy has its own identity; the pixels already contain these edits.
                msg = "Saved copy: " + dest.getName();
            } catch (Exception | OutOfMemoryError e) {
                msg = "Could not export copy";
            } finally {
                if (out != null && out != full) out.recycle();
                if (full != null) full.recycle();
            }
            final String message = msg;
            a.ui.post(() -> {
                if (a.destroyed) return;
                a.saving = false;
                a.btnSave.setEnabled(true);
                a.status.setText(message);
                Toast.makeText(a, message, Toast.LENGTH_LONG).show();
            });
        }
    }

    /** Decode with EXIF orientation applied, longest side at most maxSide. */
    static Bitmap decode(String path, int maxSide) {
        Bitmap b = null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int s = PhotoDecodeSize.sample(o.outWidth, o.outHeight, maxSide);
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            b = BitmapFactory.decodeFile(path, o);
            if (b == null) return null;
            int[] size = PhotoDecodeSize.fit(b.getWidth(), b.getHeight(), maxSide);
            if (size[0] != b.getWidth() || size[1] != b.getHeight()) {
                Bitmap scaled = Bitmap.createScaledBitmap(b, size[0], size[1], true);
                if (scaled != b) b.recycle();
                b = scaled;
            }
            int ori = new ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
            android.graphics.Matrix m = new android.graphics.Matrix();
            switch (ori) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.setScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_180: m.setRotate(180); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.setScale(1, -1); break;
                case ExifInterface.ORIENTATION_TRANSPOSE: m.setRotate(90); m.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_90: m.setRotate(90); break;
                case ExifInterface.ORIENTATION_TRANSVERSE: m.setRotate(-90); m.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_270: m.setRotate(270); break;
                default: break;
            }
            if (!m.isIdentity()) {
                Bitmap oriented = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
                if (oriented != b) b.recycle();
                b = oriented;
            }
            return b;
        } catch (Throwable t) {
            if (b != null && !b.isRecycled()) b.recycle();
            return null;
        }
    }
}

/** Pure bounds policy shared by preview and export decoding; no bitmap allocation. */
final class PhotoDecodeSize {
    static int sample(int width, int height, int maxSide) {
        if (width <= 0 || height <= 0 || maxSide <= 0) throw new IllegalArgumentException("Invalid image bounds");
        int longest = Math.max(width, height), sample = 1;
        while (((long) longest + sample - 1) / sample > maxSide && sample < (1 << 30)) sample *= 2;
        return sample;
    }

    static int[] fit(int width, int height, int maxSide) {
        if (width <= 0 || height <= 0 || maxSide <= 0) throw new IllegalArgumentException("Invalid image bounds");
        int longest = Math.max(width, height);
        if (longest <= maxSide) return new int[]{width, height};
        return new int[]{Math.max(1, (int) ((long) width * maxSide / longest)),
                Math.max(1, (int) ((long) height * maxSide / longest))};
    }
}
