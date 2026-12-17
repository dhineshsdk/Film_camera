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

final class BalancedJpeg {
    static void write(ContentResolver resolver, Uri uri, Image image, TotalCaptureResult result, int angle) throws IOException {
        int w=image.getWidth(), h=image.getHeight();
        byte[] nv=new byte[w*h*3/2];
        for(int i=0;i<3;i++){
            Image.Plane p=image.getPlanes()[i];
            NeutralTone.pack(nv,w,h,i,p.getBuffer(),p.getRowStride(),p.getPixelStride());
        }
        NeutralTone.apply(nv,w,h);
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
