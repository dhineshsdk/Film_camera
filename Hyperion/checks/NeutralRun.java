package studio.checks;
import studio.capture.JpegPayload;

import android.app.*;
import android.content.*;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.*;
import android.util.Size;
import android.view.*;
import android.widget.FrameLayout;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;

/** Isolated Camera2 JPEG reference. No Studio renderer or gallery publication. */
public final class NeutralRun extends Instrumentation {
    public static final class Finder extends Activity {
        final CountDownLatch ready=new CountDownLatch(1);
        SurfaceView view;
        volatile boolean visible;
        @Override public void onCreate(Bundle state){
            super.onCreate(state);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            FrameLayout root=new FrameLayout(this);
            view=new SurfaceView(this);
            int w=getResources().getDisplayMetrics().widthPixels;
            root.addView(view,new FrameLayout.LayoutParams(w,w*4/3,Gravity.CENTER));
            setContentView(root);
        }
        void configure(Size size){
            SurfaceHolder holder=view.getHolder();
            holder.addCallback(new SurfaceHolder.Callback(){
                public void surfaceCreated(SurfaceHolder h){}
                public void surfaceChanged(SurfaceHolder h,int format,int w,int height){
                    if(w==size.getWidth() && height==size.getHeight())ready.countDown();
                }
                public void surfaceDestroyed(SurfaceHolder h){visible=false;}
            });
            holder.setFixedSize(size.getWidth(),size.getHeight());
        }
        @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);visible=focus;}
    }

    private static Size select(Size[] sizes,long target){
        return Arrays.stream(sizes).filter(s->s.getWidth()*3==s.getHeight()*4)
            .min(Comparator.comparingLong(s->Math.abs((long)s.getWidth()*s.getHeight()-target)))
            .orElseThrow(()->new IllegalStateException("4:3 output unavailable"));
    }
    private static void check(boolean ok,String why){
        if(!ok)throw new IllegalStateException(why);
    }
    private static int temperature(Context c){
        Intent b=c.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return b==null?-1:b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,-1);
    }
    private static void guard(Finder a){
        int t=temperature(a);
        check(a.visible && a.view.getHolder().getSurface().isValid(),"finder not visible");
        check(t>0 && t<410 && a.getSystemService(PowerManager.class).getCurrentThermalStatus()<3,"thermal stop");
    }
    private Bundle args;
    private int iso;
    private long exposure;
    private CaptureRequest request(CameraDevice device,Surface surface,int template)throws Exception{
        CaptureRequest.Builder b=device.createCaptureRequest(template);
        b.addTarget(surface);
        b.set(CaptureRequest.CONTROL_MODE,CaptureRequest.CONTROL_MODE_AUTO);
        b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
        b.set(CaptureRequest.CONTROL_AWB_MODE,CaptureRequest.CONTROL_AWB_MODE_AUTO);
        b.set(CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_OFF);
        b.set(CaptureRequest.CONTROL_EFFECT_MODE,CaptureRequest.CONTROL_EFFECT_MODE_OFF);
        String variant=args.getString("variant","");
        if(variant.equals("yuvUnder") || variant.equals("yuvTone"))
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,-2);
        if(variant.equals("zsl") && template==CameraDevice.TEMPLATE_STILL_CAPTURE)
            b.set(CaptureRequest.CONTROL_ENABLE_ZSL,true);
        if(variant.equals("hdr")){
            b.set(CaptureRequest.CONTROL_MODE,CaptureRequest.CONTROL_MODE_USE_SCENE_MODE);
            b.set(CaptureRequest.CONTROL_SCENE_MODE,CaptureRequest.CONTROL_SCENE_MODE_HDR);
        }
        if(variant.equals("fast") && template==CameraDevice.TEMPLATE_STILL_CAPTURE){
            b.set(CaptureRequest.TONEMAP_MODE,CaptureRequest.TONEMAP_MODE_FAST);
            b.set(CaptureRequest.NOISE_REDUCTION_MODE,CaptureRequest.NOISE_REDUCTION_MODE_FAST);
        }
        if(variant.equals("curve") || variant.equals("shoulder")){
            float[] curve=new float[256];
            for(int i=0;i<128;i++){
                float x=i/127f;
                curve[2*i]=x;
                curve[2*i+1]=variant.equals("curve")?(float)Math.pow(x,1.0/2.3)
                    :(float)(1.0-Math.pow(1.0-x,5.5));
            }
            b.set(CaptureRequest.TONEMAP_MODE,CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE);
            b.set(CaptureRequest.TONEMAP_CURVE,new android.hardware.camera2.params.TonemapCurve(curve,curve,curve));
        }
        if(iso>0 && template==CameraDevice.TEMPLATE_STILL_CAPTURE){
            b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_OFF);
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME,exposure);
            b.set(CaptureRequest.SENSOR_SENSITIVITY,iso);
            b.set(CaptureRequest.SENSOR_FRAME_DURATION,Math.max(33333333L,exposure));
        }
        return b.build();
    }
    private static boolean settled(TotalCaptureResult r){
        return r!=null && Objects.equals(r.get(CaptureResult.CONTROL_AE_STATE),CaptureResult.CONTROL_AE_STATE_CONVERGED)
            && Objects.equals(r.get(CaptureResult.CONTROL_AWB_STATE),CaptureResult.CONTROL_AWB_STATE_CONVERGED);
    }
    @Override public void onCreate(Bundle b){args=b;start();}
    @Override public void onStart(){
        HandlerThread thread=new HandlerThread("NeutralCamera");
        thread.start();
        Handler handler=new Handler(thread.getLooper());
        Finder a=null;
        CameraDevice camera=null;
        CameraCaptureSession session=null;
        StringBuilder log=new StringBuilder();
        boolean success=false;
        try{
            Context ctx=getTargetContext();
            CameraManager manager=ctx.getSystemService(CameraManager.class);
            String id=Arrays.stream(manager.getCameraIdList()).filter(key->{
                try{return Objects.equals(manager.getCameraCharacteristics(key).get(CameraCharacteristics.LENS_FACING),
                        CameraCharacteristics.LENS_FACING_BACK);}
                catch(CameraAccessException e){return false;}
            }).findFirst().orElseThrow();
            CameraCharacteristics chars=manager.getCameraCharacteristics(id);
            log.append("CAPS tones=").append(Arrays.toString(chars.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)))
                .append(" points=").append(chars.get(CameraCharacteristics.TONEMAP_MAX_CURVE_POINTS))
                .append(" scenes=").append(Arrays.toString(chars.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES)))
                .append(" nr=").append(Arrays.toString(chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)))
                .append(" evStep=").append(chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP))
                .append(" clock=").append(chars.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE))
                .append(" zsl=").append(chars.getAvailableCaptureRequestKeys().contains(CaptureRequest.CONTROL_ENABLE_ZSL)).append("\n");
            iso=Integer.parseInt(args.getString("iso","0"));
            exposure=Long.parseLong(args.getString("ns","0"));
            if(iso!=0 || exposure!=0){
                check(iso>0 && exposure>0 && exposure<=250000000L,"need ISO and exposure in ns");
                check(Arrays.stream(chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES))
                        .anyMatch(cap->cap==CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
                    && chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE).contains(iso)
                    && chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE).contains(exposure),
                    "unsupported sensor controls");
            }
            StreamConfigurationMap map=chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            boolean yuv=args.getString("variant","").startsWith("yuv");
            int format=yuv?ImageFormat.YUV_420_888:ImageFormat.JPEG;
            Size jpeg=select(map.getOutputSizes(format),12000000);
            Size preview=select(map.getOutputSizes(SurfaceHolder.class),1200000);
            long start=SystemClock.elapsedRealtime();
            Finder finder=(Finder)startActivitySync(new Intent(ctx,Finder.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            a=finder;
            runOnMainSync(()->finder.configure(preview));
            check(a.ready.await(5,TimeUnit.SECONDS),"preview surface timeout");
            CompletableFuture<CameraDevice> opened=new CompletableFuture<>();
            manager.openCamera(id,new CameraDevice.StateCallback(){
                public void onOpened(CameraDevice d){if(!opened.complete(d))d.close();}
                public void onDisconnected(CameraDevice d){onError(d,-1);}
                public void onError(CameraDevice d,int error){
                    d.close();opened.completeExceptionally(new IOException("Camera error "+error));
                }
            },handler);
            camera=opened.orTimeout(6,TimeUnit.SECONDS).get();
            try(ImageReader reader=ImageReader.newInstance(jpeg.getWidth(),jpeg.getHeight(),format,2)){
                CompletableFuture<CameraCaptureSession> configured=new CompletableFuture<>();
                Surface surface=a.view.getHolder().getSurface();
                camera.createCaptureSession(Arrays.asList(surface,reader.getSurface()),new CameraCaptureSession.StateCallback(){
                    public void onConfigured(CameraCaptureSession s){if(!configured.complete(s))s.close();}
                    public void onConfigureFailed(CameraCaptureSession s){s.close();configured.completeExceptionally(new IOException("Session failed"));}
                },handler);
                session=configured.orTimeout(6,TimeUnit.SECONDS).get();
                AtomicReference<TotalCaptureResult> latest=new AtomicReference<>();
                session.setRepeatingRequest(request(camera,surface,CameraDevice.TEMPLATE_PREVIEW),new CameraCaptureSession.CaptureCallback(){
                    public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult r){latest.set(r);}
                },handler);
                for(int i=0;i<120 && latest.get()==null;i++)Thread.sleep(50);
                check(latest.get()!=null,"no preview frames");
                log.append("PREVIEW ").append(id).append(" ").append(preview).append(" ").append(jpeg)
                    .append(" firstResultMs=").append(SystemClock.elapsedRealtime()-start).append("\n");
                File dir=new File(a.getExternalCacheDir(),iso>0?"matched":"neutral");
                check(dir.mkdirs() || dir.isDirectory(),"no cache");
                CaptureRequest shot=request(camera,reader.getSurface(),CameraDevice.TEMPLATE_STILL_CAPTURE);
                for(int i=1;i<=3;i++){
                    Thread.sleep(900);
                    for(int n=0;n<60 && !settled(latest.get());n++)Thread.sleep(50);
                    guard(a);
                    TotalCaptureResult before=latest.get();
                    check(settled(before),"AE or AWB did not converge");
                    CompletableFuture<TotalCaptureResult> result=new CompletableFuture<>();
                    CompletableFuture<Image> photo=new CompletableFuture<>();
                    reader.setOnImageAvailableListener(r->{
                        Image image=r.acquireNextImage();
                        if(image!=null && !photo.complete(image))image.close();
                    },handler);
                    long tap=SystemClock.elapsedRealtime();
                    long tapNs=SystemClock.elapsedRealtimeNanos();
                    session.capture(shot,new CameraCaptureSession.CaptureCallback(){
                        public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult r){result.complete(r);}
                        public void onCaptureFailed(CameraCaptureSession s,CaptureRequest q,CaptureFailure f){
                            photo.completeExceptionally(new IOException("JPEG request failed"));
                        }
                    },handler);
                    try(Image image=photo.get(8,TimeUnit.SECONDS)){
                        long delay=SystemClock.elapsedRealtime()-tap;
                        TotalCaptureResult r=result.get(3,TimeUnit.SECONDS);
                        check(Objects.equals(r.get(CaptureResult.SENSOR_TIMESTAMP),image.getTimestamp()),"JPEG/result mismatch");
                        if(iso>0)check(Objects.equals(r.get(CaptureResult.SENSOR_SENSITIVITY),iso)
                            && Math.abs(r.get(CaptureResult.SENSOR_EXPOSURE_TIME)-exposure)<=exposure/100,
                            "device changed requested exposure");
                        try(FileOutputStream out=new FileOutputStream(new File(dir,"frame"+i+".jpg"))){
                            if(yuv){
                                int w=image.getWidth(),h=image.getHeight();
                                byte[] n=new byte[w*h*3/2];
                                for(int plane=0;plane<3;plane++){
                                    Image.Plane p=image.getPlanes()[plane];
                                    studio.capture.NeutralTone.pack(n,w,h,plane,p.getBuffer(),p.getRowStride(),p.getPixelStride());
                                }
                                if(args.getString("variant","").equals("yuvTone"))studio.capture.NeutralTone.apply(n,w,h);
                                check(new android.graphics.YuvImage(n,ImageFormat.NV21,w,h,null)
                                    .compressToJpeg(new android.graphics.Rect(0,0,w,h),96,out),"compress failed");
                                log.append("YUV elapsedMs=").append(SystemClock.elapsedRealtime()-tap).append("\n");
                            }else{
                                ByteBuffer data=JpegPayload.primary(image.getPlanes()[0].getBuffer());
                                while(data.hasRemaining())out.getChannel().write(data);
                            }
                        }
                        if(i==1)log.append("CURVE ").append(String.valueOf(r.get(CaptureResult.TONEMAP_CURVE))).append("\n");
                        log.append("NEUTRAL ").append(new JSONObject().put("frame",i).put("camera",id)
                            .put("tone",r.get(CaptureResult.TONEMAP_MODE)).put("nr",r.get(CaptureResult.NOISE_REDUCTION_MODE))
                            .put("zsl",r.get(CaptureResult.CONTROL_ENABLE_ZSL))
                            .put("sensorDeltaMs",(image.getTimestamp()-tapNs)/1000000)
                            .put("previewISO",before.get(CaptureResult.SENSOR_SENSITIVITY))
                            .put("previewNs",before.get(CaptureResult.SENSOR_EXPOSURE_TIME))
                            .put("iso",r.get(CaptureResult.SENSOR_SENSITIVITY)).put("ns",r.get(CaptureResult.SENSOR_EXPOSURE_TIME))
                            .put("af",r.get(CaptureResult.CONTROL_AF_STATE)).put("jpegReadyMs",delay)
                            .put("batteryTenthsC",temperature(a))).append("\n");
                    }
                }
                session.close();session=null;
            }
            success=true;
        }catch(Exception e){log.append(android.util.Log.getStackTraceString(e));}
        finally{
            if(session!=null)session.close();
            if(camera!=null)camera.close();
            thread.quitSafely();
            if(a!=null)runOnMainSync(a::finish);
            Bundle out=new Bundle();
            out.putString("stream",log+(success?"COMPLETE\n":"STOP\n"));
            finish(success?RESULT_OK_CODE:0,out);
        }
    }
    private static final int RESULT_OK_CODE=Activity.RESULT_OK;
}
