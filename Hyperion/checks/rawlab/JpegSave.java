package com.s24film.camera;

import android.hardware.camera2.CaptureResult;
import android.util.Log;
import java.io.ByteArrayOutputStream;

public final class JpegSave {
    public static byte[] pack(ByteArrayOutputStream stream,CaptureResult r,String stamp,int ei){
        JpegBlocks jpeg=(JpegBlocks)stream;
        long encoded=System.nanoTime();
        int size=jpeg.size();
        byte[] result=jpeg.finish(input->DngSaver.injectExifInMemory(input,r,stamp,ei));
        long done=System.nanoTime();
        Log.i("LabJpeg","original="+jpeg.original+" input="+size+" output="+result.length+
              " encodeUs="+(encoded-jpeg.start)/1000+" packUs="+(done-encoded)/1000);
        return result;
    }
}
