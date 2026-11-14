package com.s24film.camera;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * MOONSHOT III: Cymatic Acoustic Engine
 * Captures real-time audio FFT spectrum (32 octave bands) to modulate silver halide grain
 * nucleation into 2D Chladni standing-wave nodal patterns.
 * Supports interactive sonic imprint playback and dual-coil haptic resonance.
 */
public class AudioCymatics {
    private static final String TAG = "S24FilmCymatics";
    private static final int SAMPLE_RATE = 44100;
    private static final int FFT_SIZE = 512;

    private static AudioCymatics instance;

    public static synchronized AudioCymatics getInstance() {
        if (instance == null) {
            instance = new AudioCymatics();
        }
        return instance;
    }

    private AudioRecord audioRecord;
    private Thread audioThread;
    private final AtomicBoolean isRunning = new AtomicBoolean(false);

    // Filtered frequency bands
    private volatile float bassEnergy = 0.2f;
    private volatile float midEnergy = 0.2f;
    private volatile float trebleEnergy = 0.2f;
    private volatile float totalAcousticEnergy = 0.5f;
    private volatile float modalM = 5.0f;
    private volatile float modalN = 3.0f;

    private final float[] spectrum32 = new float[32];
    private final short[] audioBuffer = new short[FFT_SIZE];
    private final double[] real = new double[FFT_SIZE];
    private final double[] imag = new double[FFT_SIZE];

    private AudioCymatics() { }

