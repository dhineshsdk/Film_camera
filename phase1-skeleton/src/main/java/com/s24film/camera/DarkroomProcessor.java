package com.s24film.camera;

import android.graphics.Bitmap;
import android.graphics.Matrix;

/** CPU edit pipeline for the darkroom: geometry first, then tone, colour, vignette and grain. */
final class DarkroomProcessor {
    static final String[] CROP_NAMES = {"Original", "1:1", "4:5", "3:2", "16:9"};
    private static final double[] CROP_RATIO = {0, 1, 4d / 5d, 3d / 2d, 16d / 9d};

    static final class Params {
        float ev, contrast, sat, warmth, tint, fade, vignette, grain;   // sat is a multiplier delta, rest -1..1 / 0..1
        boolean mono;
        int rot;    // quarter turns clockwise
        int crop;   // index into CROP_NAMES

        // Volumetric Halide
        int depthPreset = 0; // 0=None, 1=Amber, 2=Cyan, 3=Aero, 4=Delta, 5=WKW, 6=3D Light, 7=Particles
        float lightX = 0.5f, lightY = 0.45f, lightZ = 0.35f, lightEv = 1.5f;
        float rimPower = 2.4f;
        float depthArtMix = 1.0f;

        Params copy() {
            Params p = new Params();
            p.ev = ev; p.contrast = contrast; p.sat = sat; p.warmth = warmth; p.tint = tint;
            p.fade = fade; p.vignette = vignette; p.grain = grain; p.mono = mono; p.rot = rot; p.crop = crop;
            p.depthPreset = depthPreset;
            p.lightX = lightX; p.lightY = lightY; p.lightZ = lightZ; p.lightEv = lightEv;
            p.rimPower = rimPower; p.depthArtMix = depthArtMix;
            return p;
        }
    }

    private DarkroomProcessor() { }

    /** Centre-crop bounds {x, y, width, height} in the frame after quarter-turn rotation.
     * Non-square frames retain their rotated orientation; square frames use the named ratio.
     * Thus 4:5 is upright on a portrait or square source and 5:4 on a landscape source.
     */
    static int[] geometryBounds(int width, int height, int rotation, int crop) {
        if (width <= 0 || height <= 0 || crop < 0 || crop >= CROP_RATIO.length)
            throw new IllegalArgumentException("Invalid crop bounds");
        int w = (rotation & 1) == 0 ? width : height;
        int h = (rotation & 1) == 0 ? height : width;
        int cw = w, ch = h;
        double ratio = CROP_RATIO[crop];
        if (ratio > 0) {
            if (h > w) ratio = Math.min(ratio, 1 / ratio);
            else if (w > h) ratio = Math.max(ratio, 1 / ratio);
            if ((double) w / h > ratio) cw = Math.max(1, Math.min(w, (int) Math.round(h * ratio)));
            else ch = Math.max(1, Math.min(h, (int) Math.round(w / ratio)));
        }
        return new int[]{(w - cw) / 2, (h - ch) / 2, cw, ch};
    }

    /** Rotate and centre-crop only (also what the "compare" view shows). */
    static Bitmap geometry(Bitmap src, Params p) {
        int[] bounds = geometryBounds(src.getWidth(), src.getHeight(), p.rot, p.crop);
        Bitmap b = src;
        if ((p.rot & 3) != 0) {
            Matrix m = new Matrix();
            m.postRotate(90f * (p.rot & 3));
            b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        }
        if (bounds[2] != b.getWidth() || bounds[3] != b.getHeight())
            b = Bitmap.createBitmap(b, bounds[0], bounds[1], bounds[2], bounds[3]);
        return b;
    }

