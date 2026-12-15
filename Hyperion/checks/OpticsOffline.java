import com.s24film.camera.WavefrontOpticsConfig;
import java.lang.reflect.*;
import java.util.Objects;

/** Exercises the recovered Java settings class without loading Android or any renderer. */
public final class OpticsOffline {
    public static void main(String[] args) throws Exception {
        int count=0;
        for(int lens=0;lens<10;lens++) for(int iris=0;iris<5;iris++)
        for(int light=0;light<5;light++) for(int vis=0;vis<5;vis++) {
            WavefrontOpticsConfig cfg=new WavefrontOpticsConfig();
            cfg.lensIndex=lens; cfg.bokehShape=iris; cfg.relightMode=light; cfg.depthVisMode=vis;
            cfg.liveDepthBokeh=true; cfg.tiltShiftEnabled=true; cfg.lensFxEnabled=false;
            cfg.mistDensity=.7f; cfg.mistStart=.6f; cfg.apertureF=1.4f;
            cfg.mistColorArgb=0xff012345; cfg.relightColorArgb=0xff321456;
            cfg.diffractionStrength=.25f; cfg.locaStrength=.8f;
            cfg.tiltCenter=.18f; cfg.tiltStrength=.9f; cfg.tiltAngleDeg=-31;
            cfg.relightIntensity=1.2f;cfg.relightAzimuthDeg=36*lens-180;
            cfg.relightElevationDeg=5+iris*20;
            WavefrontOpticsConfig c=cfg.copy();
            c.clampInPlace();
            for(Field f:cfg.getClass().getFields())
                if(!Modifier.isStatic(f.getModifiers())&&!Objects.equals(f.get(c),f.get(cfg)))
                    throw new AssertionError(f.getName());
            float[] dir=c.relightLightDir3();
            double norm=0;
            for(float x:dir)norm+=x*x;
            if(!(Math.abs(norm-1)<1e-6 && dir[2]>0))throw new AssertionError("light direction");
            c.lensIndex=-1;
            if(cfg.lensIndex!=lens)throw new AssertionError("copy aliases original");
            count++;
        }
        for(float x:new float[]{Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY}) {
            WavefrontOpticsConfig c=new WavefrontOpticsConfig();
            for(Field f:c.getClass().getFields()) if(f.getType()==float.class) f.setFloat(c,x);
            c.lensIndex=100; c.bokehShape=-1; c.depthVisMode=99; c.relightMode=-5;
            c.clampInPlace();
            if(c.lensIndex!=9 || c.bokehShape!=0 || c.depthVisMode!=4 || c.relightMode!=0)
                throw new AssertionError("index clamp");
            for(Field f:c.getClass().getFields())
                if(f.getType()==float.class&&!Float.isFinite(f.getFloat(c)))throw new AssertionError(f.getName());
        }
        System.out.println(count+" Java configuration combinations passed, plus NaN and infinity checks");
    }
}
