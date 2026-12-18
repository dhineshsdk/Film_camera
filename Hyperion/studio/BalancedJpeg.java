package studio;

import android.content.ContentResolver;
import android.graphics.*;
import android.hardware.camera2.*;
import android.media.ExifInterface;
import android.media.Image;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import studio.capture.NeutralTone;
import studio.capture.StillFusion;
import java.util.concurrent.*;

final class BalancedJpeg {
    // Owned by one activity's serial save worker. Each pack task owns its slot.
    private final byte[][] scratch=new byte[3][];
    private byte[] pack(Image image,int slot){
        int w=image.getWidth(), h=image.getHeight();
        int size=w*h*3/2;
        if(scratch[slot]==null || scratch[slot].length!=size)scratch[slot]=new byte[size];
        byte[] nv=scratch[slot];
        for(int i=0;i<3;i++){
            Image.Plane p=image.getPlanes()[i];
            NeutralTone.pack(nv,w,h,i,p.getBuffer(),p.getRowStride(),p.getPixelStride());
        }
        return nv;
    }
    int write(ContentResolver resolver, Uri uri, Image image, TotalCaptureResult result, int angle,
                      BlockingQueue<Image> extras,CompletableFuture<TotalCaptureResult> shortResult,boolean backlight) throws IOException,InterruptedException {
        int w=image.getWidth(),h=image.getHeight();
        long start=android.os.SystemClock.elapsedRealtime();
        byte[] nv=pack(image,0);
        byte[] spare=null;
        boolean detail=false;
        int recovered=0;
        if(extras!=null){
            try(Image b=extras.poll(750,TimeUnit.MILLISECONDS);
                Image c=b==null?null:extras.poll(750,TimeUnit.MILLISECONDS)){
                if(c!=null && b.getTimestamp()>image.getTimestamp() && c.getTimestamp()>b.getTimestamp()
                        && c.getTimestamp()-image.getTimestamp()<500000000L){
                    byte[] ref=nv;
                    var second=CompletableFuture.supplyAsync(()->pack(b,1));
                    byte[] last;
                    try{last=pack(c,2);}finally{second.join();}
                    spare=second.join();
                    int[] s=StillFusion.shift(ref,spare,w,h),t=StillFusion.shift(ref,last,w,h);
                    int stable=StillFusion.merge(ref,spare,last,w,h,s,t);
                    detail=stable>=50;
                    android.util.Log.i("StudioNeutral","shift="+Arrays.toString(s)+Arrays.toString(t)+" stablePct="+stable+" spanMs="+(c.getTimestamp()-image.getTimestamp())/1000000);
                }else android.util.Log.w("StudioNeutral","Burst unavailable, using reference");
            }
        }
        if(shortResult!=null && spare!=null){
            try(Image dark=extras.poll(650,TimeUnit.MILLISECONDS)){
                TotalCaptureResult meta=dark==null?null:shortResult.get(500,TimeUnit.MILLISECONDS);
                if(meta!=null && Objects.equals(meta.get(CaptureResult.SENSOR_TIMESTAMP),dark.getTimestamp())
                        && dark.getTimestamp()>image.getTimestamp() && dark.getTimestamp()-image.getTimestamp()<500000000L){
                    double base=exposure(result),low=exposure(meta);
                    if(detail && low>0 && base>=low*1.5 && base<=low*10){
                        // The previous merge is finished. Reuse the last plane allocation.
                        recovered=studio.capture.HighlightFusion.recover(nv,pack(dark,2),spare,w,h);
                    }
                    android.util.Log.i("StudioNeutral","HDR baseNs="+result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                            +" shortNs="+meta.get(CaptureResult.SENSOR_EXPOSURE_TIME)+" ratio="+base/low+" pixels="+recovered);
                }
            }catch(ExecutionException | TimeoutException e){
                android.util.Log.w("StudioNeutral","No short exposure metadata",e);
            }
        }
        if(backlight)studio.capture.HighlightFusion.liftShadows(nv,w*h);
        long merged=android.os.SystemClock.elapsedRealtime();
        NeutralTone.adaptive(nv,spare,w,h,detail,
                Objects.requireNonNullElse(result.get(CaptureResult.SENSOR_SENSITIVITY),400),
                Objects.requireNonNullElse(result.get(CaptureResult.SENSOR_EXPOSURE_TIME),30000000L));
        if(spare!=null)nv=spare;
        long rendered=android.os.SystemClock.elapsedRealtime();
        try(OutputStream out=Objects.requireNonNull(resolver.openOutputStream(uri,"w"))){
            if(!new YuvImage(nv,ImageFormat.NV21,w,h,null).compressToJpeg(new Rect(0,0,w,h),96,out))
                throw new IOException("JPEG encoding failed");
        }
        long encoded=android.os.SystemClock.elapsedRealtime();
        try(ParcelFileDescriptor fd=Objects.requireNonNull(resolver.openFileDescriptor(uri,"rw"))){
            ExifInterface ex=new ExifInterface(fd.getFileDescriptor());
            ex.setAttribute(ExifInterface.TAG_ORIENTATION,switch(angle){case 90->"6";case 180->"3";case 270->"8";default->"1";});
            ex.setAttribute(ExifInterface.TAG_MAKE,Build.MANUFACTURER);
            ex.setAttribute(ExifInterface.TAG_MODEL,Build.MODEL);
            ex.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL,new SimpleDateFormat("yyyy:MM:dd HH:mm:ss",Locale.US).format(new Date()));
            Integer iso=result.get(CaptureResult.SENSOR_SENSITIVITY);
            Long ns=result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            Float focal=result.get(CaptureResult.LENS_FOCAL_LENGTH), aperture=result.get(CaptureResult.LENS_APERTURE);
            if(iso!=null)ex.setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS,iso.toString());
            if(ns!=null)ex.setAttribute(ExifInterface.TAG_EXPOSURE_TIME,String.format(Locale.US,"%.9f",ns/1e9));
            if(focal!=null)ex.setAttribute(ExifInterface.TAG_FOCAL_LENGTH,Math.round(focal*1000)+"/1000");
            if(aperture!=null)ex.setAttribute(ExifInterface.TAG_F_NUMBER,aperture.toString());
            ex.saveAttributes();
        }
        android.util.Log.i("StudioNeutral","mergeMs="+(merged-start)+" toneMs="+(rendered-merged)+
                " encodeMs="+(encoded-rendered)+" exifMs="+(android.os.SystemClock.elapsedRealtime()-encoded));
        return recovered;
    }
    private static double exposure(TotalCaptureResult r){
        Integer iso=r.get(CaptureResult.SENSOR_SENSITIVITY);
        Long ns=r.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        return iso==null || ns==null?0:(double)iso*ns;
    }
}