    static Bitmap process(Bitmap src, Params p) {
        Bitmap g = geometry(src, p);
        int w = g.getWidth(), h = g.getHeight();
        int[] px = new int[w * h];
        g.getPixels(px, 0, w, 0, 0, w, h);

        int[] lut = new int[256];
        float gain = (float) Math.pow(2.0, p.ev * 2.0);
        float c = 1f + p.contrast * 0.8f;
        float lift = p.fade * 0.18f;
        for (int i = 0; i < 256; i++) {
            float x = (float) Math.pow(i / 255f, 2.2);
            x = (float) Math.pow(Math.min(1f, x * gain), 1f / 2.2f);
            x = (x - 0.5f) * c + 0.5f;
            x = lift + x * (1f - lift);
            lut[i] = clamp((int) (x * 255f + 0.5f));
        }

        float sat = Math.max(0f, 1f + p.sat);
        float rGain = 1f + 0.18f * p.warmth, bGain = 1f - 0.18f * p.warmth, gGain = 1f - 0.10f * p.tint;
        float vig = p.vignette, grain = p.grain * 30f;
        float cx = (w - 1) / 2f, cy = (h - 1) / 2f, inv = 1f / (cx * cx + cy * cy);
        int seed = 0x2545F491;
        for (int y = 0; y < h; y++) {
            float dy = (y - cy) * (y - cy);
            for (int x = 0; x < w; x++) {
                int i = y * w + x, v = px[i];
                float r = lut[(v >> 16) & 255], gg = lut[(v >> 8) & 255], b = lut[v & 255];
                float l = 0.2126f * r + 0.7152f * gg + 0.0722f * b;
                if (p.mono) { r = gg = b = l; } else {
                    r = l + (r - l) * sat; gg = l + (gg - l) * sat; b = l + (b - l) * sat;
                    r *= rGain; gg *= gGain; b *= bGain;
                }
                if (vig > 0f) {
                    float d = ((x - cx) * (x - cx) + dy) * inv;
                    float f = 1f - vig * d * d * 1.6f - vig * d * 0.2f;
                    r *= f; gg *= f; b *= f;
                }
                if (grain > 0f) {
                    seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5;
                    float n = ((seed & 0xFFFF) / 32767.5f - 1f) * grain * (1f - Math.abs(l - 128f) / 170f);
                    r += n; gg += n; b += n;
                }
                px[i] = 0xFF000000 | (clamp((int) r) << 16) | (clamp((int) gg) << 8) | clamp((int) b);
            }
        }

        if (p.depthPreset > 0) {
            float lx = p.lightX * w, ly = p.lightY * h;
            float lz = p.lightZ;
            float lGain = (float) Math.pow(2.0, p.lightEv);
            float rimPow = p.rimPower;
            float mixAmt = p.depthArtMix;

            for (int y = 0; y < h; y++) {
                float vNorm = (float) y / h;
                for (int x = 0; x < w; x++) {
                    int i = y * w + x;
                    int col = px[i];
                    float cr = (col >> 16) & 255;
                    float cg = (col >> 8) & 255;
                    float cb = col & 255;
                    float lum = (0.2126f * cr + 0.7152f * cg + 0.0722f * cb) / 255.0f;
                    float d = Math.max(0.0f, Math.min(1.0f, lum * 0.75f + (1.0f - vNorm) * 0.25f));

                    float dx = (x - lx) / w;
                    float dy = (y - ly) / h;
                    float dz = d - lz;
                    float distSq = dx * dx + dy * dy + dz * dz * 4.0f;
                    float atten = 1.0f / (1.0f + 4.5f * distSq);
                    float lightTerm = atten * lGain;

                    float outR = cr, outG = cg, outB = cb;
                    if (p.depthPreset == 1) { // DA-1 Amber
                        float r0 = d < 0.5f ? (d * 2.0f * 255f) : 255f;
                        float g0 = d < 0.5f ? (d * 2.0f * 70f) : (70f + (d - 0.5f) * 2.0f * 185f);
                        float b0 = d > 0.6f ? ((d - 0.6f) * 2.5f * 220f) : 0f;
                        outR = r0 * lightTerm; outG = g0 * lightTerm; outB = b0 * lightTerm;
                    } else if (p.depthPreset == 2) { // DA-2 Cyan/Red
                        float rim = (float) Math.pow(Math.abs(lum - 0.5f) * 2.0f, rimPow);
                        outR = (255f * lum * lightTerm) + (200f * (1f - d) * rim);
                        outG = (50f * lum) + (140f * (1f - d));
                        outB = (30f * lum) + (220f * (1f - d));
                    } else if (p.depthPreset == 3) { // DA-3 Aerochrome
                        outR = cr * 0.2f + cg * 1.4f * lightTerm;
                        outG = cg * 0.4f + cb * 0.2f;
                        outB = cb * 0.3f + cr * 0.2f;
                    } else if (p.depthPreset == 4) { // DA-4 Delta 3200
                        float mono = (float) Math.pow(lum, 1.4f) * 255f * lightTerm;
                        outR = outG = outB = mono;
                    } else if (p.depthPreset == 5) { // DA-5 WKW 2046
                        outR = cr * 1.3f * lightTerm;
                        outG = cg * 1.1f + 30f * d;
                        outB = cb * 0.6f + 60f * (1f - d);
                    } else if (p.depthPreset == 6) { // 3D Point Light
                        outR = cr * (0.4f + lightTerm * 0.9f);
                        outG = cg * (0.4f + lightTerm * 0.9f);
                        outB = cb * (0.4f + lightTerm * 0.85f);
                    } else if (p.depthPreset == 7) { // Particles
                        float curl = (float) Math.sin(x * 0.08f + y * 0.08f + d * 6.28f);
                        outR = cr * (0.8f + curl * 0.3f) + 40f * lightTerm;
                        outG = cg * (0.8f + curl * 0.3f) + 20f * lightTerm;
                        outB = cb * (0.8f + curl * 0.3f);
                    } else if (p.depthPreset == 8) { // Tintype 1851 (Wet Plate Collodion)
                        float ortho = (cr * 0.03f + cg * 0.27f + cb * 0.70f) / 255.0f;
                        float cornerDist = (float) Math.max(Math.abs((float) x / w - 0.5f), Math.abs((float) y / h - 0.5f)) * 2.0f;
                        float pool = (float) Math.pow(cornerDist, 3.5f) * 0.4f;
                        float sDensity = Math.min(1.0f, (float) Math.pow(ortho * (1.0f + pool), 1.6f) * lightTerm);
                        float clipVig = cornerDist > 0.92f ? (1.0f - (cornerDist - 0.92f) * 10.0f) : 1.0f;
                        clipVig = Math.max(0.0f, clipVig);
                        outR = (12f + sDensity * 235f) * clipVig;
                        outG = (9f + sDensity * 230f) * clipVig;
                        outB = (5f + sDensity * 220f) * clipVig;
                    } else if (p.depthPreset == 9) { // Ambrotype (Glass Plate)
                        float ortho = (cr * 0.03f + cg * 0.27f + cb * 0.70f) / 255.0f;
                        float sDensity = Math.min(1.0f, (float) Math.pow(ortho, 1.8f) * lightTerm);
                        outR = 4f + sDensity * 230f;
                        outG = 4f + sDensity * 235f;
                        outB = 6f + sDensity * 250f;
                    } else if (p.depthPreset == 10) { // Daguerreotype 1839 (Mercury Mirror)
                        float sDensity = Math.min(1.0f, (float) Math.pow(lum, 1.5f) * lightTerm);
                        float tilt = (p.lightX - 0.5f) * 2.0f;
                        float mirrorFactor = Math.max(0.0f, Math.min(1.0f, (tilt + 0.5f)));
                        float dagLum = sDensity * (1.0f - mirrorFactor) + (1.0f - sDensity) * mirrorFactor;
                        outR = dagLum * 235f;
                        outG = dagLum * 230f;
                        outB = dagLum * 225f;
                    } else if (p.depthPreset == 11) { // Newton Rings (Thin-Film Interference)
                        float opd = (d * 1200f + (x * 0.05f + y * 0.05f)) * 3.14159f;
                        float irR = 0.5f * (1.0f + (float) Math.cos(opd / 650.0f));
                        float irG = 0.5f * (1.0f + (float) Math.cos(opd / 532.0f));
                        float irB = 0.5f * (1.0f + (float) Math.cos(opd / 450.0f));
                        outR = cr * (0.5f + irR * 1.5f * lightTerm);
                        outG = cg * (0.5f + irG * 1.5f * lightTerm);
                        outB = cb * (0.5f + irB * 1.5f * lightTerm);
                    } else if (p.depthPreset == 12) { // Knife-Edge Diffraction
                        float fringe = (float) Math.sin((x + y) * 0.4f) * (float) Math.exp(-Math.abs(lum - 0.5f) * 4.0f);
                        float diff = Math.max(0.0f, 1.0f + fringe * 0.8f * lightTerm);
                        outR = cr * diff;
                        outG = cg * diff * 0.95f;
                        outB = cb * diff * 1.1f;
                    } else if (p.depthPreset == 13) { // Soap Bubble Iridescence
                        float bubbleWave = (float) Math.sin(d * 18.0f + (x * 0.02f));
                        outR = cr * 0.6f + (bubbleWave > 0 ? bubbleWave * 180f : 20f);
                        outG = cg * 0.6f + ((float) Math.cos(d * 14.0f) * 120f + 30f);
                        outB = cb * 0.6f + ((float) Math.sin(d * 22.0f) * 200f + 40f);
                    } else if (p.depthPreset == 14) { // Cymatic Resonance (Acoustic Standing Waves)
                        float m = 5.0f, n = 3.0f;
                        float u = ((float) x / w - 0.5f) * 2.0f;
                        float v = ((float) y / h - 0.5f) * 2.0f;
                        float wave1 = (float) (Math.cos(m * Math.PI * u * 0.5) * Math.cos(n * Math.PI * v * 0.5));
                        float wave2 = (float) (Math.cos(n * Math.PI * u * 0.5) * Math.cos(m * Math.PI * v * 0.5));
                        float chladni = Math.abs(wave1 - wave2);
                        float nodal = (float) Math.exp(-chladni * 10.0);
                        float acousticMod = 1.0f + (nodal * 0.4f - 0.15f) * lightTerm;
                        outR = cr * acousticMod;
                        outG = cg * acousticMod;
                        outB = cb * acousticMod * 1.05f;
                    } else if (p.depthPreset == 15) { // Cosmic Spark Chamber (Relativistic Muon Tracks)
                        float trackHash = (float) Math.sin((x * 0.05f - y * 0.08f) * 1.5f);
                        float muonLine = Math.abs(trackHash) < 0.04f ? (1.0f - Math.abs(trackHash) / 0.04f) : 0f;
                        outR = cr + muonLine * 180f * lightTerm;
                        outG = cg + muonLine * 220f * lightTerm;
                        outB = cb + muonLine * 255f * lightTerm;
                    }

                    px[i] = 0xFF000000 | (clamp((int) (cr * (1f - mixAmt) + outR * mixAmt)) << 16)
                                      | (clamp((int) (cg * (1f - mixAmt) + outG * mixAmt)) << 8)
                                      | clamp((int) (cb * (1f - mixAmt) + outB * mixAmt));
                }
            }
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }

    private static int clamp(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }
}
