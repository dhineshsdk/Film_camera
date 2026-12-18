package studio;

import android.util.Log;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** One-shot, shutter-time handoff to the pinned engine's aligned Vulkan HDR stack. */
final class FilmHdr {
    static final String PREF="studio_auto_film_hdr";
    private static Field field(Object o,String key) throws ReflectiveOperationException {
        Field f=o.getClass().getDeclaredField(key);
        f.setAccessible(true);
        return f;
    }
    private static boolean allowed(HyperionAdapter a,Object c) throws ReflectiveOperationException {
        if(c==null || !GlassTokens.prefs(a.activity).getBoolean(PREF,true) || a.isCaptureInFlight() || a.getStackChoice()!=0 || a.getExpLabMode()!=0
                || a.getIntField("timerMode",-1)!=0 || !StillWorker.automaticPhoto(a.activity))return false;
        Object session=field(c,"captureSession").get(c);
        float amount=ExposureRecovery.amountFor(session);
        if(amount<=0 || field(c,"stackMode").getInt(c)!=0 || field(c,"stackActive").getBoolean(c)
                || !field(c,"manualAeActive").getBoolean(c) || field(c,"tapMeterActive").getBoolean(c)
                || field(c,"aeAfLocked").getBoolean(c) || field(c,"videoMode").getBoolean(c)
                || field(c,"videoHold").getBoolean(c) || field(c,"torchOn").getBoolean(c))return false;
        int flash=field(c,"flashMode").getInt(c);
        if(flash==2)return false;
        if(flash==1){
            Method low=c.getClass().getDeclaredMethod("lowLightNow");
            low.setAccessible(true);
            if((boolean)low.invoke(c))return false;
        }
        long age=System.nanoTime()-field(c,"lastRawArrivalNs").getLong(c);
        long ns=field(c,"resultExposureNs").getLong(c);
        var g=(com.s24film.camera.MagixThermalGovernor)a.getObjField("thermalGovernor");
        return g!=null && g.getStage()<2 && g.getMode()!=2 && !g.isEcoIdle()
                && g.getTempC()<40.5f && age>=0 && age<500000000L && ns>0 && ns<=16000000;
    }
    // Native begin can reject a stack before the normal completion callback.
    // Inspect the flags on the camera queue, after the first frame has run.
    private static void checkBegin(Object c){
        try{
            android.os.Handler h=(android.os.Handler)field(c,"cameraHandler").get(c);
            if(h!=null)h.postDelayed(()->{
                try{
                    if(!field(c,"stackActive").getBoolean(c) && field(c,"nightRestore").getBoolean(c)
                            && field(c,"stackMode").getInt(c)==2){
                        field(c,"stackMode").setInt(c,0);
                        field(c,"nightRestore").setBoolean(c,false);
                        Log.w("FilmHDR","Released rejected native stack");
                    }
                }catch(ReflectiveOperationException e){Log.w("FilmHDR","Stack state unavailable",e);}
            },1000);
        }catch(ReflectiveOperationException e){Log.w("FilmHDR","Camera queue unavailable",e);}
    }
    static void install(HyperionAdapter a){
        View shutter=a.v("btn_shutter");
        // The original listener in this build is MainActivity itself.
        if(shutter==null || !(a.activity instanceof View.OnClickListener original))return;
        shutter.setOnClickListener(v->{
            Object c=a.getObjField("cameraEngine");
            Field mode=null,restore=null,active=null;
            boolean armed=false;
            try{
                if(allowed(a,c)){
                    mode=field(c,"stackMode");
                    active=field(c,"stackActive");
                    // Engine clears this one-shot flag after finish, cancellation or abort.
                    restore=field(c,"nightRestore");
                    if(!restore.getBoolean(c)){
                        restore.setBoolean(c,true);
                        armed=true;
                        mode.setInt(c,2);
                    }
                }
            }catch(ReflectiveOperationException | RuntimeException e){
                Log.w("FilmHDR","Automatic bracket unavailable",e);
            }
            try{original.onClick(v);}
            finally{
                if(armed)try{
                    if(!active.getBoolean(c) && restore.getBoolean(c)){
                        // Queue full, shutter rejected or deferred. Never leave HDR selected.
                        if(mode.getInt(c)==2)mode.setInt(c,0);
                        restore.setBoolean(c,false);
                    }else {
                        Log.i("FilmHDR","Automatic bracket accepted");
                        checkBegin(c);
                    }
                }catch(IllegalAccessException e){Log.w("FilmHDR","Cannot release bracket",e);}
            }
        });
    }
}
