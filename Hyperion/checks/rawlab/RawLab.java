package studio.lab;

import android.app.*;
import android.content.*;
import android.hardware.camera2.*;
import android.media.*;
import android.os.*;
import android.util.LongSparseArray;
import android.view.View;
import java.io.*;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONObject;

/** Test-only third DEX. No dependency on or writes to the installed Studio package. */
public final class RawLab extends Instrumentation {
    static final String PKG="com.s24film.rawlab", ROOT="com.s24film.camera.";
    Activity a;
    Object camera,session,saver,worker;
    Handler handler;
    ImageReader reader;
    ImageReader.OnImageAvailableListener original;
    ExecutorService outer,inner;
    Bundle args;
    File dir;
    volatile Shot shot;
    volatile Throwable failure;
    final Map<String,Field> fields=new ConcurrentHashMap<>();
    Field field(Object o,String name)throws Exception{
        String key=o.getClass().getName()+"."+name;
        Field f=fields.get(key);
        if(f==null){f=o.getClass().getDeclaredField(name);f.setAccessible(true);fields.put(key,f);}
        return f;
    }
    Object get(Object o,String name)throws Exception{return field(o,name).get(o);}
    int num(String key)throws Exception{return (int)get(camera,key);}
    long lng(String key)throws Exception{return (long)get(camera,key);}
    static long now(){return System.nanoTime();}
    static void check(boolean ok,String why){if(!ok)throw new IllegalStateException(why);}
    void report(String msg){Bundle b=new Bundle();b.putString("stream",msg+"\n");sendStatus(1,b);}
    interface Action {void run()throws Exception;}
    void sync(Handler h,Action f)throws Exception{
        FutureTask<Void> task=new FutureTask<>(()->{f.run();return null;});
        check(h.post(task),"queue unavailable");task.get(12,TimeUnit.SECONDS);
    }
    static final class Shot {
        String id;
        boolean export;
        long press,submit,start,done,roll;
        int counter,dropped;
        String controller="native";
        byte[] pixels;
        JSONObject info=new JSONObject();
        CountDownLatch saved=new CountDownLatch(1);
        List<long[]> frames=new ArrayList<>();
    }
    // The camera result can arrive after the matching image. Revisit recent
    // frames on the camera queue, without feeding anything back to metering.
    void reconcile(Shot s)throws Exception{
        LongSparseArray<?> ring=(LongSparseArray<?>)get(camera,"resultRing");
        synchronized(get(camera,"resultRingLock")){
            for(int i=s.frames.size()-1;i>=Math.max(0,s.frames.size()-10);i--){
                long[] row=s.frames.get(i);
                if(row[16]!=-1)continue;
                CaptureResult exact=(CaptureResult)ring.get(row[2]);
                if(exact==null)continue;
                Integer iso=exact.get(CaptureResult.SENSOR_SENSITIVITY);
                Long ns=exact.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                if(iso==null || ns==null)continue;
                row[16]=exact.getFrameNumber();row[17]=iso;row[18]=ns;
            }
        }
    }
    void frame(ImageReader r){
        Shot s=shot;
        long start=now();
        original.onImageAvailable(r);
        long end=now();
        if(s==null || s.press==0 || s.frames.size()>=250)return;
        if(s.submit!=0 && start>s.submit){
            try{reconcile(s);}catch(Exception e){failure=e;}
            return;
        }
        try{
            long stamp=lng("currentFrameTimestampNs");
            LongSparseArray<?> ring=(LongSparseArray<?>)get(camera,"resultRing");
            CaptureResult result;
            synchronized(get(camera,"resultRingLock")){result=(CaptureResult)ring.get(stamp);}
            Integer iso=result==null?null:result.get(CaptureResult.SENSOR_SENSITIVITY);
            Long ns=result==null?null:result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            s.frames.add(new long[]{start,end,stamp,result==null?-1:result.getFrameNumber(),
                    iso==null?-1:iso,ns==null?-1:ns,num("resultIso"),lng("resultExposureNs"),
                    num("stackPhase"),num("stackFrames"),num("stackSettle"),num("stackWait"),
                    (boolean)get(camera,"stackActive")?1:0,num("stackTargetIso"),lng("stackTargetExpNs"),
                    lng("lastRawArrivalNs"),-1,-1,-1});
            reconcile(s);
        }catch(Exception e){failure=e;}
    }
    void write(File file,byte[] data)throws IOException{
        try(FileOutputStream out=new FileOutputStream(file)){out.write(data);}
    }
    void inspect(Shot s,Object job)throws Exception{
        CaptureResult meta=(CaptureResult)get(job,"captureResult");
        CameraCharacteristics cc=(CameraCharacteristics)get(camera,"characteristics");
        s.info.put("sensor",meta.get(CaptureResult.SENSOR_TIMESTAMP))
            .put("iso",meta.get(CaptureResult.SENSOR_SENSITIVITY)).put("ns",meta.get(CaptureResult.SENSOR_EXPOSURE_TIME))
            .put("frame",meta.getFrameNumber()).put("model",String.valueOf(Arrays.toString(meta.get(CaptureResult.SENSOR_NOISE_PROFILE))))
            .put("black",Arrays.toString(meta.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL)))
            .put("staticBlack",get(camera,"staticBlackLevel")).put("white",get(camera,"whiteLevel"))
            .put("cfa",get(camera,"cfaCode")).put("wb",String.valueOf(meta.get(CaptureResult.COLOR_CORRECTION_GAINS)))
            .put("timestampSource",cc.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE))
            .put("stock",get(job,"stockShortName")).put("rotation",get(job,"rotationDeg"))
            .put("w",get(job,"masterW")).put("h",get(job,"masterH")).put("gainmap",get(job,"gain")!=null);
        if(!s.export)return;
        s.pixels=(byte[])get(job,"masterRgba");
        Image raw=(Image)get(job,"rawImage");
        check(raw!=null && raw.getFormat()==32,"RAW unavailable");
        Image.Plane plane=raw.getPlanes()[0];
        s.info.put("rawW",raw.getWidth()).put("rawH",raw.getHeight()).put("rawStamp",raw.getTimestamp())
            .put("stride",plane.getRowStride()).put("pixel",plane.getPixelStride());
        try(FileOutputStream out=new FileOutputStream(new File(dir,s.id+".raw"))){
            ByteBuffer bytes=plane.getBuffer().duplicate();
            while(bytes.hasRemaining())out.getChannel().write(bytes);
        }
        write(new File(dir,s.id+".native"),s.pixels);
    }
    ExecutorService wrap(ExecutorService target,boolean disk){
        return (ExecutorService)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{ExecutorService.class},
            (obj,m,params)->{
                Shot s=shot;
                if(s!=null && m.getName().equals("execute")){
                    Runnable work=(Runnable)params[0];
                    if(!disk && work.getClass().getName().endsWith("$SaveTask")){
                        s.submit=now();
                        try{inspect(s,work);}catch(Throwable e){failure=e;}
                    }else if(disk && s.submit!=0 && s.start==0 && work.getClass().getName().startsWith("studio.StillWorker")){
                        params[0]=(Runnable)()->{
                            s.start=now();
                            try{work.run();}finally{
                                s.done=now();
                                try{if(s.pixels!=null)write(new File(dir,s.id+".finished"),s.pixels);}
                                catch(Exception e){failure=e;}
                                s.pixels=null;
                                s.saved.countDown();
                            }
                        };
                    }
                }
                try{return m.invoke(target,params);}catch(InvocationTargetException e){throw e.getCause();}
            });
    }
    Bracket bracket;
    void attach()throws Exception{
        session=get(camera,"captureSession");
        check(session!=null,"camera unavailable");
        reader=(ImageReader)get(camera,"rawImageReader");
        Constructor<?> ctor=Class.forName(ROOT+"CameraEngine$ImageListener").getDeclaredConstructor(camera.getClass(),long.class);
        ctor.setAccessible(true);
        original=(ImageReader.OnImageAvailableListener)ctor.newInstance(camera,((AtomicLong)get(camera,"sessionGen")).get());
        saver=get(a,"dngSaver");
        outer=(ExecutorService)get(saver,"diskExecutor");
        worker=outer;
        inner=(ExecutorService)get(worker,"delegate");
        field(worker,"delegate").set(worker,wrap(inner,true));
        field(saver,"diskExecutor").set(saver,wrap(outer,false));
        bracket=new Bracket(this);
        reader.setOnImageAvailableListener("yes".equals(args.getString("control"))?this::frame:bracket::receive,handler);
    }
    int guard()throws Exception{
        int t=a.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED)).getIntExtra("temperature",999);
        check(t>0 && t<405 && a.getSystemService(PowerManager.class).getCurrentThermalStatus()<2,"cooldown "+t);
        check(dir.getUsableSpace()>1500000000L && session==get(camera,"captureSession"),"session or space changed");
        check(a.hasWindowFocus() && !(boolean)get(a,"captureInFlight") && (int)get(a,"cameraMode")==0
                && (int)get(a,"timerMode")==0 && num("stackMode")==0,"requires idle Photo");
        return t;
    }
    Set<String> names(){
        String[] files=new File("/sdcard/DCIM/Magix").list((d,n)->n.startsWith("IMG_") && n.endsWith(".jpg"));
        return new HashSet<>(Arrays.asList(files==null?new String[0]:files));
    }
    void capture(int index,String mode,boolean export)throws Exception{
        Handler ui=new Handler(Looper.getMainLooper());
        Shot s=new Shot();s.id="shot"+index;s.export=export;
        SharedPreferences prefs=(SharedPreferences)Class.forName("studio.GlassTokens").getMethod("prefs",Context.class).invoke(null,a);
        prefs.edit().putBoolean("studio_auto_film_hdr",mode.equals("auto")).apply();
        Class<?> save=Class.forName(ROOT+"DngSaver");
        save.getMethod("setSaveDng",boolean.class).invoke(null,export);
        Set<String> before=names();
        sync(ui,()->{
            guard();
            Object gov=get(a,"thermalGovernor");
            gov.getClass().getMethod("notifyInteraction").invoke(gov);
        });
        Thread.sleep(1400);
        long until=now()+3000000000L;
        while(now()<until && now()-lng("lastRawArrivalNs")>=500000000L)Thread.sleep(50);
        sync(ui,()->{
            s.info.put("control","yes".equals(args.getString("control"))).put("temp",guard()).put("case",mode).put("export",export).put("id",s.id)
                .put("target",get(camera,"aeTargetRawMean")).put("fps",get(camera,"currentCameraFps"))
                .put("camera",get(a,"currentCameraId"));
            check(now()-lng("lastRawArrivalNs")<500000000L,"stale RAW");
            View button=a.findViewById(a.getResources().getIdentifier("btn_shutter","id","com.s24film.camera"));
            check(button!=null && button.isEnabled(),"shutter unavailable");
            s.counter=(int)get(a,"rollFrameCounter");
            if(!mode.equals("auto"))camera.getClass().getMethod("setFlashMode",int.class).invoke(camera,0);
            if(mode.equals("hdr")){
                check((boolean)get(camera,"manualAeActive"),"meter not ready");
                camera.getClass().getMethod("setStackMode",int.class).invoke(camera,2);
            }
            studio.FinishLab.path="unchanged";
            s.press=now();shot=s;
            check(button.performClick(),"rejected");
            s.info.put("stack",num("stackMode"));
        });
        while(now()-s.press<16000000000L){
            Thread.sleep(12);
            sync(ui,()->{if((int)get(a,"rollFrameCounter")!=s.counter && !(boolean)get(a,"captureInFlight"))s.roll=now();});
            if(s.roll!=0)break;
        }
        check(s.roll>0,"save timed out");
        check(s.saved.await(5,TimeUnit.SECONDS),"worker unavailable");
        sync(handler,()->{reconcile(s);shot=null;});
        if(failure!=null)throw new Exception(failure);
        if(mode.equals("hdr"))camera.getClass().getMethod("setStackMode",int.class).invoke(camera,0);
        Set<String> added=names();added.removeAll(before);
        check(added.size()==1,"JPEG count "+added.size());
        s.info.put("originalJpeg",com.s24film.camera.JpegBlocks.control);
        s.info.put("finishPath",studio.FinishLab.path).put("originalFinish",studio.FinishLab.control);
        s.info.put("controller",s.controller).put("dropped",s.dropped);
        s.info.put("press",s.press).put("submit",s.submit).put("start",s.start).put("done",s.done)
            .put("roll",s.roll).put("jpeg",added.iterator().next()).put("callbacks",s.frames.size());
        report("SHOT "+s.info);
        try(PrintWriter out=new PrintWriter(new File(dir,s.id+".csv"))){
            out.println("start,end,stamp,frame,iso,ns,lastIso,lastNs,phase,count,settle,wait,active,targetIso,targetNs,arrival,eventualFrame,eventualIso,eventualNs");
            for(long[] row:s.frames){
                for(int i=0;i<row.length;i++){if(i>0)out.print(',');out.print(row[i]);}
                out.println();
            }
        }
        write(new File(dir,s.id+".json"),s.info.toString().getBytes("UTF-8"));
    }
    public void onCreate(Bundle b){args=b;
        com.s24film.camera.JpegBlocks.control="yes".equals(b.getString("control")) || "yes".equals(b.getString("originalJpeg"));
        studio.FinishLab.control="yes".equals(b.getString("control")) || "yes".equals(b.getString("originalFinish"));start();}
    public void onStart(){
        int code=0;
        try{
            check(PKG.equals(getTargetContext().getPackageName()),"lab only");
            a=startActivitySync(new Intent().setClassName(PKG,ROOT+"MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            String run=args.getString("run","trial");
            check(run.matches("[a-zA-Z0-9_-]{1,40}"),"invalid run");
            dir=new File(a.getExternalCacheDir(),run);
            check(dir.mkdir(),"use a fresh run name");
            // Some launches reopen the device after the activity becomes visible.
            // Require ongoing RAW delivery from the same session before attaching.
            long deadline=now()+20000000000L, previous=0;
            int fresh=0;
            Object last=null;
            Thread.sleep(3000);
            while(fresh<8){
                check(now()<deadline,"RAW startup timeout");
                Thread.sleep(100);
                Object engine=get(a,"cameraEngine");
                if(engine==null)continue;
                Object candidate=get(engine,"captureSession");
                long stamp=(long)get(engine,"lastRawArrivalNs");
                if(candidate==null || candidate!=last || now()-stamp>450000000L)fresh=0;
                else if(stamp>previous && (float)get(engine,"aeTargetRawMean")>0)fresh++;
                previous=stamp;last=candidate;
            }
            camera=get(a,"cameraEngine");handler=(Handler)get(camera,"cameraHandler");
            sync(handler,this::attach);
            String[] modes=args.getString("modes","auto").split(",");
            check(modes.length<=10,"too many shots");
            for(int i=0;i<modes.length;i++){
                check(modes[i].matches("auto|hdr|single"),"invalid mode");
                capture(i+1,modes[i],"yes".equals(args.getString("export")));
            }
            code=-1;report("LAB_COMPLETE");
        }catch(Throwable t){report("LAB_STOP "+android.util.Log.getStackTraceString(t));}
        finally{
            try{
                if(handler!=null)sync(handler,()->{
                    if(outer!=null)field(saver,"diskExecutor").set(saver,outer);
                    if(inner!=null)field(worker,"delegate").set(worker,inner);
                    if(bracket!=null)bracket.close();
                    if(original!=null)reader.setOnImageAvailableListener(original,handler);
                });
            }catch(Exception e){report("detach "+e);}
            finish(code,new Bundle());
        }
    }
}