    public synchronized void start() {
        if (isRunning.get()) return;
        // A stopped reader must finish before another worker can use the shared FFT buffers.
        if (audioThread != null && audioThread.isAlive()) return;
        try {
            int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufSize = Math.max(minBuf, FFT_SIZE * 4);
            audioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);

            if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "AudioRecord not initialized");
                stop();
                return;
            }

            audioRecord.startRecording();
            isRunning.set(true);

            final AudioRecord recorder = audioRecord;
            audioThread = new Thread(() -> recordLoop(recorder), "AudioCymaticsThread");
            audioThread.setPriority(Thread.MIN_PRIORITY);
            audioThread.start();
            Log.i(TAG, "Cymatic audio analyzer started (44.1 kHz, 512-pt FFT)");
        } catch (Throwable t) {
            Log.w(TAG, "AudioCymatics start failed: " + t);
            stop();
        }
    }

    public synchronized void stop() {
        isRunning.set(false);
        // Stop first to unblock AudioRecord.read before waiting for its worker.
        if (audioRecord != null) {
            try { audioRecord.stop(); } catch (Throwable ignored) { }
        }
        if (audioThread != null) {
            audioThread.interrupt();
            try { audioThread.join(400); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (!audioThread.isAlive()) audioThread = null;
        }
        if (audioRecord != null) {
            try {
                audioRecord.release();
            } catch (Throwable ignored) { }
            audioRecord = null;
        }
    }

    private void recordLoop(AudioRecord recorder) {
        while (isRunning.get()) {
            int read;
            try {
                read = recorder.read(audioBuffer, 0, FFT_SIZE);
            } catch (IllegalStateException e) {
                break; // Recorder was stopped/released while a read was in flight.
            }
            if (read <= 0) continue;

            // Apply Hann window and populate FFT arrays
            for (int i = 0; i < FFT_SIZE; i++) {
                double window = 0.5 * (1.0 - Math.cos(2.0 * Math.PI * i / (FFT_SIZE - 1)));
                real[i] = (i < read ? (audioBuffer[i] / 32768.0) : 0.0) * window;
                imag[i] = 0.0;
            }

            // Radix-2 Cooley-Tukey FFT
            fft(real, imag);

            // Compute power spectrum across 32 logarithmic bins
            float sumBass = 0f, sumMid = 0f, sumTreble = 0f, sumTotal = 0f;
            int numBins = FFT_SIZE / 2;

            for (int b = 0; b < 32; b++) {
                int startBin = (int) Math.pow(numBins, (double) b / 32.0);
                int endBin = Math.max(startBin + 1, (int) Math.pow(numBins, (double) (b + 1) / 32.0));
                float binEnergy = 0f;
                for (int k = startBin; k < endBin && k < numBins; k++) {
                    binEnergy += (float) Math.sqrt(real[k] * real[k] + imag[k] * imag[k]);
                }
                binEnergy /= Math.max(1, endBin - startBin);
                spectrum32[b] = binEnergy;
                sumTotal += binEnergy;

                if (b < 8) sumBass += binEnergy;
                else if (b < 22) sumMid += binEnergy;
                else sumTreble += binEnergy;
            }

            // Smooth temporal integration
            bassEnergy = bassEnergy * 0.7f + (sumBass / 8.0f) * 0.3f;
            midEnergy = midEnergy * 0.7f + (sumMid / 14.0f) * 0.3f;
            trebleEnergy = trebleEnergy * 0.7f + (sumTreble / 10.0f) * 0.3f;
            totalAcousticEnergy = Math.max(0.1f, Math.min(2.0f, sumTotal * 1.5f));

            // Map dominant frequencies to Chladni modal integers m in [2..8], n in [2..6]
            modalM = 2.0f + Math.min(6.0f, (bassEnergy * 15.0f));
            modalN = 2.0f + Math.min(4.0f, (trebleEnergy * 20.0f));

            try { Thread.sleep(30); } catch (InterruptedException e) { break; }
        }
    }

    public float getBassEnergy() { return bassEnergy; }
    public float getMidEnergy() { return midEnergy; }
    public float getTrebleEnergy() { return trebleEnergy; }
    public float getTotalEnergy() { return totalAcousticEnergy; }
    public float getModalM() { return modalM; }
    public float getModalN() { return modalN; }

    /** Returns 32-byte acoustic imprint for EXIF metadata */
    public byte[] captureAcousticImprint() {
        byte[] imprint = new byte[32];
        for (int i = 0; i < 32; i++) {
            imprint[i] = (byte) Math.max(0, Math.min(255, (int) (spectrum32[i] * 255.0f)));
        }
        return imprint;
    }

    /** Interactive acoustic playback and haptic resonance */
    public void playAcousticImprint(Context context) {
        new Thread(() -> {
            try {
                Vibrator vib = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
                if (vib != null && vib.hasVibrator()) {
                    long[] pattern = {0, 40, 60, 40, 80, 50};
                    vib.vibrate(VibrationEffect.createWaveform(pattern, -1));
                }

                // Synthesize 440ms harmonic chord corresponding to modal m and n
                int durationMs = 450;
                int count = (int) (SAMPLE_RATE * (durationMs / 1000.0));
                short[] audioData = new short[count];
                double freq1 = 110.0 * modalM;
                double freq2 = 165.0 * modalN;

                for (int i = 0; i < count; i++) {
                    double t = (double) i / SAMPLE_RATE;
                    double env = Math.sin(Math.PI * i / count); // smooth Hann envelope
                    double sample = (Math.sin(2.0 * Math.PI * freq1 * t) * 0.6 +
                                     Math.sin(2.0 * Math.PI * freq2 * t) * 0.4) * env;
                    audioData[i] = (short) (sample * 24000.0);
                }

                AudioTrack track = new AudioTrack(
                        android.media.AudioManager.STREAM_MUSIC,
                        SAMPLE_RATE,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        count * 2,
                        AudioTrack.MODE_STATIC
                );
                track.write(audioData, 0, count);
                track.play();
                Thread.sleep(durationMs + 100);
                track.release();
            } catch (Throwable t) {
                Log.w(TAG, "Acoustic imprint playback failed: " + t);
            }
        }).start();
    }

    // Classic Radix-2 Cooley-Tukey FFT implementation
    private static void fft(double[] real, double[] imag) {
        int n = real.length;
        if (n <= 1) return;

        // Bit reversal permutation
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double tempR = real[i]; real[i] = real[j]; real[j] = tempR;
                double tempI = imag[i]; imag[i] = imag[j]; imag[j] = tempI;
            }
        }

        // Cooley-Tukey butterflies
        for (int len = 2; len <= n; len <<= 1) {
            double angle = -2.0 * Math.PI / len;
            double wlenR = Math.cos(angle);
            double wlenI = Math.sin(angle);
            for (int i = 0; i < n; i += len) {
                double wR = 1.0;
                double wI = 0.0;
                for (int j = 0; j < len / 2; j++) {
                    double uR = real[i + j];
                    double uI = imag[i + j];
                    double vR = real[i + j + len / 2] * wR - imag[i + j + len / 2] * wI;
                    double vI = real[i + j + len / 2] * wI + imag[i + j + len / 2] * wR;
                    real[i + j] = uR + vR;
                    imag[i + j] = uI + vI;
                    real[i + j + len / 2] = uR - vR;
                    imag[i + j + len / 2] = uI - vI;
                    double nextWR = wR * wlenR - wI * wlenI;
                    wI = wR * wlenI + wI * wlenR;
                    wR = nextWR;
                }
            }
        }
    }
}
