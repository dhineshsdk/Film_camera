package com.s24film.camera;

import android.app.Activity;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;
import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Preview and keyframe-aligned stream-copy trimming; no pixel processing or re-encoding. */
public final class VideoEditorActivity extends Activity {
    static final String EXTRA_PATH = "path";
    private static final int STEPS = 10000;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private VideoView video;
    private TextView status, range, editStatus;
    private SeekBar start, end;
    private Button export, preview, cancel, sound;
    private VideoTrimExporter.Clip clip;
    private VideoTrimPlan plan;
    private boolean destroyed, prepared, exporting, playingSelection;
    private int lastPercent = -1;
    private MediaPlayer previewPlayer;
    private boolean seekInFlight;
    private int previewGeneration, requestedPreview = -1, seekingPreview = -1;
    private long requestedPositionMs;
    private boolean keepAudio = true, settingsReady, settingsWritable = true, settingsDirty;
    private VideoEditRecipe.Selection lastSelection;
    private ScheduledFuture<?> pendingSettings;

    private final Runnable stopAtEnd = new Runnable() {
        @Override public void run() {
            if (destroyed || !playingSelection || plan == null) return;
            if (video.getCurrentPosition() * 1000L >= plan.endUs - clip.firstUs) {
                stopSelection();
            } else ui.postDelayed(this, 40);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null) { finish(); return; }
        buildUi();
        File source = new File(path);
        worker.execute(() -> {
            try {
                VideoTrimExporter.Clip inspected = VideoTrimExporter.inspect(source, cancelled);
                VideoEditRecipe.Loaded restored = VideoEditRecipe.loadOrdered(getFilesDir(), source, inspected.durationUs());
                inspected.checkSource();
                ui.post(() -> {
                    if (destroyed) return;
                    clip = inspected;
                    keepAudio = restored.selection.keepAudio;
                    settingsWritable = restored.writable;
                    int restoredStart = Math.min(STEPS - 1, (int) Math.round(restored.selection.startUs * (double) STEPS / inspected.durationUs()));
                    int restoredEnd = Math.max(restoredStart + 1,
                            (int) Math.round(restored.selection.endUs * (double) STEPS / inspected.durationUs()));
                    start.setProgress(restoredStart);
                    end.setProgress(restoredEnd);
                    lastSelection = currentSelection();
                    settingsReady = true;
                    video.setVideoURI(Uri.fromFile(source));
                    updateRange();
                    editStatus.setText(restored.notice == null ? "Range and sound kept on this device" : restored.notice);
                    status.setText("Ready. Original stays unchanged.");
                    setControls();
                });
            } catch (Exception e) {
                final String message = e.getMessage() == null ? "Cannot open clip" : e.getMessage();
                ui.post(() -> { if (!destroyed) status.setText(message); });
            }
        });
    }

    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
    private Button button(String title, LinearLayout parent) {
        Button button = new Button(this);
        button.setText(title); button.setAllCaps(false);
        parent.addView(button, new LinearLayout.LayoutParams(0, dp(48), 1));
        return button;
    }
    private TextView label(String text, LinearLayout parent) {
        TextView label = new TextView(this);
        label.setText(text); label.setTextColor(Color.LTGRAY); label.setTextSize(13);
        label.setPadding(dp(10), dp(4), dp(10), dp(4));
        parent.addView(label);
        return label;
    }
    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(6), dp(28), dp(6), dp(8));
        LinearLayout top = new LinearLayout(this);
        Button back = button("Back", top); back.setOnClickListener(v -> finish());
        TextView title = new TextView(this);
        title.setText("Video trim"); title.setTextColor(Color.WHITE); title.setTextSize(18);
        title.setGravity(Gravity.CENTER);
        top.addView(title, new LinearLayout.LayoutParams(0, dp(48), 2));
        sound = button("Sound: on", top);
        sound.setVisibility(android.view.View.GONE);
        sound.setOnClickListener(v -> {
            keepAudio = !keepAudio;
            applyPreviewSound();
            rememberSettings();
            setControls();
        });
        root.addView(top);
        video = new VideoView(this);
        root.addView(video, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        // All seeking belongs to the range preview so its completion can be matched to a request.
        video.setOnPreparedListener(player -> {
            previewPlayer = player; prepared = true;
            applyPreviewSound();
            seekInFlight = false; requestedPreview = -1; seekingPreview = -1;
            player.setOnSeekCompleteListener(this::previewSeekComplete);
            setControls();
        });
        video.setOnCompletionListener(player -> { if (playingSelection) stopSelection(); });
        video.setOnErrorListener((player, what, extra) -> {
            prepared = false; stopSelection();
            status.setText("This phone cannot preview the clip. A supported clip can still be exported.");
            setControls(); return true;
        });
        label("Copy a range without re-encoding. Supports this app's AVC/HEVC MP4 clips with optional AAC sound.", root);
        label("Cuts snap outward to nearby keyframes. Preview range and saved copy use the shown times; playback seeking can be approximate.", root);
        label("Start", root);
        start = new SeekBar(this); start.setMax(STEPS); root.addView(start);
        label("End", root);
        end = new SeekBar(this); end.setMax(STEPS); end.setProgress(STEPS); root.addView(end);
        SeekBar.OnSeekBarChangeListener changes = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser) {
                    stopSelection();
                    if (start.getProgress() >= end.getProgress()) {
                        if (bar == start) start.setProgress(Math.max(0, end.getProgress() - 1));
                        else end.setProgress(Math.min(STEPS, start.getProgress() + 1));
                    }
                    updateRange();
                    rememberSettings();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        };
        start.setOnSeekBarChangeListener(changes); end.setOnSeekBarChangeListener(changes);
        range = label("Reading clip...", root);
        editStatus = label("", root);
        status = label("Checking clip...", root);
        LinearLayout actions = new LinearLayout(this);
        preview = button("Preview range", actions);
        preview.setOnClickListener(v -> {
            if (playingSelection || requestedPreview >= 0) stopSelection(); else previewRange();
        });
        export = button("Export copy", actions);
        export.setOnClickListener(v -> exportCopy());
        cancel = button("Cancel", actions);
        cancel.setOnClickListener(v -> { cancelled.set(true); cancel.setEnabled(false); status.setText("Cancelling export..."); });
        root.addView(actions);
        setContentView(root);
        setControls();
    }

    private static String time(long us) {
        return String.format(Locale.US, "%d:%06.3f", us / 60000000, (us % 60000000) / 1000000.0);
    }
    private void updateRange() {
        if (clip == null) return;
        try {
            VideoEditRecipe.Selection selection = currentSelection();
            plan = clip.plan(selection.startUs, selection.endUs);
            range.setText("Copy: " + time(plan.startUs - clip.firstUs) + " - " + time(plan.endUs - clip.firstUs)
                    + "  (" + time(plan.endUs - plan.startUs) + ")");
        } catch (IllegalArgumentException e) {
            plan = null; range.setText("Choose a longer range");
        }
        setControls();
    }
    private void setControls() {
        boolean ready = clip != null && plan != null && !exporting;
        start.setEnabled(clip != null && !exporting); end.setEnabled(clip != null && !exporting);
        preview.setEnabled(ready && prepared); export.setEnabled(ready);
        preview.setText(playingSelection ? "Pause" : requestedPreview >= 0 ? "Cancel preview" : "Preview range");
        cancel.setEnabled(exporting && !cancelled.get());
        sound.setVisibility(clip != null && clip.audioTrack >= 0 ? android.view.View.VISIBLE : android.view.View.GONE);
        sound.setText(keepAudio ? "Sound: on" : "Sound: off");
        sound.setEnabled(clip != null && !exporting);
    }
    private void applyPreviewSound() {
        if (prepared && previewPlayer != null) previewPlayer.setVolume(keepAudio ? 1f : 0f, keepAudio ? 1f : 0f);
    }
    private VideoEditRecipe.Selection currentSelection() {
        long duration = clip.durationUs();
        long requestedStart = duration * start.getProgress() / STEPS;
        long requestedEnd = Math.max(requestedStart + 1, duration * end.getProgress() / STEPS);
        return new VideoEditRecipe.Selection(requestedStart, requestedEnd, duration, keepAudio);
    }
    private void rememberSettings() {
        if (!settingsReady || !settingsWritable || plan == null) return;
        VideoEditRecipe.Selection selection = currentSelection();
        if (selection.same(lastSelection)) return;
        lastSelection = selection; settingsDirty = true;
        if (pendingSettings != null) pendingSettings.cancel(false);
        editStatus.setText("Keeping range and sound...");
        VideoTrimExporter.Clip source = clip;
        pendingSettings = PhotoEditRecipe.IO.schedule(() -> writeSettings(source, selection), 450, TimeUnit.MILLISECONDS);
    }
    private void flushSettings() {
        if (!settingsReady || !settingsWritable || !settingsDirty) return;
        if (pendingSettings != null) pendingSettings.cancel(false);
        VideoTrimExporter.Clip source = clip;
        VideoEditRecipe.Selection selection = lastSelection;
        // Mark queued synchronously: later lifecycle callbacks must not enqueue stale duplicate writes.
        settingsDirty = false;
        PhotoEditRecipe.IO.execute(() -> writeSettings(source, selection));
    }
    private void writeSettings(VideoTrimExporter.Clip source, VideoEditRecipe.Selection selection) {
        try {
            VideoEditRecipe.save(getFilesDir(), source.source, source.length, source.modified, selection);
            ui.post(() -> {
                if (!destroyed && selection.same(lastSelection)) {
                    settingsDirty = false;
                    editStatus.setText("Range and sound saved on this device");
                }
            });
        } catch (Exception e) {
            ui.post(() -> {
                if (!destroyed && selection.same(lastSelection)) {
                    settingsDirty = true;
                    editStatus.setText("Could not keep settings. You can still export a copy.");
                }
            });
        }
    }
    private void stopSelection() {
        previewGeneration++; requestedPreview = -1;
        playingSelection = false; ui.removeCallbacks(stopAtEnd);
        if (prepared) video.pause();
        if (export != null) setControls();
    }
    private void previewRange() {
        if (!prepared || previewPlayer == null || plan == null) return;
        stopSelection();
        requestedPreview = previewGeneration;
        requestedPositionMs = (plan.startUs - clip.firstUs) / 1000;
        if (!seekInFlight) issuePreviewSeek();
        setControls();
    }
    private void issuePreviewSeek() {
        seekInFlight = true; seekingPreview = requestedPreview;
        previewPlayer.seekTo(requestedPositionMs, MediaPlayer.SEEK_CLOSEST_SYNC);
    }
    private void previewSeekComplete(MediaPlayer player) {
        if (destroyed || !prepared || player != previewPlayer || !seekInFlight) return;
        seekInFlight = false;
        if (requestedPreview < 0) return; // Cancelled, range changed, exported, or screen stopped.
        if (seekingPreview != requestedPreview || requestedPreview != previewGeneration) {
            // Serialize requests: a superseded seek must finish before the newest one is issued.
            issuePreviewSeek();
            return;
        }
        requestedPreview = -1;
        video.start(); playingSelection = true;
        setControls();
        ui.postDelayed(stopAtEnd, 40);
    }

    private void exportCopy() {
        if (clip == null || plan == null || exporting) return;
        stopSelection();
        exporting = true; cancelled.set(false); lastPercent = -1;
        status.setText("Exporting copy..."); setControls();
        VideoTrimExporter.Clip source = clip;
        VideoTrimPlan selected = plan;
        boolean selectedSound = keepAudio;
        worker.execute(() -> {
            try {
                File copy = VideoTrimExporter.export(getApplicationContext(), source, selected, selectedSound, cancelled, percent -> {
                    if (percent == lastPercent) return;
                    lastPercent = percent;
                    ui.post(() -> { if (!destroyed && exporting && !cancelled.get()) status.setText("Exporting copy: " + percent + "%"); });
                });
                showExportResult("Saved copy: " + copy.getName());
            } catch (VideoTrimExporter.Cancelled e) {
                showExportResult("Export cancelled. Original unchanged.");
            } catch (Exception e) {
                showExportResult(e.getMessage() == null ? "Could not export copy" : e.getMessage());
            }
        });
    }
    @Override protected void onPause() {
        // Queue the close flush before the next Activity can inspect/load this source.
        flushSettings();
        super.onPause();
    }
    private void showExportResult(String message) {
        ui.post(() -> {
            if (destroyed) return;
            exporting = false; status.setText(message); setControls();
        });
    }
    @Override protected void onStop() {
        stopSelection();
        super.onStop();
    }
    @Override protected void onDestroy() {
        flushSettings();
        destroyed = true; cancelled.set(true);
        previewGeneration++; requestedPreview = -1; previewPlayer = null;
        ui.removeCallbacks(stopAtEnd);
        if (video != null) video.stopPlayback();
        worker.shutdownNow();
        super.onDestroy();
    }
}
