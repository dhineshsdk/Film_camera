package com.s24film.camera;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import java.nio.ByteBuffer;
import java.util.List;

/* JADX INFO: loaded from: classes.dex */
final class DarkroomProcessor {
    static final String[] CROP_NAMES = {"Original", "1:1", "4:5", "3:2", "16:9"};
    private static final float[] CROP_RATIO = {0.0f, 1.0f, 0.8f, 1.5f, 1.7777778f};

    static final class Params {
        float contrast;
        int crop;
        float ev;
        float fade;
        float grain;
        boolean mono;
        int rot;
        float sat;
        float tint;
        float vignette;
        float warmth;

        Params() {
        }

        Params copy() {
            Params params = new Params();
            params.ev = this.ev;
            params.contrast = this.contrast;
            params.sat = this.sat;
            params.warmth = this.warmth;
            params.tint = this.tint;
            params.fade = this.fade;
            params.vignette = this.vignette;
            params.grain = this.grain;
            params.mono = this.mono;
            params.rot = this.rot;
            params.crop = this.crop;
            return params;
        }
    }

    private DarkroomProcessor() {
    }

    static Bitmap geometry(Bitmap src, Params p) {
        return geometry(src, p.rot, p.crop);
    }

    static Bitmap geometry(Bitmap src, int rot, int crop) {
        int iMax;
        int iMax2;
        int i = rot & 3;
        if (i != 0) {
            Matrix matrix = new Matrix();
            matrix.postRotate(i * 90.0f);
            src = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), matrix, true);
        }
        float[] fArr = CROP_RATIO;
        float f = fArr[Math.max(0, Math.min(fArr.length - 1, crop))];
        if (f > 0.0f) {
            int width = src.getWidth();
            int height = src.getHeight();
            float fMax = Math.max(f, 1.0f / f);
            if (height > width) {
                fMax = 1.0f / fMax;
            }
            float f2 = width;
            float f3 = height;
            if (f2 / f3 > fMax) {
                iMax2 = Math.max(1, Math.round(f3 * fMax));
                iMax = height;
            } else {
                iMax = Math.max(1, Math.round(f2 / fMax));
                iMax2 = width;
            }
            return (iMax2 == width && iMax == height) ? src : Bitmap.createBitmap(src, (width - iMax2) / 2, (height - iMax) / 2, iMax2, iMax);
        }
        return src;
    }

    public static float[] packParamsUbo144(DarkroomRecipe r, List<DarkroomCanvasView.HealStroke> heals, float seed) {
        float[] fArr = new float[144];
        fArr[8] = r.ev;
        fArr[9] = r.contrast;
        fArr[10] = r.saturation;
        fArr[11] = r.warmth;
        fArr[12] = r.tint;
        fArr[13] = r.fade;
        fArr[14] = r.vignette;
        fArr[15] = r.grain;
        fArr[16] = r.halation;
        fArr[17] = r.flashBalance;
        fArr[18] = r.developerMode;
        fArr[19] = r.adjacencyStrength;
        fArr[20] = r.dichroicC;
        fArr[21] = r.dichroicM;
        fArr[22] = r.dichroicY;
        fArr[23] = 0.0f;
        fArr[24] = r.splitGradeBw ? 1.0f : 0.0f;
        fArr[25] = r.grade00Soft;
        fArr[26] = r.grade5Hard;
        fArr[27] = seed;
        fArr[28] = r.depthRefocusEnabled ? 1.0f : 0.0f;
        fArr[29] = r.refocusDisp;
        fArr[30] = r.refocusFNumber;
        fArr[31] = r.depthMist;
        fArr[32] = r.relightMode;
        fArr[33] = (float) Math.toRadians(r.relightAzDeg);
        fArr[34] = (float) Math.toRadians(r.relightElDeg);
        fArr[35] = r.relightPower;
        fArr[36] = r.maskType;
        fArr[37] = r.depthSliceMin;
        fArr[38] = r.depthSliceMax;
        fArr[39] = r.maskFeather;
        int iMin = heals == null ? 0 : Math.min(16, heals.size());
        fArr[40] = r.maskEv;
        fArr[41] = r.maskWarmth;
        fArr[42] = r.maskSat;
        fArr[43] = iMin;
        fArr[44] = r.liftRgb[0];
        fArr[45] = r.liftRgb[1];
        fArr[46] = r.liftRgb[2];
        fArr[47] = r.gammaRgb[0];
        fArr[48] = r.gammaRgb[1];
        fArr[49] = r.gammaRgb[2];
        fArr[50] = r.gainRgb[0];
        fArr[51] = r.gainRgb[1];
        fArr[52] = r.gainRgb[2];
        fArr[53] = r.rot;
        for (int i = 0; i < 8; i++) {
            fArr[i + 56] = r.oklchHue[i];
            fArr[i + 64] = r.oklchChroma[i];
            fArr[i + 72] = r.oklchLight[i];
        }
        for (int i2 = 0; i2 < iMin; i2++) {
            DarkroomCanvasView.HealStroke healStroke = heals.get(i2);
            int i3 = (i2 * 4) + 80;
            fArr[i3] = healStroke.u;
            fArr[i3 + 1] = healStroke.v;
            fArr[i3 + 2] = healStroke.radius;
            fArr[i3 + 3] = 1.0f;
        }
        return fArr;
    }

    public static Bitmap gradeWithVulkan(Bitmap srcGeo, DarkroomRecipe r, List<DarkroomCanvasView.HealStroke> heals, float[] brush256, boolean uploadSrc, float[] outGpuMs1) {
        if (srcGeo == null) return null;
        Bitmap result;
        try {
            result = render(srcGeo, r, heals, brush256, uploadSrc, outGpuMs1);
        } catch (RuntimeException error) {
            android.util.Log.w("Studio", "Vulkan grade unavailable", error);
            result = null;
        }
        if (result != null) return result;
        return FilmResponse.apply(fallbackCpu(srcGeo, r, outGpuMs1), r.lookIndex);
    }

    private static Bitmap render(Bitmap src, DarkroomRecipe r, List<DarkroomCanvasView.HealStroke> heals,
            float[] brush, boolean upload, float[] timing) {
        if (upload) {
            Bitmap rgba = src.getConfig() == Bitmap.Config.ARGB_8888 ? src : src.copy(Bitmap.Config.ARGB_8888,false);
            ByteBuffer data = ByteBuffer.allocate(rgba.getByteCount());
            rgba.copyPixelsToBuffer(data);
            if (rgba != src) rgba.recycle();
            if (!VulkanRenderer.nativeDarkroomSetImage(data.array(), src.getWidth(), src.getHeight())) return null;
        }
        VulkanRenderer.nativeDarkroomSetCurves(r.evaluateCurveLut256());
        // The native spectral path expects scene data, while the editor loads a rendered JPEG.
        // Run its other controls once, then apply the display-referred stock response.
        VulkanRenderer.nativeDarkroomSetSpectral(-1,r.dichroicC,r.dichroicM,r.dichroicY,
                r.splitGradeBw,r.grade00Soft,r.grade5Hard);
        VulkanRenderer.nativeDarkroomSetBrush(brush);
        int[] dims=new int[2];
        float[] ms=new float[1];
        byte[] bytes=VulkanRenderer.nativeDarkroomGrade(packParamsUbo144(r,heals,0.37f),dims,ms);
        if (timing != null && timing.length>0) timing[0]=ms[0];
        if (bytes==null || dims[0]<=0 || dims[1]<=0 ||
                4L*dims[0]*dims[1]!=bytes.length) return null;
        boolean graded=FilmResponse.applyOpaque(bytes,r.lookIndex);
        Bitmap output=Bitmap.createBitmap(dims[0],dims[1],Bitmap.Config.ARGB_8888);
        output.copyPixelsFromBuffer(ByteBuffer.wrap(bytes));
        return graded ? output : FilmResponse.apply(output,r.lookIndex);
    }

    private static Bitmap fallbackCpu(Bitmap srcGeo, DarkroomRecipe r, float[] outGpuMs1) {
        if (outGpuMs1 != null && outGpuMs1.length > 0) {
            outGpuMs1[0] = -1.0f;
        }
        Params params = new Params();
        params.ev = r.ev / 2.0f;
        params.contrast = r.contrast;
        params.sat = r.saturation;
        params.warmth = r.warmth;
        params.tint = r.tint;
        params.fade = r.fade;
        params.vignette = r.vignette;
        params.grain = r.grain;
        params.mono = r.splitGradeBw;
        return process(srcGeo, params);
    }

    public static DarkroomExporter.ColorTransform createCubeTransform(DarkroomRecipe r) {
        return new RecipeCubeTransform(r);
    }

    static final class RecipeCubeTransform implements DarkroomExporter.ColorTransform {
        private final float bGain;
        private final float cSlope;
        private final float[] curves;
        private final float evGain;
        private final float gGain;
        private final DarkroomRecipe r;
        private final float rGain;
        private final float satMult;

        RecipeCubeTransform(DarkroomRecipe recipe) {
            DarkroomRecipe darkroomRecipeCopy = recipe.copy();
            this.r = darkroomRecipeCopy;
            darkroomRecipeCopy.clampInPlace();
            this.curves = darkroomRecipeCopy.evaluateCurveLut256();
            this.evGain = (float) Math.pow(2.0d, ((double) darkroomRecipeCopy.ev) * 1.5d);
            this.cSlope = (darkroomRecipeCopy.contrast * 0.85f) + 1.0f;
            this.satMult = Math.max(0.0f, darkroomRecipeCopy.saturation + 1.0f);
            this.rGain = ((float) Math.pow(10.0d, ((double) (-darkroomRecipeCopy.dichroicC)) * 0.32d)) * ((darkroomRecipeCopy.warmth * 0.22f) + 1.0f);
            this.gGain = ((float) Math.pow(10.0d, ((double) (-darkroomRecipeCopy.dichroicM)) * 0.32d)) * (1.0f - (darkroomRecipeCopy.tint * 0.14f));
            this.bGain = ((float) Math.pow(10.0d, ((double) (-darkroomRecipeCopy.dichroicY)) * 0.32d)) * (1.0f - (darkroomRecipeCopy.warmth * 0.22f));
        }

        @Override // com.s24film.camera.DarkroomExporter.ColorTransform
        public void mapRgb(float sr, float sg, float sb, float[] out3) {
            double dSrgbToLin = srgbToLin(sr) * ((double) this.evGain) * ((double) this.rGain);
            double dSrgbToLin2 = srgbToLin(sg) * ((double) this.evGain) * ((double) this.gGain);
            double dSrgbToLin3 = srgbToLin(sb) * ((double) this.evGain) * ((double) this.bGain);
            double dMax = Math.max(0.0d, ((dSrgbToLin - 0.18d) * ((double) this.cSlope)) + 0.18d);
            double dMax2 = Math.max(0.0d, ((dSrgbToLin2 - 0.18d) * ((double) this.cSlope)) + 0.18d);
            double dMax3 = Math.max(0.0d, ((dSrgbToLin3 - 0.18d) * ((double) this.cSlope)) + 0.18d);
            double d = (0.2126d * dMax) + (0.7152d * dMax2) + (0.0722d * dMax3);
            float f = this.satMult;
            float fLinToSrgb = linToSrgb((float) (((dMax - d) * ((double) f)) + d));
            float fLinToSrgb2 = linToSrgb((float) (((dMax2 - d) * ((double) f)) + d));
            float fLinToSrgb3 = linToSrgb((float) (d + ((dMax3 - d) * ((double) f))));
            float fClamp01 = clamp01(((this.r.gainRgb[0] + 1.0f) * fLinToSrgb) + (this.r.liftRgb[0] * (1.0f - fLinToSrgb)));
            float fClamp02 = clamp01(((this.r.gainRgb[1] + 1.0f) * fLinToSrgb2) + (this.r.liftRgb[1] * (1.0f - fLinToSrgb2)));
            float fClamp03 = clamp01(((this.r.gainRgb[2] + 1.0f) * fLinToSrgb3) + (this.r.liftRgb[2] * (1.0f - fLinToSrgb3)));
            float fPow = (float) Math.pow(Math.max(fClamp01, 1.0E-5f), Math.pow(2.0d, ((double) (-this.r.gammaRgb[0])) * 1.2d));
            float fPow2 = (float) Math.pow(Math.max(fClamp02, 1.0E-5f), Math.pow(2.0d, ((double) (-this.r.gammaRgb[1])) * 1.2d));
            float fPow3 = (float) Math.pow(Math.max(fClamp03, 1.0E-5f), Math.pow(2.0d, ((double) (-this.r.gammaRgb[2])) * 1.2d));
            float f2 = (fPow * 0.2126f) + (fPow2 * 0.7152f) + (fPow3 * 0.0722f);
            float fSampleLut = sampleLut(0, f2);
            if (f2 > 1.0E-4f) {
                float f3 = fSampleLut / f2;
                fPow = clamp01(fPow * f3);
                fPow2 = clamp01(fPow2 * f3);
                fPow3 = clamp01(fPow3 * f3);
            }
            float fSampleLut2 = sampleLut(1, fPow);
            float fSampleLut3 = sampleLut(2, fPow2);
            float fSampleLut4 = sampleLut(3, fPow3);
            if (this.r.splitGradeBw) {
                float f4 = (fSampleLut2 * 0.2126f) + (fSampleLut3 * 0.7152f) + (fSampleLut4 * 0.0722f);
                float fPow4 = (float) Math.pow(clamp01(f4), 0.68d);
                float fPow5 = (float) Math.pow(clamp01(f4), 1.65d);
                float fMax = Math.max(0.0f, Math.min(1.0f, this.r.grade5Hard / Math.max(this.r.grade00Soft + this.r.grade5Hard, 1.0E-4f)));
                fSampleLut2 = clamp01(((fPow4 * (1.0f - fMax)) + (fPow5 * fMax)) * (((this.r.grade00Soft + this.r.grade5Hard) * 0.5f) + 0.75f));
                fSampleLut3 = fSampleLut2;
                fSampleLut4 = fSampleLut3;
            }
            float f5 = this.r.fade * 0.16f;
            float f6 = 1.0f - f5;
            out3[0] = clamp01((fSampleLut2 * f6) + f5);
            out3[1] = clamp01((fSampleLut3 * f6) + f5);
            out3[2] = clamp01(f5 + (fSampleLut4 * f6));
            FilmResponse.map(out3,this.r.lookIndex);
        }

        private float sampleLut(int ch, float x) {
            float fClamp01 = clamp01(x) * 255.0f;
            int iMin = Math.min(254, (int) Math.floor(fClamp01));
            float f = fClamp01 - iMin;
            float[] fArr = this.curves;
            int i = (ch * 256) + iMin;
            return (fArr[i] * (1.0f - f)) + (fArr[i + 1] * f);
        }

        private static float clamp01(float v) {
            float f = 0.0f;
            if (v >= 0.0f) {
                f = 1.0f;
                if (v <= 1.0f) {
                    return v;
                }
            }
            return f;
        }

        private static double srgbToLin(float v) {
            double dClamp01 = clamp01(v);
            return dClamp01 <= 0.04045d ? dClamp01 / 12.92d : Math.pow((dClamp01 + 0.055d) / 1.055d, 2.4d);
        }

        private static float linToSrgb(float v) {
            double dMax = Math.max(0.0d, Math.min(1.0d, v));
            return (float) (dMax <= 0.0031308d ? dMax * 12.92d : (Math.pow(dMax, 0.4166666666666667d) * 1.055d) - 0.055d);
        }
    }

    static Bitmap process(Bitmap src, Params p) {
        float f;
        float f2;
        float f3;
        Bitmap bitmapGeometry = geometry(src, p);
        int width = bitmapGeometry.getWidth();
        int height = bitmapGeometry.getHeight();
        int[] iArr = new int[width];
        Bitmap bitmapCreateBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int[] iArr2 = new int[256];
        float fPow = (float) Math.pow(2.0d, ((double) p.ev) * 2.0d);
        float f4 = (p.contrast * 0.8f) + 1.0f;
        float f5 = p.fade * 0.18f;
        int i = 0;
        while (i < 256) {
            int i2 = i;
            iArr2[i2] = clamp((int) (((((((((float) Math.pow(Math.min(1.0f, ((float) Math.pow(i / 255.0f, 2.2d)) * fPow), 0.45454543828964233d)) - 0.5f) * f4) + 0.5f) * (1.0f - f5)) + f5) * 255.0f) + 0.5f));
            i = i2 + 1;

        }
        Bitmap bitmap = bitmapGeometry;
        float fMax = Math.max(0.0f, p.sat + 1.0f);
        float f6 = (p.warmth * 0.18f) + 1.0f;
        float f7 = 1.0f - (p.warmth * 0.18f);
        float f8 = 1.0f - (p.tint * 0.1f);
        float f9 = p.vignette;
        float f10 = p.grain * 30.0f;
        float f11 = (width - 1) / 2.0f;
        float f12 = (height - 1) / 2.0f;
        float f13 = 1.0f / Math.max(0.25f,(f11 * f11) + (f12 * f12));
        int i3 = 625341585;
        int i4 = 0;
        while (i4 < height) {
            int i5 = i4;
            float f14 = f9;
            bitmap.getPixels(iArr, 0, width, 0, i4, width, 1);
            float f15 = i5 - f12;
            float f16 = f15 * f15;
            for (int i6 = 0; i6 < width; i6++) {
                int i7 = iArr[i6];
                float f17 = iArr2[(i7 >> 16) & 255];
                float f18 = iArr2[(i7 >> 8) & 255];
                float f19 = iArr2[i7 & 255];
                float f20 = (0.2126f * f17) + (0.7152f * f18) + (0.0722f * f19);
                if (p.mono) {
                    f3 = f20;
                    f = f3;
                    f2 = f;
                } else {
                    f = (((f17 - f20) * fMax) + f20) * f6;
                    f2 = (((f18 - f20) * fMax) + f20) * f8;
                    f3 = (((f19 - f20) * fMax) + f20) * f7;
                }
                if (f14 > 0.0f) {
                    float f21 = i6 - f11;
                    float f22 = ((f21 * f21) + f16) * f13;
                    float f23 = f14 * f22;
                    float f24 = (1.0f - ((f22 * f23) * 1.6f)) - (f23 * 0.2f);
                    f *= f24;
                    f2 *= f24;
                    f3 *= f24;
                }
                if (f10 > 0.0f) {
                    int i8 = i3 ^ (i3 << 13);
                    int i9 = i8 ^ (i8 >>> 17);
                    i3 = i9 ^ (i9 << 5);
                    float fAbs = (((i3 & 65535) / 32767.5f) - 1.0f) * f10 * (1.0f - (Math.abs(f20 - 128.0f) / 170.0f));
                    f += fAbs;
                    f2 += fAbs;
                    f3 += fAbs;
                }
                // Round once instead of biasing fractional channel results toward black.
                iArr[i6] = clamp(Math.round(f3)) | (clamp(Math.round(f)) << 16)
                        | (i7 & 0xff000000) | (clamp(Math.round(f2)) << 8);
            }
            bitmapCreateBitmap.setPixels(iArr, 0, width, 0, i5, width, 1);
            i4 = i5 + 1;
            f9 = f14;
        }
        return bitmapCreateBitmap;
    }

    private static int clamp(int v) {
        if (v < 0) {
            return 0;
        }
        if (v > 255) {
            return 255;
        }
        return v;
    }
}
