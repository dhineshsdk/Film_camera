package com.s24film.camera;
// Compile-only descriptions of classes in the pinned APK. Never package these stubs.
class DarkroomRecipe {

    public float adjacencyStrength;
    public float contrast;
    public int crop;
    public float[][] curves;
    public float depthMist;
    public boolean depthRefocusEnabled;
    public float depthSliceMax;
    public float depthSliceMin;
    public int developerMode;
    public float dichroicC;
    public float dichroicM;
    public float dichroicY;
    public float ev;
    public float fade;
    public float flashBalance;
    public float[] gainRgb;
    public float[] gammaRgb;
    public float grade00Soft;
    public float grade5Hard;
    public float grain;
    public float halation;
    public float[] liftRgb;
    public int lookIndex;
    public float maskEv;
    public float maskFeather;
    public float maskSat;
    public int maskType;
    public float maskWarmth;
    public float[] oklchChroma;
    public float[] oklchHue;
    public float[] oklchLight;
    public int rebateMode;
    public float refocusDisp;
    public float refocusFNumber;
    public float relightAzDeg;
    public float relightElDeg;
    public int relightMode;
    public float relightPower;
    public int rot;
    public float saturation;
    public boolean splitGradeBw;
    public float tint;
    public float vignette;
    public float warmth;
    
 public native DarkroomRecipe copy();
 public native void clampInPlace();
 public native float[] evaluateCurveLut256();
}
class DarkroomCanvasView {public static class HealStroke {public float u,v,radius;}}
class DarkroomExporter {public interface ColorTransform {void mapRgb(float r,float g,float b,float[] out);}}
class VulkanRenderer {
    public static native void nativeSetThermalPolicy(int maxLiveBurst, int ecoFrameStride);
    public static native void nativeDarkroomDestroy();
    public static native byte[] nativeDarkroomGrade(float[] paramsUbo144, int[] outDims2, float[] outMs1);
    public static native boolean nativeDarkroomSetBrush(float[] mask256);
    public static native boolean nativeDarkroomSetCurves(float[] curves4x256);
    public static native boolean nativeDarkroomSetDepth(float[] disparity, float[] matte, int dw, int dh);
    public static native boolean nativeDarkroomSetImage(byte[] rgba, int width, int height);
    public static native boolean nativeDarkroomSetSpectral(int lookIdx, float dC, float dM, float dY, boolean splitBw, float grade00, float grade5);
}
