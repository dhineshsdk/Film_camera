package com.s24film.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaScannerConnection;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * LightLoopExporter:
 * Renders an offline 3D Lissajous orbit light loop (3.0 seconds, 30 fps, 90 frames) around a
 * captured still frame + monocular depth map, encoding directly to an H.264 MP4 loop.
 */
public final class LightLoopExporter {
    private static final String TAG = "S24FilmLoop";
    private static final File STORAGE_DIR = new File("/sdcard/DCIM/S24Film");
    private static final String MIME_TYPE = MediaFormat.MIMETYPE_VIDEO_AVC;

    public interface Callback {
        void onProgress(int percent);
        void onSuccess(String mp4Path);
        void onError(String message);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "LightLoopExporter");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });

    private LightLoopExporter() {}

    public static void exportLoopAsync(
            Context context,
            Bitmap sourceBmp,
            float[] depthMap,
            int depthW,
            int depthH,
            int preset,
            float lightEv,
            float rimPower,
            float depthArtMix,
            Callback callback) {

        if (sourceBmp == null || depthMap == null || depthW <= 0 || depthH <= 0) {
            if (callback != null) callback.onError("Invalid source image or depth map");
            return;
        }

        Handler mainHandler = new Handler(Looper.getMainLooper());

        EXECUTOR.execute(() -> {
            try {
                if (!STORAGE_DIR.exists()) STORAGE_DIR.mkdirs();
                String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                File outFile = new File(STORAGE_DIR, "VID_VOL_LOOP_" + timestamp + ".mp4");

                int targetW = 720;
                int targetH = 960; // 3:4 aspect ratio
                int fps = 30;
                int totalFrames = 90; // 3 seconds loop
                int bitrate = 10_000_000; // 10 Mbps

                // Prepare downscaled image & depth map for fast rendering
                Bitmap scaledBmp = Bitmap.createScaledBitmap(sourceBmp, targetW, targetH, true);
                int[] pixels = new int[targetW * targetH];
                scaledBmp.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH);
                if (scaledBmp != sourceBmp) scaledBmp.recycle();

                // Compute normal vectors from depth map
                float[] normals = computeNormals(depthMap, depthW, depthH, targetW, targetH);

                // Configure MediaCodec
                MediaFormat format = MediaFormat.createVideoFormat(MIME_TYPE, targetW, targetH);
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar);
                format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
                format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
                format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

                MediaCodec encoder = MediaCodec.createEncoderByType(MIME_TYPE);
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                encoder.start();

                MediaMuxer muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                int trackIndex = -1;
                boolean muxerStarted = false;

                MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
                byte[] yuvFrame = new byte[targetW * targetH * 3 / 2];
                int[] frameRgb = new int[targetW * targetH];

                float intensity = (float) Math.pow(2.0, lightEv) * 2.5f;

                for (int frameIdx = 0; frameIdx < totalFrames; frameIdx++) {
                    // Lissajous 3D orbit
                    double t = (double) frameIdx / totalFrames;
                    float lightX = 0.5f + 0.32f * (float) Math.sin(2.0 * Math.PI * t);
                    float lightY = 0.45f + 0.22f * (float) Math.cos(2.0 * Math.PI * t);
                    float lightZ = 0.35f + 0.22f * (float) Math.sin(4.0 * Math.PI * t);

                    // Render volumetric shading for this frame
                    renderFrame(pixels, depthMap, depthW, depthH, normals, targetW, targetH,
                            lightX, lightY, lightZ, intensity, rimPower, depthArtMix, preset, frameRgb);

                    // Convert RGB to NV12 (YUV420SemiPlanar)
                    rgbToNv12(frameRgb, targetW, targetH, yuvFrame);

                    // Feed to encoder
                    int inputBufferId = encoder.dequeueInputBuffer(100_000);
                    if (inputBufferId >= 0) {
                        ByteBuffer inputBuffer = encoder.getInputBuffer(inputBufferId);
                        if (inputBuffer != null) {
                            inputBuffer.clear();
                            inputBuffer.put(yuvFrame);
                            long ptsUs = (long) (frameIdx * (1_000_000.0 / fps));
                            encoder.queueInputBuffer(inputBufferId, 0, yuvFrame.length, ptsUs, 0);
                        }
                    }

                    // Drain output buffers
                    trackIndex = drainEncoder(encoder, muxer, bufferInfo, trackIndex, muxerStarted);
                    if (trackIndex >= 0) muxerStarted = true;

                    final int pct = (frameIdx + 1) * 90 / totalFrames;
                    mainHandler.post(() -> {
                        if (callback != null) callback.onProgress(pct);
                    });
                }

                // Send EOS
                int eosId = encoder.dequeueInputBuffer(100_000);
                if (eosId >= 0) {
                    encoder.queueInputBuffer(eosId, 0, 0, (long) (totalFrames * (1_000_000.0 / fps)), MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                }

                // Final drain
                drainEncoderUntilEos(encoder, muxer, bufferInfo, trackIndex);

                encoder.stop();
                encoder.release();
                muxer.stop();
                muxer.release();

                MediaScannerConnection.scanFile(context, new String[]{outFile.getAbsolutePath()}, new String[]{"video/mp4"}, null);
                Log.i(TAG, "Volumetric Light Loop saved: " + outFile.getAbsolutePath());

                mainHandler.post(() -> {
                    if (callback != null) {
                        callback.onProgress(100);
                        callback.onSuccess(outFile.getAbsolutePath());
                    }
                });

            } catch (Throwable t) {
                Log.e(TAG, "Light loop export error: " + t.getMessage(), t);
                mainHandler.post(() -> {
                    if (callback != null) callback.onError(t.getMessage());
                });
            }
        });
    }

    private static int drainEncoder(MediaCodec encoder, MediaMuxer muxer, MediaCodec.BufferInfo bufferInfo, int trackIndex, boolean muxerStarted) {
        while (true) {
            int outId = encoder.dequeueOutputBuffer(bufferInfo, 10_000);
            if (outId == MediaCodec.INFO_TRY_AGAIN_LATER) {
                break;
            } else if (outId == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) {
                    trackIndex = muxer.addTrack(encoder.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                }
            } else if (outId >= 0) {
                ByteBuffer outBuf = encoder.getOutputBuffer(outId);
                if (outBuf != null && (bufferInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size != 0 && muxerStarted) {
                    outBuf.position(bufferInfo.offset);
                    outBuf.limit(bufferInfo.offset + bufferInfo.size);
                    muxer.writeSampleData(trackIndex, outBuf, bufferInfo);
                }
                encoder.releaseOutputBuffer(outId, false);
            }
        }
        return trackIndex;
    }

    private static void drainEncoderUntilEos(MediaCodec encoder, MediaMuxer muxer, MediaCodec.BufferInfo bufferInfo, int trackIndex) {
        boolean eos = false;
        long startMs = System.currentTimeMillis();
        while (!eos && (System.currentTimeMillis() - startMs) < 3000) {
            int outId = encoder.dequeueOutputBuffer(bufferInfo, 20_000);
            if (outId >= 0) {
                if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    eos = true;
                }
                ByteBuffer outBuf = encoder.getOutputBuffer(outId);
                if (outBuf != null && bufferInfo.size != 0) {
                    outBuf.position(bufferInfo.offset);
                    outBuf.limit(bufferInfo.offset + bufferInfo.size);
                    muxer.writeSampleData(trackIndex, outBuf, bufferInfo);
                }
                encoder.releaseOutputBuffer(outId, false);
            }
        }
    }

    private static float[] computeNormals(float[] depthMap, int dw, int dh, int targetW, int targetH) {
        float[] normals = new float[targetW * targetH * 3];
        for (int y = 0; y < targetH; y++) {
            float sy = (float) y / (targetH - 1) * (dh - 1);
            int y0 = Math.max(0, (int) sy - 1), y1 = Math.min(dh - 1, (int) sy + 1);
            for (int x = 0; x < targetW; x++) {
                float sx = (float) x / (targetW - 1) * (dw - 1);
                int x0 = Math.max(0, (int) sx - 1), x1 = Math.min(dw - 1, (int) sx + 1);

                float dx = depthMap[y0 * dw + x1] - depthMap[y0 * dw + x0];
                float dy = depthMap[y1 * dw + (int) sx] - depthMap[y0 * dw + (int) sx];

                float nx = -dx * 18.0f;
                float ny = -dy * 18.0f;
                float nz = 1.0f;
                float invLen = (float) (1.0 / Math.sqrt(nx * nx + ny * ny + nz * nz));

                int idx = (y * targetW + x) * 3;
                normals[idx] = nx * invLen;
                normals[idx + 1] = ny * invLen;
                normals[idx + 2] = nz * invLen;
            }
        }
        return normals;
    }

    private static void renderFrame(
            int[] srcPixels, float[] depthMap, int dw, int dh, float[] normals,
            int w, int h, float lx, float ly, float lz, float intensity,
            float rimPower, float depthArtMix, int preset, int[] outPixels) {

        float kd = 4.5f;

        for (int y = 0; y < h; y++) {
            float v = (float) y / (h - 1);
            int dy = Math.min(dh - 1, (int) (v * dh));

            for (int x = 0; x < w; x++) {
                float u = (float) x / (w - 1);
                int dx = Math.min(dw - 1, (int) (u * dw));

                int pIdx = y * w + x;
                int nIdx = pIdx * 3;

                int rgb = srcPixels[pIdx];
                float r = ((rgb >> 16) & 0xFF) / 255.0f;
                float g = ((rgb >> 8) & 0xFF) / 255.0f;
                float b = (rgb & 0xFF) / 255.0f;

                float d = depthMap[dy * dw + dx];
                float nx = normals[nIdx];
                float ny = normals[nIdx + 1];
                float nz = normals[nIdx + 2];

                // 3D vector to light
                float lx_rel = lx - u;
                float ly_rel = ly - v;
                float lz_rel = lz - d;
                float distSq = lx_rel * lx_rel + ly_rel * ly_rel + lz_rel * lz_rel;
                float dist = (float) Math.sqrt(distSq);
                float invDist = dist > 0.001f ? 1.0f / dist : 1.0f;
                float ndotl = Math.max(0.0f, (nx * lx_rel + ny * ly_rel + nz * lz_rel) * invDist);
                float atten = 1.0f / (1.0f + kd * distSq);

                // Rim / silhouette mask
                float ndotv = Math.max(0.0f, nz);
                float coreMask = (float) Math.pow(ndotv, Math.max(0.5f, rimPower));

                // Direct lit albedo
                float litR = r * (ndotl * atten * intensity) * coreMask;
                float litG = g * (ndotl * atten * intensity) * coreMask;
                float litB = b * (ndotl * atten * intensity) * coreMask;

                // Ambient
                float ambR = r * 0.35f;
                float ambG = g * 0.35f;
                float ambB = b * 0.35f;

                float finalR = ambR + litR;
                float finalG = ambG + litG;
                float finalB = ambB + litB;

                // If Depth Art mix > 0, composite false-color LUT
                if (depthArtMix > 0.01f) {
                    float[] lut = evaluateDepthArt(d * coreMask, preset);
                    finalR = finalR * (1.0f - depthArtMix) + lut[0] * depthArtMix;
                    finalG = finalG * (1.0f - depthArtMix) + lut[1] * depthArtMix;
                    finalB = finalB * (1.0f - depthArtMix) + lut[2] * depthArtMix;
                }

                // Beer-Lambert fog
                float fog = (float) Math.exp(-1.5f * (1.0f - d) * (1.0f - d));
                finalR = finalR * fog + 0.05f * (1.0f - fog);
                finalG = finalG * fog + 0.08f * (1.0f - fog);
                finalB = finalB * fog + 0.12f * (1.0f - fog);

                int ir = Math.min(255, Math.max(0, (int) (finalR * 255.0f)));
                int ig = Math.min(255, Math.max(0, (int) (finalG * 255.0f)));
                int ib = Math.min(255, Math.max(0, (int) (finalB * 255.0f)));

                outPixels[pIdx] = 0xFF000000 | (ir << 16) | (ig << 8) | ib;
            }
        }
    }

    private static float[] evaluateDepthArt(float d, int preset) {
        d = Math.max(0.0f, Math.min(1.0f, d));
        if (preset == 0) { // DA_01 Amber
            if (d < 0.5f) {
                float t = d * 2.0f;
                return new float[]{0.05f + 0.95f * t, 0.008f + 0.262f * t, 0.0f};
            } else {
                float t = (d - 0.5f) * 2.0f;
                return new float[]{1.0f + 0.5f * t, 0.27f + 0.73f * t, 0.0f + 0.8f * t};
            }
        } else if (preset == 1) { // DA_02 Cyan / Crimson
            if (d < 0.4f) {
                float t = d / 0.4f;
                return new float[]{0.25f - 0.23f * t, 0.45f - 0.42f * t, 0.55f - 0.50f * t};
            } else {
                float t = (d - 0.4f) / 0.6f;
                return new float[]{0.02f + 1.2f * t, 0.03f + 0.1f * t, 0.05f + 0.05f * t};
            }
        } else if (preset == 2) { // DA_03 Aerochrome
            if (d < 0.5f) {
                float t = d * 2.0f;
                return new float[]{0.04f + 0.68f * t, 0.10f + 0.01f * t, 0.20f + 0.25f * t};
            } else {
                float t = (d - 0.5f) * 2.0f;
                return new float[]{0.72f + 0.5f * t, 0.11f + 0.1f * t, 0.45f - 0.2f * t};
            }
        } else if (preset == 3) { // DA_04 Delta 3200
            float v = d < 0.5f ? 0.01f + 0.24f * (d * 2.0f) : 0.25f + 0.75f * ((d - 0.5f) * 2.0f);
            return new float[]{v, v, v};
        } else { // DA_05 WKW Noir
            if (d < 0.5f) {
                float t = d * 2.0f;
                return new float[]{0.06f + 0.77f * t, 0.22f + 0.19f * t, 0.15f - 0.03f * t};
            } else {
                float t = (d - 0.5f) * 2.0f;
                return new float[]{0.83f + 0.3f * t, 0.41f - 0.3f * t, 0.12f + 0.2f * t};
            }
        }
    }

    private static void rgbToNv12(int[] argb, int width, int height, byte[] nv12) {
        final int frameSize = width * height;
        int yIndex = 0;
        int uvIndex = frameSize;

        for (int j = 0; j < height; j++) {
            for (int i = 0; i < width; i++) {
                int c = argb[j * width + i];
                int r = (c >> 16) & 0xFF;
                int g = (c >> 8) & 0xFF;
                int b = c & 0xFF;

                int y = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
                nv12[yIndex++] = (byte) Math.max(0, Math.min(255, y));

                if (j % 2 == 0 && i % 2 == 0) {
                    int u = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
                    int v = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
                    nv12[uvIndex++] = (byte) Math.max(0, Math.min(255, u));
                    nv12[uvIndex++] = (byte) Math.max(0, Math.min(255, v));
                }
            }
        }
    }
}
