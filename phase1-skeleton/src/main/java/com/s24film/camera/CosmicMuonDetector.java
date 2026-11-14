package com.s24film.camera;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Artistic Cosmic Spark accompaniment. Randomly timed synthesized clicks and haptics;
 * this helper does not detect particles or read sensor ionization events.
 */
public class CosmicMuonDetector {
    private static final String TAG = "S24FilmCosmic";
    private static final int SAMPLE_RATE = 22050;

    private static CosmicMuonDetector instance;

    public static synchronized CosmicMuonDetector getInstance() {
        if (instance == null) {
            instance = new CosmicMuonDetector();
        }
        return instance;
    }

    private final AtomicBoolean isListening = new AtomicBoolean(false);
    private final Random random = new Random();
    private Thread backgroundThread;
    private AudioTrack geigerTrack;
    private short[] geigerClickBuffer;

    private CosmicMuonDetector() {
        initGeigerClick();
    }

    private void initGeigerClick() {
        // Synthesize an authentic sharp Geiger-Muller tube gas discharge click (8 ms)
        int length = (int) (SAMPLE_RATE * 0.008);
        geigerClickBuffer = new short[length];
        for (int i = 0; i < length; i++) {
            double decay = Math.exp(-i / (SAMPLE_RATE * 0.0015));
            double noise = (random.nextDouble() * 2.0 - 1.0);
            geigerClickBuffer[i] = (short) (noise * decay * 32000.0);
        }
    }

    public synchronized void start(Context context) {
        if (isListening.get()) return;
        if (backgroundThread != null && backgroundThread.isAlive()) return;
        isListening.set(true);

        backgroundThread = new Thread(() -> {
            Vibrator vib = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
            Log.i(TAG, "Cosmic Spark artistic accompaniment active (random timing)");

            while (isListening.get()) {
                // Random timing for the artistic effect; these are not detected particle events.
                int delay = 2500 + random.nextInt(6000);
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException e) {
                    break;
                }

                if (!isListening.get()) break;

                // Fire Geiger acoustic click and haptic micro-tick
                playGeigerClick();
                if (vib != null && vib.hasVibrator()) {
                    try {
                        vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK));
                    } catch (Throwable ignored) { }
                }
            }
        }, "CosmicMuonThread");
        backgroundThread.setPriority(Thread.MIN_PRIORITY);
        backgroundThread.start();
    }

    public synchronized void stop() {
        isListening.set(false);
        if (backgroundThread != null) {
            backgroundThread.interrupt();
            try { backgroundThread.join(400); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (!backgroundThread.isAlive()) backgroundThread = null;
        }
        if (geigerTrack != null) {
            try {
                geigerTrack.stop();
                geigerTrack.release();
            } catch (Throwable ignored) { }
            geigerTrack = null;
        }
    }

    public void playGeigerClick() {
        try {
            AudioTrack track = new AudioTrack(
                    android.media.AudioManager.STREAM_MUSIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    geigerClickBuffer.length * 2,
                    AudioTrack.MODE_STATIC
            );
            track.write(geigerClickBuffer, 0, geigerClickBuffer.length);
            track.play();
            // Release asynchronously after playback
            new Thread(() -> {
                try {
                    Thread.sleep(30);
                    track.release();
                } catch (Throwable ignored) { }
            }).start();
        } catch (Throwable t) {
            Log.w(TAG, "Geiger click playback error: " + t);
        }
    }
}
