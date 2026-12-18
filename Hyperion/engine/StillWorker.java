package studio;

import android.app.Activity;
import android.content.SharedPreferences;
import java.lang.ref.WeakReference;
import android.hardware.camera2.CaptureResult;
import android.os.SystemClock;
import android.util.Log;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.*;

/** Attach only to the pinned Hyperion saver. Retain its queue, semaphore and publication logic. */
final class StillWorker extends AbstractExecutorService {
    private final ExecutorService delegate;
    private final Class<?> task;
    private final Field rgba,width,height,result,gain;

    private static Field access(Class<?> c,String name) throws ReflectiveOperationException {
        Field f=c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private FinderMatch finder;
    private final WeakReference<Activity> owner;
    static final String PREF="studio_low_light_finish";
    private StillWorker(ExecutorService original, Class<?> saver,Activity activity) throws ReflectiveOperationException {
        owner=new WeakReference<>(activity);
        delegate=original;
        task=Class.forName(saver.getName()+"$SaveTask");
        rgba=access(task,"masterRgba");
        width=access(task,"masterW");
        height=access(task,"masterH");
        result=access(task,"captureResult");
        gain=access(task,"gain");
    }
    static FinderMatch attach(Activity a) {
        try {
            Object saver=access(a.getClass(),"dngSaver").get(a);
            if(saver==null)return null;
            Field disk=access(saver.getClass(),"diskExecutor");
            ExecutorService old=(ExecutorService)disk.get(saver);
            if(old!=null && !(old instanceof StillWorker)){
                StillWorker worker=new StillWorker(old,saver.getClass(),a);
                disk.set(saver,worker);
                return worker.finder=new FinderMatch(a);
            }
        } catch(ReflectiveOperationException | RuntimeException e) {
            Log.w("StudioStill","Using unmodified saver",e);
        }
        return null;
    }
    static boolean automaticPhoto(Activity a) {
        if(a==null || !GlassTokens.prefs(a).getBoolean(PREF,true))return false;
        try {
            int mode=access(a.getClass(),"cameraMode").getInt(a);
            Object c=access(a.getClass(),"cameraEngine").get(a);
            return mode==0 && c!=null && access(c.getClass(),"manualIso").getInt(c)==0
                    && access(c.getClass(),"manualShutterNs").getLong(c)==0
                    && access(c.getClass(),"pushStops").getInt(c)==0
                    && access(a.getClass(),"userEvStops").getFloat(a)==0;
        }catch(ReflectiveOperationException | RuntimeException ignored){return false;}
    }
    private boolean protectedPortra(Activity a) {
        try{
            Object engine=access(a.getClass(),"cameraEngine").get(a);
            return ExposureRecovery.protectedFor(access(engine.getClass(),"captureSession").get(engine));
        }catch(ReflectiveOperationException | RuntimeException ignored){return false;}
    }
    public void execute(Runnable job) {
        if(!task.isInstance(job)||!automaticPhoto(owner.get())){delegate.execute(job);return;}
        boolean daylight=protectedPortra(owner.get());
        delegate.execute(()->{
            try {
                CaptureResult r=(CaptureResult)result.get(job);
                if(r!=null) {
                    Integer iso=r.get(CaptureResult.SENSOR_SENSITIVITY);
                    Long ns=r.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                    if(iso!=null && ns!=null) {
                        long start=SystemClock.elapsedRealtime();
                        TemporalColor earlier=null;
                        try{
                            if(!daylight && finder!=null && iso>=320)earlier=finder.take(access(task,"pressTimeNs").getLong(job));
                        }catch(ReflectiveOperationException ignored){}
                        String tag=null;
                        try{tag=(String)access(task,"stockShortName").get(job);}
                        catch(ReflectiveOperationException ignored){}
                        int level=0;
                        if(daylight && ShadowFinish.PORTRA_TAG.equals(tag)){
                            PortraDaylight.finish((byte[])rgba.get(job),width.getInt(job),height.getInt(job));
                        }else level=ShadowFinish.finish((byte[])rgba.get(job),width.getInt(job),height.getInt(job),iso,ns,earlier,tag);
                        Log.i("StudioStill","daylight="+daylight+" stock="+tag+" lift="+level+" iso="+iso+" gainmap="+(gain.get(job)!=null)
                                +" temporal="+(earlier==null?-1:earlier.used)
                                +" ms="+(SystemClock.elapsedRealtime()-start));
                    }
                }
            }catch(ReflectiveOperationException | RuntimeException | OutOfMemoryError e){
                Log.w("StudioStill","Finish unavailable",e);
            }finally{
                job.run();
            }
        });
    }
    public void shutdown(){delegate.shutdown();}
    public List<Runnable> shutdownNow(){return delegate.shutdownNow();}
    public boolean isShutdown(){return delegate.isShutdown();}
    public boolean isTerminated(){return delegate.isTerminated();}
    public boolean awaitTermination(long n,TimeUnit u)throws InterruptedException{return delegate.awaitTermination(n,u);}
}
