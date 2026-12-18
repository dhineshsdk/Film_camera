package studio.checks;

import android.content.*;
import android.graphics.BitmapFactory;
import android.os.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import android.hardware.camera2.CaptureResult;
import org.json.JSONObject;

/** Studio-only instrumentation. Each accepted request saves a real photograph. */
public final class OpticsRun extends Sweep {
    private Object camera, session, original, governor;
    private Method apply, read;
    private int stock;
    private String cameraId;
    private float zoom;
    private PowerManager power;
    private long lastTap;
    private static final String ROOT = "com.s24film.camera.";
    private static final File DIR = new File("/sdcard/DCIM/Magix");

    private static Object field(Object owner, String key) throws Exception {
        Field f = owner.getClass().getDeclaredField(key);
        f.setAccessible(true);
        return f.get(owner);
    }

    private static void require(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException(reason);
    }

    interface Task { void run() throws Exception; }

    private void ui(Task job) throws Exception {
        main(() -> {
            try { job.run(); }
            catch (Exception e) { throw new IllegalStateException(e); }
        });
    }

    private void guard() throws Exception {
        require(power.getCurrentThermalStatus() < PowerManager.THERMAL_STATUS_SEVERE,
                "system thermal stop");
        int battery = temp();
        require(battery > 0 && battery < 410, "battery reading unavailable or cooldown");
        require(Environment.getExternalStorageDirectory().getUsableSpace() > 1073741824L,
                "low free space");
        require(camera == field(a,"cameraEngine") && session == field(camera,"captureSession")
                && cameraId.equals(field(a,"currentCameraId"))
                && (float)field(a,"userSensorZoom") == zoom, "camera or session changed");
        require((int)field(a,"cameraMode")==0 && (int)field(a,"timerMode")==0
                && (int)field(a,"queuedRapidShots")==0 && (int)field(a,"intervalRemainingShots")==0
                && !(boolean)field(a,"captureInFlight"), "requires idle Photo, timer off");
        require(stock == (int)active.invoke(null), "film changed");
    }

    private void setup() throws Exception {
        Class<?> c = a.getClass();
        camera = field(a,"cameraEngine");
        session = field(camera,"captureSession");
        require(session != null, "no camera session");
        cameraId = (String)field(a,"currentCameraId");
        zoom = (float)field(a,"userSensorZoom");
        governor = field(a,"thermalGovernor");
        power = a.getSystemService(PowerManager.class);
        active = Class.forName(ROOT+"VulkanRenderer").getDeclaredMethod("nativeGetActiveLookIndex");
        active.setAccessible(true);
        stock = (int)active.invoke(null);
        require(stock >= 0 && stock < 243, "choose a film before testing");
        shutter = a.findViewById(a.getResources().getIdentifier("btn_shutter","id","com.s24film.camera"));
        require(shutter!=null, "no capture route");
        read = c.getDeclaredMethod("getOpticsConfigCopy");
        read.setAccessible(true);
        apply = c.getDeclaredMethod("applyWavefrontOpticsConfig",read.getReturnType());
        apply.setAccessible(true);
        guard();
        original = read.invoke(a);
    }

    private Object config(int lens, boolean stack, boolean bypass) throws Exception {
        Class<?> c = original.getClass();
        Object obj = c.getConstructor().newInstance();
        c.getField("lensIndex").setInt(obj,lens);
        c.getField("lensFxEnabled").setBoolean(obj,!bypass);
        c.getField("locaStrength").setFloat(obj,0f);
        c.getField("diffractionStrength").setFloat(obj,0f);
        if (stack) {
            c.getField("liveDepthBokeh").setBoolean(obj,true);
            c.getField("mistDensity").setFloat(obj,.35f);
            c.getField("relightMode").setInt(obj,2);
        }
        return obj;
    }

    private void checkConfig(Object expected) throws Exception {
        Object actual = read.invoke(a);
        for (Field f: expected.getClass().getFields()) {
            if (!Modifier.isStatic(f.getModifiers()))
                require(Objects.equals(f.get(expected),f.get(actual)), "mismatch "+f.getName());
        }
    }

    private long raw() throws Exception { return (long)field(camera,"lastRawArrivalNs"); }

    private JSONObject telemetry() throws Exception {
        JSONObject o = new JSONObject().put("batteryTenthsC",temp())
                .put("systemStatus",power.getCurrentThermalStatus());
        for(String k:new String[]{"aeTargetRawMean","resultIso","resultExposureNs","filmDigitalGain",
                  "aeAfLocked","currentCameraFps","previewFrameNs","manualIso","manualShutterNs"})
            o.put(k,field(camera,k));
        for (String getter : new String[]{"getStage","getMode","getMaxLiveBurst","getEcoStride"})
            o.put(getter.substring(3),governor.getClass().getMethod(getter).invoke(governor));
        return o;
    }

