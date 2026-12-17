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
    static byte[] pack(Image image){
        int w=image.getWidth(), h=image.getHeight();
        byte[] nv=new byte[w*h*3/2];
        for(int i=0;i<3;i++){
            Image.Plane p=image.getPlanes()[i];
            NeutralTone.pack(nv,w,h,i,p.getBuffer(),p.getRowStride(),p.getPixelStride());
        }
        return nv;
    }
    static void write(ContentResolver resolver, Uri uri, Image image, TotalCaptureResult result, int angle,
                      BlockingQueue<Image> extras) throws IOException,InterruptedException {
        int w=image.getWidth(),h=image.getHeight();
        byte[] nv=pack(image);
        boolean detail=false;
        if(extras!=null){
            try(Image b=extras.poll(750,TimeUnit.MILLISECONDS);
                Image c=b==null?null:extras.poll(750,TimeUnit.MILLISECONDS)){
                if(c!=null && b.getTimestamp()>image.getTimestamp() && c.getTimestamp()>b.getTimestamp()
                        && c.getTimestamp()-image.getTimestamp()<500000000L){
                    int stable=StillFusion.merge(nv,pack(b),pack(c),w,h);
                    detail=stable>=50;
                    android.util.Log.i("StudioNeutral","stablePct="+stable+" spanMs="+(c.getTimestamp()-image.getTimestamp())/1000000);
                }else android.util.Log.w("StudioNeutral","Burst unavailable, using reference");
            }
        }
        NeutralTone.apply(nv,w,h,detail);
        try(OutputStream out=Objects.requireNonNull(resolver.openOutputStream(uri,"w"))){
            if(!new YuvImage(nv,ImageFormat.NV21,w,h,null).compressToJpeg(new Rect(0,0,w,h),96,out))
                throw new IOException("JPEG encoding failed");
        }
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
    }
}
