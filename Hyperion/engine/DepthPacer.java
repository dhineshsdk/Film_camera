package com.s24film.camera;

import android.content.Context;
import android.util.Log;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;

/** Only pace live still previews. Keep the session's hardware minimum. */
final class DepthPacer {
    private final WeakReference<Context> owner;
    private Field engine,depth,enabled,latest,duration,interval,video;
    private boolean unsupported;
    private volatile boolean pendingIdle;
    private Object pacedSession;
    private long baseline, applied;
    static long idleFloor(int stage,boolean sustained){
        if(sustained && stage>0)return stage>=2?125000000L:100000000L;
        return stage>=2?83333333L:62500000L;
    }
    private void cadence(Object c,boolean idle,int stage,boolean sustained) throws ReflectiveOperationException {
        pendingIdle=idle;
        Class<?> type=c.getClass();
        android.os.Handler handler=(android.os.Handler)get(type,"cameraHandler").get(c);
        Object session=get(type,"captureSession").get(c);
        if(handler==null || session==null)return;
        handler.post(()->{
            try {
                if(session!=get(type,"captureSession").get(c) || idle!=pendingIdle)return;
                Field floor=get(type,"previewFrameNs");
                long current=floor.getLong(c);
                if(session!=pacedSession || current!=applied){
                    pacedSession=session;
                    baseline=current;
                }
                boolean movie=video.getBoolean(c);
                boolean stacking=(Boolean)type.getMethod("isStackActive").invoke(c);
                long target=idle && !movie && !stacking ?
                        Math.max(baseline,idleFloor(stage,sustained)):baseline;
                if(current==target)return;
                if(idle && (get(type,"aeTargetRawMean").getFloat(c)<=0 ||
                        System.nanoTime()-get(type,"lastRawArrivalNs").getLong(c)>500000000L))return;
                java.lang.reflect.Method apply=type.getDeclaredMethod("applyManualExposure");
                apply.setAccessible(true);
                floor.setLong(c,target);
                try {
                    if(!movie && !stacking)apply.invoke(c);
                    applied=target;
                }catch(ReflectiveOperationException | RuntimeException error){
                    floor.setLong(c,current);
                    throw error;
                }
            }catch(ReflectiveOperationException | RuntimeException e){
                Log.w("StudioDepth","Preview cadence unavailable",e);
            }
        });
    }
    DepthPacer(Context activity){owner=new WeakReference<>(activity);}
    static long budgetMs(long inferenceMs,int stage,boolean idle){
        long work=Math.max(0,Math.min(1200,inferenceMs));
        int percent=idle?250:stage>=3?240:stage==2?200:stage==1?160:110;
        return Math.min(1800,work*percent/100);
    }
    private static Field get(Class<?> c,String name)throws ReflectiveOperationException{
        Field f=c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    void update(int stage,boolean idle,boolean sustained){
        Context ctx=owner.get();
        if(ctx==null || unsupported)return;
        try {
            if(engine==null)engine=get(ctx.getClass(),"cameraEngine");
            Object camera=engine.get(ctx);
            if(camera==null)return;
            if(depth==null){
                interval=get(camera.getClass(),"liveDepthIntervalNs");
                video=get(camera.getClass(),"videoMode");
                depth=get(camera.getClass(),"liveDepthEngine");
                enabled=get(depth.getType(),"enabled");
                latest=get(depth.getType(),"latest");
                duration=get(latest.getType(),"inferenceMs");
            }
            cadence(camera,idle,stage,sustained);
            if(video.getBoolean(camera))return;
            Object worker=depth.get(camera);
            if(worker==null || !enabled.getBoolean(worker))return;
            Object frame=latest.get(worker);
            if(frame==null)return;
            // The base setter caps intervals at 500 ms, below one inference on S24+.
            long paced=budgetMs(duration.getLong(frame),stage,idle)*1000000L;
            if(idle && sustained && stage>0) paced=Math.max(paced,stage>=2?3000000000L:2000000000L);
            if(paced>interval.getLong(camera))interval.setLong(camera,paced);
        }catch(ReflectiveOperationException | RuntimeException e){
            unsupported=true;
            Log.w("StudioDepth","Using base policy",e);
        }
    }
}
