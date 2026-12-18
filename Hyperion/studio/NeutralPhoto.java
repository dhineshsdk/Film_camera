package studio;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import studio.capture.JpegPayload;
import studio.capture.PhotoPolicy;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Independent Camera2 session. Returning to Film resumes the previous stock and settings. */
public final class NeutralPhoto extends Activity implements SurfaceHolder.Callback {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService disk=Executors.newSingleThreadExecutor();
    private SurfaceView view;
    private TextView info,message;
    private View ring,shutter;
    private CameraManager manager;
    private CameraCharacteristics chars;
    private CameraDevice device;
    private CameraCaptureSession session;
    private CaptureRequest.Builder preview;
    private ImageReader reader;
    private Size buffer,jpeg;
    private boolean balanced,fusion,hdr,manualSensor;
    private long previewNs;
    private int previewIso,backlightBias;
    private boolean sampling,backlit,tapActive;
    private long nextSample;
    private final int[] meterPixels=new int[96*72];
    private final Bitmap meter=Bitmap.createBitmap(96,72,Bitmap.Config.ARGB_8888);
    private void meterScene(long now){
        if(sampling || now<nextSample || thermal>=PowerManager.THERMAL_STATUS_MODERATE)return;
        int token=epoch,gen=focusGeneration;
        nextSample=now+1100;
        sampling=true;
        try{
            PixelCopy.request(view,meter,code->{
                sampling=false;
                if(code!=PixelCopy.SUCCESS || token!=epoch || gen!=focusGeneration || busy || tapActive)return;
                meter.getPixels(meterPixels,0,96,0,0,96,72);
                boolean active=PhotoPolicy.backlit(meterPixels,backlit);
                if(active!=backlit){
                    backlit=active;
                    previewLift.setBackgroundColor(active?0x13909090:((6*(scene+1))<<24)|0xb4b4b4);
                    Log.i("StudioNeutral","backlight="+active);
                }
            },main);
        }catch(IllegalArgumentException e){sampling=false;}
    }
    private int bias,normalBias,heat,thermal,scene=3,candidate=-1,streak;
    private long interaction;
    private boolean slowed;
    private Range<Integer> idleFps,normalFps,warmFps,appliedFps;
    private void refreshHeat(){
        thermal=getSystemService(PowerManager.class).getCurrentThermalStatus();
        Intent battery=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if(battery!=null)heat=battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,0);
    }
    private void cadence(boolean idle){
        if(idleFps==null || session==null || preview==null)return;
        Range<Integer> desired=idle?(warmFps!=null && !PhotoPolicy.reduce(thermal,heat)?warmFps:idleFps):normalFps;
        if(desired.equals(appliedFps))return;
        try{
            preview.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,desired);
            session.setRepeatingRequest(preview.build(),feedback,main);
            slowed=idle;appliedFps=desired;
            Log.i("StudioNeutral","idle="+idle+" fps="+desired+" temp="+heat+" status="+thermal);
        }catch(Exception e){
            preview.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,normalFps);
            idleFps=null;
            Log.w("StudioNeutral","Idle preview unavailable",e);
        }
    }
    @Override public void onUserInteraction(){
        super.onUserInteraction();
        interaction=SystemClock.elapsedRealtime();
        if(ready && slowed)cadence(false);
    }
    private final Runnable pace=new Runnable(){
        public void run(){
            if(!resumed || session==null)return;
            refreshHeat();
            if(ready && !busy && !seeking)cadence(SystemClock.elapsedRealtime()-interaction>=1000L*PhotoPolicy.idleSeconds(thermal,heat));
            main.postDelayed(this,2500);
        }
    };
    private TextView style;
    private View previewLift;
    private Shot pending;
    private final BalancedJpeg encoder=new BalancedJpeg();
    private static final class Shot {
        final long tap=SystemClock.elapsedRealtimeNanos();
        final CompletableFuture<TotalCaptureResult> result=new CompletableFuture<>();
        final java.util.concurrent.ArrayBlockingQueue<Image> extras=new java.util.concurrent.ArrayBlockingQueue<>(3);
        final CompletableFuture<TotalCaptureResult> shortResult=new CompletableFuture<>();
        boolean bracket,backlight;
        volatile int recovered;
        boolean burst;
        int received;
        final int angle;
        Shot(int angle){this.angle=angle;}
    }
    private String id;
    private OrientationEventListener orientation;
    private int rotation,phoneAngle,epoch,attempts;
    private boolean resumed,opening,ready,busy,saving,returnAfterSave;
    private long started,lastInfo;
    private int focusGeneration;
    private long focusStart;
    private boolean seeking,waiting;
    private final Runnable submitAfterFocus=this::submit;
    private final Runnable resetFocus=()->focus(null);
    private final Runnable timeout=()->{
        if(busy && !saving){returnAfterSave=false;close();status("Capture timed out · tap to retry");}
    };
    private final Runnable clearMessage=()->status("");
    private int dp(int n){return GlassTokens.dp(this,n);}
    private TextView label(String s,int size,int color){
        TextView t=new TextView(this);
        t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    private GradientDrawable round(int color,int border,int radius){
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(dp(radius));d.setColor(color);
        if(border!=0)d.setStroke(dp(2),border);
        return d;
    }
    private void status(String text){
        main.removeCallbacks(clearMessage);
        message.setText(text);
    }
    private void controls(){
        shutter.setEnabled(ready && !busy);
        shutter.setAlpha(ready && !busy?1f:.4f);
    }
    private static Size pick(Size[] sizes,long target){
        return Arrays.stream(sizes).filter(s->s.getWidth()*3==s.getHeight()*4)
            .min(Comparator.comparingLong(s->Math.abs((long)s.getWidth()*s.getHeight()-target)))
            .orElseThrow(()->new IllegalArgumentException("No 4:3 stream"));
    }
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(Color.BLACK);
        root.setOnApplyWindowInsetsListener((v,i)->{
            Insets in=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(in.left,in.top,in.right,in.bottom);return i;
        });
        FrameLayout top=new FrameLayout(this);
        TextView back=label("‹  Film",15,GlassTokens.ACCENT_WARM);
        back.setContentDescription("Return to film camera");
        back.setOnClickListener(v->{GlassHaptics.selectionTick(v);returnToFilm();});
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::returnToFilm);
        top.addView(back,new FrameLayout.LayoutParams(dp(82),dp(52),Gravity.START|Gravity.CENTER_VERTICAL));
        TextView title=label("NEUTRAL",13,Color.WHITE);
        title.setLetterSpacing(.14f);
        top.addView(title,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        TextView format=label("3:4   JPEG",11,GlassTokens.TEXT_SECONDARY);
        top.addView(format,new FrameLayout.LayoutParams(dp(90),-2,Gravity.END|Gravity.CENTER_VERTICAL));
        root.addView(top,new LinearLayout.LayoutParams(-1,dp(56)));
        info=label("Auto exposure  ·  Auto white balance",12,GlassTokens.TEXT_SECONDARY);
        root.addView(info,new LinearLayout.LayoutParams(-1,dp(30)));
        FrameLayout box=new FrameLayout(this);
        FrameLayout frame=new FrameLayout(this);
        view=new SurfaceView(this);
        frame.addView(view,new FrameLayout.LayoutParams(-1,-1));
        previewLift=new View(this);
        frame.addView(previewLift,new FrameLayout.LayoutParams(-1,-1));
        ring=new View(this);
        ring.setBackground(round(0,GlassTokens.ACCENT_WARM,32));
        ring.setVisibility(View.GONE);
        frame.addView(ring,new FrameLayout.LayoutParams(dp(52),dp(52)));
        box.addView(frame,new FrameLayout.LayoutParams(1,1,Gravity.CENTER));
        box.addOnLayoutChangeListener((v,l,t,r,bt,ol,ot,or,ob)->{
            int w=Math.min(r-l,(bt-t)*3/4);
            if(w>0 && frame.getLayoutParams().width!=w)
                frame.setLayoutParams(new FrameLayout.LayoutParams(w,w*4/3,Gravity.CENTER));
        });
        root.addView(box,new LinearLayout.LayoutParams(-1,0,1));
        message=label("",13,GlassTokens.ACCENT_WARM);
        message.setOnClickListener(v->{if(!ready && !opening && !busy){close();attempts=0;open();}});
        root.addView(message,new LinearLayout.LayoutParams(-1,dp(44)));
        shutter=new View(this);
        shutter.setBackground(round(GlassTokens.SHUTTER_CORE,0xffa0a0a0,42));
        shutter.setContentDescription("Take neutral photo");
        shutter.setOnClickListener(v->capture());
        controls();
        FrameLayout dock=new FrameLayout(this);
        dock.addView(shutter,new FrameLayout.LayoutParams(dp(74),dp(74),Gravity.CENTER));
        style=label("Standard",13,GlassTokens.TEXT_PRIMARY);
        style.setVisibility(View.GONE);
        style.setOnClickListener(v->{
            if(busy || opening || !ready)return;
            GlassHaptics.selectionTick(v);
            close();
            boolean next=balanced && !fusion;
            boolean nextHdr=fusion && !hdr && manualSensor;
            setStyle(!fusion);
            if(next)setFusion();
            if(nextHdr){setStyle(true);setFusion();setHdr();}
            attempts=0;
            open();
        });
        FrameLayout.LayoutParams chip=new FrameLayout.LayoutParams(dp(96),dp(48),Gravity.CENTER_VERTICAL|Gravity.START);
        chip.leftMargin=dp(12);
        dock.addView(style,chip);
        root.addView(dock,new LinearLayout.LayoutParams(-1,dp(74)));
        root.addView(label("1×   ·   Tap to focus",12,GlassTokens.TEXT_SECONDARY),
                new LinearLayout.LayoutParams(-1,dp(44)));
        setContentView(root);
        view.setOnTouchListener((v,e)->{
            if(e.getActionMasked()==MotionEvent.ACTION_UP && ready && !busy) {
                GlassHaptics.selectionTick(v);
                float x=e.getX(),y=e.getY();
                ring.setX(x-dp(26));ring.setY(y-dp(26));ring.setVisibility(View.VISIBLE);
                focus(new PointF(x/v.getWidth(),y/v.getHeight()));
            }
            return true;
        });
        orientation=new OrientationEventListener(this){
            public void onOrientationChanged(int angle){
                if(angle<0)return;
                int snapped=((angle+45)/90*90)%360;
                if(Math.abs((angle-snapped+540)%360-180)<35)phoneAngle=snapped;
            }
        };
        try {
            manager=getSystemService(CameraManager.class);
            for(String key:manager.getCameraIdList()){
                CameraCharacteristics c=manager.getCameraCharacteristics(key);
                if(!Objects.equals(c.get(CameraCharacteristics.LENS_FACING),CameraCharacteristics.LENS_FACING_BACK))continue;
                StreamConfigurationMap map=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                jpeg=pick(map.getOutputSizes(ImageFormat.JPEG),12000000);
                buffer=pick(map.getOutputSizes(SurfaceHolder.class),1200000);
                Rational step=c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
                Range<Integer> range=c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
                Size[] yuv=map.getOutputSizes(ImageFormat.YUV_420_888);
                if(step!=null && step.floatValue()>0 && range!=null && yuv!=null &&
                        Arrays.asList(yuv).contains(jpeg) && jpeg.getWidth()*(long)jpeg.getHeight()<=13000000L){
                    backlightBias=range.clamp(Math.round(-.45f/step.floatValue()));
                    normalBias=range.clamp(Math.round(-PhotoPolicy.reserve(3,400)/step.floatValue()));
                    bias=normalBias;
                    int[] caps=c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
                    manualSensor=caps!=null && Arrays.stream(caps).anyMatch(k->k==CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
                            && c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)!=null
                            && c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)!=null;
                    style.setVisibility(View.VISIBLE);
                    setStyle(getPreferences(MODE_PRIVATE).getBoolean("balanced",false));
                    if(balanced && getPreferences(MODE_PRIVATE).getBoolean("fusion",false))setFusion();
                    if(manualSensor && fusion && getPreferences(MODE_PRIVATE).getBoolean("hdr",false))setHdr();
                }
                rotation=c.get(CameraCharacteristics.SENSOR_ORIENTATION);
                chars=c;id=key;break;
            }
            if(id==null)throw new IllegalStateException("no rear camera");
            view.getHolder().addCallback(this);
            view.getHolder().setFixedSize(buffer.getWidth(),buffer.getHeight());
        }catch(Exception e){status("Rear camera unavailable · return to Film");}
    }
    private void setStyle(boolean value){
        balanced=value;fusion=hdr=false;scene=3;bias=normalBias;
        style.setText(value?"Balanced":"Standard");
        style.setTextColor(value?GlassTokens.ACCENT_WARM:GlassTokens.TEXT_PRIMARY);
        style.setBackground(round(0xff242424,0,24));
        style.setContentDescription(value?"Balanced tone. Switch to Fusion":"Standard tone. Switch to Balanced");
        previewLift.setBackgroundColor(value?0x19b4b4b4:0);
    }
    private void setFusion(){
        fusion=true;
        style.setText("Fusion");
        style.setContentDescription(manualSensor?"Fusion burst. Switch to HDR":"Fusion burst. Switch to Standard");
    }
    private void setHdr(){
        hdr=true;
        style.setText("HDR");
        style.setContentDescription("HDR. Switch to Standard");
    }
    private void returnToFilm(){
        if(!busy){finish();return;}
        returnAfterSave=true;
        status("Saving before returning to Film…");
    }
    @Override public void onBackPressed(){returnToFilm();}
    @Override protected void onResume(){super.onResume();resumed=true;orientation.enable();attempts=0;open();}
    @Override protected void onPause(){resumed=false;orientation.disable();close();super.onPause();}
    @Override protected void onDestroy(){disk.shutdown();super.onDestroy();}
    public void surfaceCreated(SurfaceHolder h){}
    public void surfaceChanged(SurfaceHolder h,int f,int w,int height){open();}
    public void surfaceDestroyed(SurfaceHolder h){close();}
    private void close(){
        epoch++;opening=false;ready=false;previewNs=0;previewIso=0;backlit=tapActive=false;nextSample=focusStart=0;bias=normalBias;
        main.removeCallbacks(pace);slowed=false;streak=0;
        seeking=waiting=false;
        main.removeCallbacks(submitAfterFocus);
        main.removeCallbacks(resetFocus);main.removeCallbacks(timeout);
        ring.setVisibility(View.GONE);
        if(!saving){busy=false;returnAfterSave=false;}
        if(session!=null)session.close();
        if(device!=null)device.close();
        if(reader!=null){
            ImageReader closing=reader;
            closing.setOnImageAvailableListener(null,null);
            if(saving)disk.execute(closing::close);
            else closing.close();
        }
        session=null;device=null;reader=null;preview=null;
        controls();
    }
    private void failed(int token,String reason){
        if(token!=epoch)return;
        close();
        if(balanced && resumed && !saving){
            setStyle(false);
            status("Balanced unavailable · reverting to Standard");
            main.postDelayed(this::open,350);
            return;
        }
        status(reason+" · tap to retry");
    }
    private void open(){
        if(!resumed || opening || device!=null || id==null)return;
        SurfaceHolder h=view.getHolder();
        Rect area=h.getSurfaceFrame();
        if(!h.getSurface().isValid() || area.width()!=buffer.getWidth() || area.height()!=buffer.getHeight())return;
        if(checkSelfPermission("android.permission.CAMERA")!=0){status("Camera permission required");return;}
        int token=++epoch;
        status("Starting camera…");opening=true;
        main.postDelayed(()->{if(token==epoch && !ready)failed(token,"Camera timeout");},6500);
        try{
            manager.openCamera(id,new CameraDevice.StateCallback(){
                public void onOpened(CameraDevice d){
                    if(token!=epoch){d.close();return;}
                    device=d;
                    configure(token,h.getSurface());
                }
                public void onDisconnected(CameraDevice d){d.close();failed(token,"Camera disconnected");}
                public void onError(CameraDevice d,int error){
                    d.close();
                    if(token!=epoch)return;
                    if(error==ERROR_CAMERA_IN_USE && attempts++<2){
                        close();main.postDelayed(NeutralPhoto.this::open,350);
                    }else failed(token,"Camera unavailable");
                }
            },main);
        }catch(Exception e){failed(token,"Cannot open camera");}
    }
    private void configure(int token,Surface surface){
        try{
            reader=ImageReader.newInstance(jpeg.getWidth(),jpeg.getHeight(),
                balanced?ImageFormat.YUV_420_888:ImageFormat.JPEG,hdr?4:fusion?3:2);
            reader.setOnImageAvailableListener(src->{
                if(token!=epoch || src!=reader)return;
                Image image=src.acquireNextImage();
                if(image==null)return;
                if(!busy){image.close();return;}
                if(saving){
                    if(!pending.burst || pending.received>=(pending.bracket?4:3) || !pending.extras.offer(image))image.close();
                    else pending.received++;
                    return;
                }
                pending.received=1;
                saving=true;
                main.removeCallbacks(timeout);
                Shot shot=pending;
                disk.execute(()->save(image,shot));
            },main);
            device.createCaptureSession(Arrays.asList(surface,reader.getSurface()),new CameraCaptureSession.StateCallback(){
                public void onConfigured(CameraCaptureSession s){
                    if(token!=epoch){s.close();return;}
                    session=s;
                    try{
                        preview=device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        preview.addTarget(surface);
                        auto(preview);
                        normalFps=preview.get(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE);
                        Range<Integer>[] ranges=chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                        idleFps=warmFps=null;appliedFps=normalFps;
                        if(ranges!=null && normalFps!=null)for(Range<Integer> r:ranges){
                            if(r.getUpper()<=24 && r.getUpper()>=20 && normalFps.getUpper()>r.getUpper()
                                    && (warmFps==null || r.getUpper()>warmFps.getUpper()))warmFps=r;
                            if(r.getUpper()>=12 && r.getUpper()<=20 && r.getUpper()<normalFps.getUpper()
                                    && (idleFps==null || r.getUpper()<idleFps.getUpper()))idleFps=r;
                        }
                        Log.i("StudioNeutral","supported="+Arrays.toString(ranges)+" preview="+normalFps);
                        interaction=SystemClock.elapsedRealtime();
                        main.post(pace);
                        session.setRepeatingRequest(preview.build(),feedback,main);
                    }catch(Exception e){failed(token,"Preview unavailable");}
                }
                public void onConfigureFailed(CameraCaptureSession s){s.close();failed(token,"Preview unavailable");}
            },main);
        }catch(Exception e){failed(token,"Stream unavailable");}
    }
    private void auto(CaptureRequest.Builder b){
        b.set(CaptureRequest.CONTROL_MODE,CaptureRequest.CONTROL_MODE_AUTO);
        b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
        b.set(CaptureRequest.CONTROL_AWB_MODE,CaptureRequest.CONTROL_AWB_MODE_AUTO);
        b.set(CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_OFF);
        b.set(CaptureRequest.CONTROL_EFFECT_MODE,CaptureRequest.CONTROL_EFFECT_MODE_OFF);
        if(balanced)b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,bias);
    }
    private final CameraCaptureSession.CaptureCallback feedback=new CameraCaptureSession.CaptureCallback(){
        public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult result){
            if(s!=session)return;
            Integer iso=result.get(CaptureResult.SENSOR_SENSITIVITY);
            Long ns=result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            if(ns!=null && iso!=null){previewNs=ns;previewIso=iso;}
            if(!ready){
                Integer ae=result.get(CaptureResult.CONTROL_AE_STATE);
                if(Objects.equals(ae,CaptureResult.CONTROL_AE_STATE_SEARCHING))return;
                ready=true;opening=false;attempts=0;controls();status("");
                getPreferences(MODE_PRIVATE).edit().putBoolean("balanced",balanced).putBoolean("fusion",fusion).putBoolean("hdr",hdr).apply();
            }
            long now=SystemClock.elapsedRealtime();
            if(now-lastInfo>300 && iso!=null && ns!=null && ns>0){
                lastInfo=now;
                if(balanced && !busy && !tapActive && !slowed && now-focusStart>700){
                    int light=PhotoPolicy.light(iso,ns);
                    if(light<=1)meterScene(now);
                    else backlit=false;
                    int desired=backlit?backlightBias:PhotoPolicy.reserve(light,iso)>0?normalBias:0;
                    if(light!=candidate){candidate=light;streak=0;}
                    if(++streak>=3){
                        if(scene!=light || (light>1 && bias==backlightBias)){
                            scene=light;
                            previewLift.setBackgroundColor(backlit?0x13909090:((6*(scene+1))<<24)|0xb4b4b4);
                        }
                        if(desired!=bias && (desired==0 || iso<1450) && (desired!=0 || iso>=1600 || iso*(ns*1e-9)<3.1)){
                            int previous=bias;
                            bias=desired;Log.i("StudioNeutral","biasSteps="+bias+" backlit="+backlit);
                            try{
                                auto(preview);
                                session.setRepeatingRequest(preview.build(),feedback,main);
                            }catch(Exception e){bias=previous;auto(preview);}
                        }
                    }
                }
                info.setText("1/"+Math.round(1e9/ns)+" s     ISO "+iso+"     AWB");
            }
            Integer af=result.get(CaptureResult.CONTROL_AF_STATE);
            if(seeking && Objects.equals(q.getTag(),focusGeneration) && af!=null &&
                    (af==CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                     af==CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED)){
                seeking=false;
                boolean locked=af==CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED;
                ring.setBackground(round(0,locked?GlassTokens.ACCENT_FOCUS:GlassTokens.ACCENT_RECORD,32));
                Log.i("StudioNeutral","focusLocked="+locked+" focusMs="+(now-focusStart));
                if(waiting)submit();
            }
        }
    };
    private void focus(PointF tap){
        main.removeCallbacks(resetFocus);
        if(!ready || session==null)return;
        if(busy){main.postDelayed(resetFocus,300);return;}
        seeking=false;
        preview.setTag(++focusGeneration);
        focusStart=SystemClock.elapsedRealtime();
        try{
            preview.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_CANCEL);
            session.capture(preview.build(),null,main);
            preview.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            if(tap==null){
                // Removing a key may leave the last spot region in the camera HAL.
                // A zero-weight region explicitly requests default scene metering.
                Rect area=chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                MeteringRectangle[] reset={new MeteringRectangle(area,0)};
                if(chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)>0)preview.set(CaptureRequest.CONTROL_AF_REGIONS,reset);
                if(chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)>0)preview.set(CaptureRequest.CONTROL_AE_REGIONS,reset);
                preview.set(CaptureRequest.CONTROL_AE_LOCK,false);
                tapActive=false;
                Log.i("StudioNeutral","restoring auto meter");
                preview.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                ring.setVisibility(View.GONE);
            }else{
                ring.setBackground(round(0,GlassTokens.ACCENT_WARM,32));
                Rect sensor=chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                float x=rotation==270?1-tap.y:tap.y, y=rotation==270?tap.x:1-tap.x;
                int size=Math.min(sensor.width(),sensor.height())/7;
                int l=Math.max(0,Math.min(sensor.width()-size,(int)(x*sensor.width())-size/2));
                int t=Math.max(0,Math.min(sensor.height()-size,(int)(y*sensor.height())-size/2));
                MeteringRectangle[] regions={new MeteringRectangle(sensor.left+l,sensor.top+t,size,size,900)};
                if(chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)>0)preview.set(CaptureRequest.CONTROL_AE_REGIONS,regions);
                if(chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)>0){
                    seeking=true;
                    preview.set(CaptureRequest.CONTROL_AF_REGIONS,regions);
                    preview.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_AUTO);
                    preview.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_START);
                    session.capture(preview.build(),null,main);
                    preview.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
                }
                tapActive=true;main.postDelayed(resetFocus,3500);
            }
            session.setRepeatingRequest(preview.build(),feedback,main);
        }catch(Exception e){seeking=false;ring.setVisibility(View.GONE);status("Focus unavailable");}
    }
    @Override public boolean onKeyDown(int key,KeyEvent e){
        if(key==KeyEvent.KEYCODE_VOLUME_DOWN || key==KeyEvent.KEYCODE_VOLUME_UP){
            if(e.getRepeatCount()==0)capture();
            return true;
        }
        return super.onKeyDown(key,e);
    }
    private void capture(){
        if(!ready || busy || session==null)return;
        interaction=SystemClock.elapsedRealtime();cadence(false);
        pending=new Shot((rotation+phoneAngle)%360);
        busy=true;controls();GlassHaptics.shutterClick(shutter);
        started=SystemClock.elapsedRealtime();
        status("Capturing…");main.postDelayed(timeout,8000);
        long remaining=focusStart+350-started;
        if(seeking && remaining>0){
            waiting=true;
            main.postDelayed(submitAfterFocus,remaining);
        }else submit();
    }
    private void submit(){
        main.removeCallbacks(submitAfterFocus);
        waiting=false;
        if(!busy || session==null)return;
        Shot shot=pending;
        try{
            CaptureRequest.Builder still=device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            auto(still);
            still.addTarget(reader.getSurface());
            if(!balanced)still.set(CaptureRequest.JPEG_ORIENTATION,shot.angle);
            still.set(CaptureRequest.CONTROL_AF_MODE,preview.get(CaptureRequest.CONTROL_AF_MODE));
            still.set(CaptureRequest.CONTROL_AF_REGIONS,preview.get(CaptureRequest.CONTROL_AF_REGIONS));
            still.set(CaptureRequest.CONTROL_AE_REGIONS,preview.get(CaptureRequest.CONTROL_AE_REGIONS));
            shot.burst=fusion && Runtime.getRuntime().maxMemory()>=192L*1024*1024 &&
                !PhotoPolicy.reduce(getSystemService(PowerManager.class).getCurrentThermalStatus(),heat);
            shot.backlight=balanced && backlit && !tapActive;
            if(fusion && !shot.burst)status("Using one frame");
            CameraCaptureSession.CaptureCallback cb=new CameraCaptureSession.CaptureCallback(){
                public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult r){
                    if(q.getTag()==shot){shot.shortResult.complete(r);return;}
                    if(!shot.result.complete(r))return;
                    Long stamp=r.get(CaptureResult.SENSOR_TIMESTAMP);
                    if(stamp!=null && Objects.equals(chars.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE),
                            CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME))
                        Log.i("StudioNeutral","tapToSensorMs="+(stamp-shot.tap)/1000000+
                            " af="+r.get(CaptureResult.CONTROL_AF_STATE)+" balanced="+balanced);
                }
                public void onCaptureFailed(CameraCaptureSession s,CaptureRequest q,CaptureFailure f){
                    if(q.getTag()==shot){shot.shortResult.complete(null);return;}
                    if(!shot.result.completeExceptionally(new IOException("Capture failed")))return;
                    if(s==session && shot==pending && !saving)complete(false);
                }
            };
            CaptureRequest request=still.build();
            if(shot.burst){
                List<CaptureRequest> requests=new ArrayList<>(Collections.nCopies(3,request));
                if(hdr && previewNs>0 && previewIso>0){
                    long shorter=chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE).clamp(previewNs/(backlit?5:4));
                    if(shorter<=previewNs/2){
                        still.setTag(shot);
                        still.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_OFF);
                        still.set(CaptureRequest.SENSOR_EXPOSURE_TIME,shorter);
                        still.set(CaptureRequest.SENSOR_SENSITIVITY,chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE).clamp(previewIso));
                        requests.add(still.build());
                        shot.bracket=true;
                    }
                }
                session.captureBurst(requests,cb,main);
            }
            else session.capture(request,cb,main);
        }catch(Exception e){complete(false);}
    }
    private void save(Image image,Shot shot){
        Uri uri=null;
        ContentResolver resolver=getContentResolver();
        boolean ok=false;
        try(image){
            boolean tone=image.getFormat()==ImageFormat.YUV_420_888;
            ContentValues values=new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME,"IMG_"+System.currentTimeMillis()+
                    (shot.bracket?"_hdr.jpg":shot.burst?"_fusion.jpg":tone?"_balanced.jpg":"_neutral.jpg"));
            values.put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg");
            values.put(MediaStore.Images.Media.RELATIVE_PATH,"DCIM/Magix");
            values.put(MediaStore.Images.Media.IS_PENDING,1);
            uri=Objects.requireNonNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values));
            if(tone){
                TotalCaptureResult r=shot.result.get(2,TimeUnit.SECONDS);
                if(!Objects.equals(r.get(CaptureResult.SENSOR_TIMESTAMP),image.getTimestamp()))
                    throw new IOException("Image timestamp mismatch");
                shot.recovered=encoder.write(resolver,uri,image,r,shot.angle,shot.burst?shot.extras:null,
                        shot.bracket?shot.shortResult:null,shot.backlight);
            }else try(ParcelFileDescriptor fd=Objects.requireNonNull(resolver.openFileDescriptor(uri,"w"));
                     FileOutputStream out=new FileOutputStream(fd.getFileDescriptor())){
                ByteBuffer jpegData=JpegPayload.primary(image.getPlanes()[0].getBuffer());
                java.nio.channels.WritableByteChannel channel=out.getChannel();
                while(jpegData.hasRemaining())channel.write(jpegData);
            }
            values.clear();values.put(MediaStore.Images.Media.IS_PENDING,0);
            if(resolver.update(uri,values,null,null)!=1)throw new IOException("Could not publish");
            ok=true;
        }catch(Exception e){
            Log.w("StudioNeutral","Save failed",e);
            if(uri!=null)try{resolver.delete(uri,null,null);}catch(RuntimeException ignored){}
        }
        boolean success=ok;
        main.post(()->complete(success));
    }
    private void complete(boolean ok){
        main.removeCallbacks(timeout);
        String saved=hdr && pending!=null && pending.recovered==0?"Saved base photo":"Saved to Magix";
        if(pending!=null){
            Image extra;
            while((extra=pending.extras.poll())!=null)extra.close();
            pending=null;
        }
        saving=false;busy=false;
        if(isDestroyed())return;
        controls();
        Log.i("StudioNeutral","published="+ok+" elapsedMs="+(SystemClock.elapsedRealtime()-started));
        if(returnAfterSave && ok){finish();return;}
        returnAfterSave=false;
        status(ok?saved:"Photo could not be saved");
        main.postDelayed(clearMessage,1900);
    }
}
