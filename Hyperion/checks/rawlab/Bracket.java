package studio.lab;

import android.hardware.camera2.*;
import android.media.*;
import android.util.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Camera-thread adapter. Only used in the separate RAW Lab package. */
public final class Bracket {
    private static final ThreadLocal<Bracket> routing=new ThreadLocal<>();
    // Normal lab launches use the same controller as instrumented shots.
    // Companion YUV, other frame consumers and old sessions pass through.
    public static void register(ImageReader reader, ImageReader.OnImageAvailableListener original,
                                android.os.Handler handler){
        if(original==null || !original.getClass().getName().equals(RawLab.ROOT+"CameraEngine$ImageListener")){
            reader.setOnImageAvailableListener(original,handler);return;
        }
        reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener(){
            Bracket controller;
            boolean disabled;
            public void onImageAvailable(ImageReader r){
                if(controller==null && !disabled){
                    try{
                        RawLab binding=new RawLab();
                        binding.reader=r;binding.original=original;binding.handler=handler;
                        binding.camera=binding.get(original,"engine");
                        binding.session=binding.get(binding.camera,"captureSession");
                        if(binding.session!=null)controller=new Bracket(binding);
                    }catch(Exception e){disabled=true;Log.w("LabBurst","Unmodified listener",e);}
                }
                if(controller==null)original.onImageAvailable(r);else controller.receive(r);
            }
        },handler);
    }
    private final RawLab lab;
    private final Object c;
    private final CameraCaptureSession session;
    private final ImageReader reader;
    private final Deque<Image> waiting=new ArrayDeque<>();
    private Image ready;
    private FrameGate gate;
    private boolean bypass;
    private final IdentityHashMap<Image,Long> arrivals=new IdentityHashMap<>();
    private final Runnable watchdog=()->{
        try{
            if(!this.closed && this.fast)fallback("timeout");
        }catch(Exception e){failed(e);}
    };
    private boolean fast,queued,retry,closed;
    private int dropped;
    private boolean probed;
    private static native void probe(java.nio.ByteBuffer plane,int[] summary);
    private void inspectTransport(ImageReader r) {
        probed=true;
        try(Image img=r.acquireLatestImage()){
            if(img==null){probed=false;return;}
            System.loadLibrary("transport");
            int[] report=new int[11];
            probe(img.getPlanes()[0].getBuffer().slice(),report);
            lab.report("TRANSPORT "+Arrays.toString(report));
        }catch(Exception | LinkageError e){lab.report("TRANSPORT unavailable "+e);}
    }

    Bracket(RawLab l){
        lab=l; c=l.camera; session=(CameraCaptureSession)l.session; reader=l.reader;
    }
    public static Image acquire(ImageReader reader){
        Bracket b=routing.get();
        if(b==null || reader!=b.reader)return reader.acquireLatestImage();
        Image result=b.ready;b.ready=null;
        return result;
    }
    private static Object call(Object c,String name,Class<?>[] types,Object... args)throws Exception{
        Method m=c.getClass().getDeclaredMethod(name,types);m.setAccessible(true);
        return m.invoke(c,args);
    }
    // Other sessions and the regular mode always use their original request path.
    public static void schedule(Object c){
        Bracket b=routing.get();
        try{
            if(b!=null && b.c==c && b.fast){
                if(!b.queued)b.submit();
                return;
            }
            call(c,"applyManualExposure",new Class<?>[0]);
        }catch(Exception e){
            if(b!=null && b.c==c && b.fast){
                try{b.fallback("submission");return;}
                catch(Exception fail){throw new IllegalStateException(fail);}
            }
            Log.w("LabBurst","Burst unavailable, resume repeating exposure",e);
            try{call(c,"applyManualExposure",new Class<?>[0]);}
            catch(Exception fail){throw new IllegalStateException(fail);}
        }
    }
    private void submit()throws Exception{
        CaptureRequest.Builder builder=(CaptureRequest.Builder)lab.get(c,"previewBuilder");
        CaptureRequest saved=builder.build();
        int iso=lab.num("stackTargetIso");
        long ns=lab.lng("stackTargetExpNs");
        ArrayList<CaptureRequest> batch=new ArrayList<>();
        try{
            for(int phase=1;phase<=3;phase++){
                if(phase==2)call(c,"planBracket",new Class<?>[]{float.class},4f);
                int gain=lab.num(phase==3?"stackBaseIso":"stackTargetIso");
                long time=lab.lng(phase==3?"stackBaseExpNs":"stackTargetExpNs");
                builder.setTag(gate.tag(phase));
                builder.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_OFF);
                builder.set(CaptureRequest.SENSOR_SENSITIVITY,gain);
                builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME,time);
                builder.set(CaptureRequest.SENSOR_FRAME_DURATION,Math.max(time,lab.lng("previewFrameNs")));
                CaptureRequest request=builder.build();
                batch.add(request);
                if(phase!=3)batch.add(request); // spare if a sensor transition slips
            }
        }finally{
            lab.field(c,"stackTargetIso").setInt(c,iso);
            lab.field(c,"stackTargetExpNs").setLong(c,ns);
            builder.setTag(saved.getTag());
            builder.set(CaptureRequest.CONTROL_AE_MODE,saved.get(CaptureRequest.CONTROL_AE_MODE));
            builder.set(CaptureRequest.SENSOR_SENSITIVITY,saved.get(CaptureRequest.SENSOR_SENSITIVITY));
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME,saved.get(CaptureRequest.SENSOR_EXPOSURE_TIME));
            builder.set(CaptureRequest.SENSOR_FRAME_DURATION,saved.get(CaptureRequest.SENSOR_FRAME_DURATION));
        }
        Constructor<?> ctor=Class.forName(c.getClass().getName()+"$CaptureCallback")
                .getDeclaredConstructor(c.getClass(),long.class);
        ctor.setAccessible(true);
        var cb=(CameraCaptureSession.CaptureCallback)ctor.newInstance(c,((AtomicLong)lab.get(c,"sessionGen")).get());
        int seq=session.captureBurst(batch,cb,lab.handler);
        queued=true;
        Log.i("LabBurst","queued sequence "+seq);
    }
    private boolean active()throws Exception{
        return lab.num("stackMode")==2 && (boolean)lab.get(c,"stackActive");
    }
    private void record(String reason){
        RawLab.Shot s=lab.shot;
        if(s!=null){s.controller=reason;s.dropped=dropped;}
    }
    private void fallback(String reason)throws Exception{
        boolean resume=fast && !closed;
        record(reason);
        reset();bypass=true;
        if(resume && session==lab.get(c,"captureSession") && active() && lab.num("stackPhase")>0){
            lab.field(c,"stackSettle").setInt(c,0);
            call(c,"applyManualExposure",new Class<?>[0]);
        }
        Log.w("LabBurst","Returned to normal scheduling "+reason);
    }
    private void reset(){
        if(fast)lab.handler.removeCallbacks(watchdog);
        gate=null;fast=queued=bypass=false;
        clear();
    }
    private Image take(){
        Image img=waiting.remove();arrivals.remove(img);return img;
    }
    private void clear(){
        while(!waiting.isEmpty())take().close();
    }
    void close(){closed=true;reset();}
    void receive(ImageReader r){
        if(closed)return;
        try{
            if(lab.args!=null && !probed && lab.shot==null && "yes".equals(lab.args.getString("probe"))){
                inspectTransport(r);return;
            }
            if(!active() || (lab.args!=null && lab.shot==null) || session!=lab.get(c,"captureSession")){
                reset();
                lab.frame(r);return;
            }
            if(bypass){lab.frame(r);return;}
            if(!fast){
                dropped=0;
                android.content.Context context=(android.content.Context)lab.get(c,"context");
                if(context.getSystemService(android.os.PowerManager.class).getCurrentThermalStatus()>=2){
                    bypass=true;record("thermal");lab.frame(r);return;
                }
                gate=new FrameGate(System.nanoTime());fast=true;queued=false;
                lab.handler.postDelayed(watchdog,FrameGate.LIMIT/1000000L);
            }
            if(gate.expired(System.nanoTime()))fallback("timeout");
            if(!fast){lab.frame(r);return;}
            drain();
            if(!fast)return;
            if(waiting.size()>=3){fallback("queue");lab.frame(r);return;}
            Image img=r.acquireNextImage();
            if(img!=null){waiting.add(img);arrivals.put(img,System.nanoTime());}
            drain();
        }catch(Exception e){failed(e);}
    }
    private void failed(Exception e){
        Log.w("LabBurst","Controller fallback",e);
        try{fallback("error");}catch(Exception fail){lab.failure=fail;}
    }
    private void drain()throws Exception{
        if(closed || !fast)return;
        while(!waiting.isEmpty()){
            if(session!=lab.get(c,"captureSession") || !active()){reset();return;}
            if(gate.expired(System.nanoTime())){fallback("timeout");return;}
            Image img=waiting.peek();
            LongSparseArray<?> ring=(LongSparseArray<?>)lab.get(c,"resultRing");
            CaptureResult result;
            synchronized(lab.get(c,"resultRingLock")){result=(CaptureResult)ring.get(img.getTimestamp());}
            int phase=queued?lab.num("stackPhase"):0;
            Integer iso=result==null?null:result.get(CaptureResult.SENSOR_SENSITIVITY);
            Long ns=result==null?null:result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            int decision=gate.decide(System.nanoTime(),arrivals.get(img),img.getTimestamp(),
                    result==null?null:result.get(CaptureResult.SENSOR_TIMESTAMP),
                    result==null?null:result.getRequest().getTag(),phase,
                    iso==null?0:iso,ns==null?0:ns,lab.num("stackTargetIso"),lab.lng("stackTargetExpNs"));
            if(decision==FrameGate.Action.FALLBACK){fallback("invalid-or-expired");return;}
            if(decision==FrameGate.Action.DROP){take().close();dropped++;continue;}
            if(decision==FrameGate.Action.WAIT){
                if(!retry){
                    retry=true;
                    lab.handler.postDelayed(()->{
                        retry=false;
                        try{drain();}catch(Exception e){failed(e);}
                    },4);
                }
                return;
            }
            // No frame is admitted to a short/long slot on elapsed time alone.
            int oldIso=lab.num("resultIso");long oldNs=lab.lng("resultExposureNs");
            if(phase>0)lab.field(c,"stackSettle").setInt(c,4);
            lab.field(c,"resultIso").setInt(c,iso);lab.field(c,"resultExposureNs").setLong(c,ns);
            ready=take(); routing.set(this);
            try{lab.frame(reader);}
            finally{
                routing.remove();
                if(ready!=null){ready.close();ready=null;}
                lab.field(c,"resultIso").setInt(c,oldIso);lab.field(c,"resultExposureNs").setLong(c,oldNs);
            }
            if(!active()){
                Log.i("LabBurst","completed queued="+queued+" skipped="+dropped);
                if(fast)record(queued?"queued":"native");
                reset();return;
            }
            if(!fast){clear();return;}
        }
    }
}