    private Set<String> jpegs() {
        String[] names=DIR.list((dir,name)->name.startsWith("IMG_") && name.endsWith(".jpg"));
        require(names!=null, "cannot enumerate Studio photos");
        return new HashSet<>(Arrays.asList(names));
    }

    private void shot(int seq,String name,Object cfg,boolean change) throws Exception {
        if (change) {
            ui(()->{guard();apply.invoke(a,cfg);checkConfig(cfg);});
            Thread.sleep(900);
        }
        // Leave a small pre-roll window for frame validation. Never catch up by firing early.
        long wait = lastTap+2600-SystemClock.elapsedRealtime();
        if(lastTap>0 && wait>0) Thread.sleep(wait);
        Set<String> before=jpegs();
        long start=SystemClock.elapsedRealtime(), seen=System.nanoTime();
        int frames=0;
        while((frames<3 || SystemClock.elapsedRealtime()<lastTap+3000)
                && SystemClock.elapsedRealtime()-start<8000) {
            Thread.sleep(45);
            long stamp=raw(),age=System.nanoTime()-stamp;
            if(stamp>seen && age>=0 && age<500000000L){seen=stamp;frames++;}
        }
        require(frames>=3,"fresh RAW timeout");
        if((name.equals("clean") || name.equals("trace")) && "1".equals(args.getString("finder","0"))){
            ui(()->governor.getClass().getMethod("notifyInteraction").invoke(governor));
            Thread.sleep(750);
            android.graphics.Bitmap b=getUiAutomation().takeScreenshot();
            try(FileOutputStream out=new FileOutputStream(new File(a.getExternalCacheDir(),"finder"+seq+".png"))){
                b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
            }finally{b.recycle();}
        }
        JSONObject row=new JSONObject().put("seq",seq).put("case",name).put("stock",stock)
                .put("camera",cameraId).put("zoom",zoom).put("before",telemetry());
        ui(()->{
            guard();
            checkConfig(cfg);
            long age=System.nanoTime()-raw();
            require(shutter.isEnabled() && age>=0 && age<500000000L,"shutter not ready");
            if(name.equals("clean")){
                Object finder=field(field(field(a,"dngSaver"),"diskExecutor"),"finder");
                android.view.SurfaceView surface=(android.view.SurfaceView)field(a,"surfaceView");
                synchronized(finder){
                    ArrayDeque<?> q=(ArrayDeque<?>)field(finder,"history");
                    report("HISTORY "+q.size()+" "+surface.getWidth()+"x"+surface.getHeight()
                        +" copying="+field(finder,"copying")+" age="+(q.isEmpty()?-1:(System.nanoTime()-(long)field(q.peekLast(),"stamp"))/1000000));
                }
            }
            roll=(int)field(a,"rollFrameCounter");
            long now=SystemClock.elapsedRealtime();
            row.put("readyWaitMs",now-start).put("intervalMs",lastTap==0?0:now-lastTap);
            lastTap=now;
            require(shutter.performClick(),"shutter rejected");
        });
        boolean[] saved={false};
        while(!saved[0] && SystemClock.elapsedRealtime()-lastTap<18000) {
            Thread.sleep(50);
            ui(()->saved[0]=(int)field(a,"rollFrameCounter")!=roll && !(boolean)field(a,"captureInFlight"));
        }
        require(saved[0],"save timeout, no retry");
        row.put("rollMs",SystemClock.elapsedRealtime()-lastTap);
        Set<String> added=jpegs();
        added.removeAll(before);
        require(added.size()==1,"expected one new JPEG, found "+added.size());
        File file=new File(DIR,added.iterator().next());
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),bounds);
        require(bounds.outWidth>0 && bounds.outHeight>0 && file.length()>0,"invalid JPEG header");
        ui(()->checkConfig(cfg));
        row.put("after",telemetry()).put("jpeg",file.getName()).put("bytes",file.length())
                .put("width",bounds.outWidth).put("height",bounds.outHeight);
        report("OPTICS "+row);
        ui(this::guard);
    }

    // Test-only tap at the native master -> StillWorker handoff. Sample before
    // enqueueing so the in-place finish cannot race the read. Exclude these
    // runs from latency benchmarks. Never keep the full master after submission.
    private void traceSeries(int n,Object clean)throws Exception {
        Object saver=field(a,"dngSaver");
        Field disk=saver.getClass().getDeclaredField("diskExecutor");
        disk.setAccessible(true);
        ExecutorService worker=(ExecutorService)disk.get(saver);
        int[] samples={0};
        Throwable[] failure={null};
        Object probe=Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{ExecutorService.class},
                (proxy,method,params)->{
            if(method.getName().equals("execute") && params[0].getClass().getName().endsWith("$SaveTask")){
                try{
                    Object job=params[0];
                    byte[] rgba=(byte[])field(job,"masterRgba");
                    int w=(int)field(job,"masterW"),h=(int)field(job,"masterH");
                    require(w>0 && h>0 && rgba.length==4L*w*h,"bad master");
                    CaptureResult meta=(CaptureResult)field(job,"captureResult");
                    int seq=++samples[0];
                    int step=8;
                    byte[] rgb=new byte[(w/step)*(h/step)*3];
                    int p=0;
                    for(int j=0;j<h/step;j++)for(int i=0;i<w/step;i++){
                        int off=4*((j*step+step/2)*w+i*step+step/2);
                        rgb[p++]=rgba[off];rgb[p++]=rgba[off+1];rgb[p++]=rgba[off+2];
                    }
                    try(FileOutputStream out=new FileOutputStream(new File(a.getExternalCacheDir(),"master"+seq+".ppm"))){
                        out.write(("P6\n"+(w/step)+" "+(h/step)+"\n255\n").getBytes("US-ASCII"));
                        out.write(rgb);
                    }
                    android.hardware.camera2.CameraCharacteristics chars=
                        (android.hardware.camera2.CameraCharacteristics)field(camera,"characteristics");
                    report("MASTER "+new JSONObject().put("seq",seq).put("width",w).put("height",h)
                        .put("staticBlack",field(camera,"staticBlackLevel"))
                        .put("dynamicBlack",Arrays.toString(meta.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL)))
                        .put("white",chars.get(android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL))
                        .put("autoSceneWb",field(camera,"autoSceneWb"))
                        .put("rendererGains",Arrays.asList(field(camera,"dngGainR"),field(camera,"dngGainG"),field(camera,"dngGainB")))
                        .put("neutralPoint",Arrays.toString(meta.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT)))
                        .put("deviceGains",String.valueOf(meta.get(CaptureResult.COLOR_CORRECTION_GAINS)))
                        .put("deviceMatrix",String.valueOf(meta.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)))
                        .put("toneMode",meta.get(CaptureResult.TONEMAP_MODE))
                        .put("rotation",field(job,"rotationDeg")).put("iso",meta.get(CaptureResult.SENSOR_SENSITIVITY))
                        .put("ns",meta.get(CaptureResult.SENSOR_EXPOSURE_TIME)));
                }catch(Exception e){failure[0]=e;}
            }
            try{return method.invoke(worker,params);}
            catch(InvocationTargetException e){throw e.getCause();}
        });
        disk.set(saver,probe);
        try{
            for(int i=1;i<=n;i++){
                shot(i,"trace",clean,i==1);
                require(failure[0]==null && samples[0]==i,"missing native sample "+failure[0]);
            }
        }finally{disk.set(saver,worker);}
    }

    private void stockSeries(boolean verifyHdr) throws Exception {
        int saved=(int)field(a,"pickedLookIndex");
        Class<?> picker=Class.forName(ROOT+"MainActivity$LookPicked");
        Constructor<?> make=picker.getDeclaredConstructor(a.getClass());
        make.setAccessible(true);
        Object callback=make.newInstance(a);
        Method select=picker.getDeclaredMethod("onLookPicked",int.class);
        select.setAccessible(true);
        Object clean=config(0,false,true);
        int seq=0;
        try{
            for(int id:new int[]{19,33,40,50,87,24}){
                ui(()->{guard();select.invoke(callback,id);stock=id;
                    governor.getClass().getMethod("notifyInteraction").invoke(governor);});
                Thread.sleep(1600);
                shot(++seq,"film-"+id,clean,true);
                if(verifyHdr){
                    require((int)field(camera,"stackFrames")==4 && (int)field(camera,"stackPhase")==3,
                            "Missing four-frame bracket");
                    require(!(boolean)field(camera,"stackActive") && !(boolean)field(camera,"nightRestore")
                            && (int)field(camera,"stackMode")==0,"HDR leaked into next shot");
                }
            }
        }finally{
            ui(()->select.invoke(callback,saved));
        }
    }

    private void video() throws Exception {
        Method mode=a.getClass().getDeclaredMethod("setCameraMode",int.class);
        mode.setAccessible(true);
        Object recorder=field(a,"videoRecorder");
        Method recording=recorder.getClass().getDeclaredMethod("isRecording");
        recording.setAccessible(true);
        Method stop=recorder.getClass().getDeclaredMethod("stopRecording");
        stop.setAccessible(true);
        require(a.checkSelfPermission("android.permission.RECORD_AUDIO")!=0,"silent test only");
        require(!(boolean)recording.invoke(recorder) && temp()<390 && power.getCurrentThermalStatus()<2,"cooldown");
        android.view.View button=(android.view.View)field(a,"btnRecordVideo");
        File file=null;
        int duration=Math.min(150,Math.max(5,Integer.parseInt(args.getString("seconds","120"))));
        try {
            ui(()->mode.invoke(a,5));
            Thread.sleep(2500);
            ui(()->{require((boolean)field(a,"videoMode") && button.isEnabled(),"Cinema unavailable");
                require(button.performClick(),"record rejected");});
            Thread.sleep(1000);
            require((boolean)recording.invoke(recorder),"record failed");
            file=(File)field(recorder,"currentMp4File");
            require(file!=null && file.getParentFile().getCanonicalFile().equals(DIR.getCanonicalFile()),"unknown video");
            for(int i=1;i<=duration;i++){
                int t=temp(),s=power.getCurrentThermalStatus();
                if(i%5==0 || i==1)report("VIDEO "+i+" "+t+" "+s+" "+field(camera,"currentCameraFps")+" "+file.length());
                if(t>=410 || t<=0 || s>=3 || DIR.getUsableSpace()<1500000000L ||
                        new File(a.getExternalCacheDir(),"stop-video-test").exists()){report("LIMIT "+i);break;}
                require((boolean)recording.invoke(recorder),"recorder ended early");
                Thread.sleep(1000);
            }
        }finally{
            runOnMainSync(()->{try{if((boolean)recording.invoke(recorder))stop.invoke(recorder);}
                catch(Exception e){throw new IllegalStateException(e);}});
            for(int i=0;i<60 && (boolean)recording.invoke(recorder);i++)Thread.sleep(200);
            Thread.sleep(2200);
            ui(()->mode.invoke(a,0));
        }
        android.media.MediaMetadataRetriever r=new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(file.getPath());
            long ms=Long.parseLong(r.extractMetadata(9));
            report("MOVIE "+file.getName()+" durationMs="+ms+" size="+r.extractMetadata(18)+"x"+r.extractMetadata(19)
                +" frames="+r.extractMetadata(32)+" audio="+r.extractMetadata(16)+" bytes="+file.length());
            for(long m:new long[]{0,ms/2,Math.max(0,ms-250)}){
                android.graphics.Bitmap b=r.getScaledFrameAtTime(m*1000,3,320,240);
                require(b!=null,"decode failed");b.recycle();
            }
        }finally{r.release();}
    }

    @Override public void onStart() {
        Bundle out=new Bundle();
        String error="";
        try {
            String test=args.getString("test","");
            int n=Integer.parseInt(args.getString("count","1"));
            require(test.equals("hdrStocks") || test.equals("stocks") || test.equals("video") || test.equals("depth") || test.equals("meter") || test.equals("clean") || test.equals("lenses") || test.equals("effects") || test.equals("bypass"),"specify test");
            require(n>=1 && n<=100 && (test.equals("clean") || (test.equals("depth") && n<=3) || n==1),"bad count");
            a=startActivitySync(new Intent().setClassName("com.s24film.studio",ROOT+"MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Thread.sleep(3000);
            // Samsung can reopen the session during startup. Bind the test only after
            // live metering and a fresh RAW frame, retaining strict checks during the run.
            long deadline=SystemClock.elapsedRealtime()+14000;
            while(true){
                Object engine=field(a,"cameraEngine");
                if(engine!=null && field(engine,"captureSession")!=null
                        && (float)field(engine,"aeTargetRawMean")>0
                        && System.nanoTime()-(long)field(engine,"lastRawArrivalNs")<450000000L)break;
                require(SystemClock.elapsedRealtime()<deadline,"no live metered RAW stream");
                Thread.sleep(200);
            }
            ui(this::setup);
            ui(()->governor.getClass().getMethod("notifyInteraction").invoke(governor));
            if(test.equals("stocks") || test.equals("hdrStocks")) stockSeries(test.equals("hdrStocks"));
            else if(test.equals("video")) video();
            else if(test.equals("depth")) {
                Object cfg=config(0,false,false);
                cfg.getClass().getField("liveDepthBokeh").setBoolean(cfg,true);
                ui(()->{guard();apply.invoke(a,cfg);});
                Object last=null;
                int samples=Math.max(40,Math.min(480,Integer.parseInt(args.getString("samples","40"))));
                for(int i=0;i<samples;i++){
                    Thread.sleep(250);
                    ui(this::guard);
                    Object r=camera.getClass().getMethod("getLatestLiveDepth").invoke(camera);
                    report("DEPTH "+i+" "+(r==null?-1:field(r,"inferenceMs"))+" "+(last!=r)+" "+field(camera,"liveDepthIntervalNs")+" "+telemetry());
                    last=r;
                }
                  if(samples>40){
                      ui(()->governor.getClass().getMethod("notifyInteraction").invoke(governor));
                      Thread.sleep(1700);
                      report("RESUME "+telemetry()+" floor="+field(camera,"previewFrameNs"));
                  }
                  for(int i=1;i<=n;i++)shot(i,"depth-"+i,cfg,false);
            } else if(test.equals("meter")) {
                // Simulate a bad initial meter reference in this instrumentation session only.
                Field target=camera.getClass().getDeclaredField("aeTargetRawMean");
                target.setAccessible(true);
                Handler handler=(Handler)field(camera,"cameraHandler");
                float old=target.getFloat(camera);
                require(old>0 && old<.18f,"expected normal initial reference");
                try {
                    report("BASE "+telemetry());
                    boolean dark="dark".equals(args.getString("fault",""));
                    handler.post(()->{try{target.setFloat(camera,dark?.01f:.8f);}catch(Exception ignored){}});
                    for(int i=0;i<16;i++){
                        Thread.sleep(400);
                        ui(this::guard);
                        float[] zones=(float[])field(camera,"zoneBuf");
                        report("METER "+target.getFloat(camera)+" "+field(camera,"resultIso")+" "+zones[25]+" "+zones[12]);
                    }
                    require(target.getFloat(camera)<.18f && target.getFloat(camera)>.022f,"exposure did not recover");
                } finally {
                    handler.post(()->{try{target.setFloat(camera,old);}catch(Exception ignored){}});
                }
            } else if(test.equals("clean")) {
                Object clean=config(0,false,true);
                if("1".equals(args.getString("trace","0")))traceSeries(n,clean);
                else for(int i=1;i<=n;i++) shot(i,"clean",clean,i==1);
            } else if(test.equals("lenses")||test.equals("effects")) {
                int start=Integer.parseInt(args.getString("start","0"));
                int limit=test.equals("lenses")?10:19;
                require(start>=0 && start<limit,"bad starting index");
                for(int i=start;i<limit;i++) {
                    if(test.equals("lenses")){shot(i+1,"lens-"+i,config(i,false,false),true);continue;}
                    Object cfg=config(0,false,false);
                    Class<?> type=cfg.getClass();
                    String label;
                    if(i<5) {
                        type.getField("liveDepthBokeh").setBoolean(cfg,true);
                        type.getField("bokehShape").setInt(cfg,i);
                        type.getField("apertureF").setFloat(cfg,1.4f);
                        label="iris-"+i;
                    } else if(i<10) {
                        type.getField("relightMode").setInt(cfg,i-5);
                        label="light-"+(i-5);
                    } else if(i<15) {
                        type.getField("depthVisMode").setInt(cfg,i-10);
                        label="monitor-"+(i-10);
                    } else {
                        label=new String[]{"locaStrength","diffractionStrength","mistDensity","tiltShiftEnabled"}[i-15];
                        if(i==18)type.getField(label).setBoolean(cfg,true);
                        else type.getField(label).setFloat(cfg,.75f);
                    }
                    shot(i+1,label,cfg,true);
                }
            } else {
                shot(1,"neutral",config(0,false,true),true);
                shot(2,"stack",config(1,true,false),true);
                shot(3,"lens-toggle-only",config(1,true,true),true);
                shot(4,"neutral-repeat",config(0,false,true),true);
            }
        } catch(Throwable t){error=android.util.Log.getStackTraceString(t);}
        finally {
            if(original!=null) {
                try {
                    Throwable[] problem={null};
                    runOnMainSync(()->{
                        try {
                            require(!a.isDestroyed() && !a.isFinishing(),"activity closed");
                            apply.invoke(a,original);
                            checkConfig(original);
                        }catch(Throwable t){problem[0]=t;}
                    });
                    if(problem[0]!=null)throw problem[0];
                }catch(Throwable t){error+=" RESTORE FAILED "+t;}
            }
        }
        out.putString("stream",error.isEmpty()?"OPTICS_COMPLETE\n":"OPTICS_STOP "+error+"\n");
        finish(error.isEmpty()?-1:0,out);
    }
}
