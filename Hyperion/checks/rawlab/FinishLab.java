package studio;

import java.nio.ByteBuffer;

/** One small scratch buffer per worker. No pinned frame or per-pixel Java calls. */
public final class FinishLab {
    public static volatile boolean control;
    public static volatile String path="unchanged";
    private static final ThreadLocal<ByteBuffer> buffers=new ThreadLocal<>();
    private static volatile long lastSave, busyUntil;
    private static final boolean loaded=load();
    private static boolean load(){
        try{System.loadLibrary("finishlab");return true;}
        catch(LinkageError e){return false;}
    }
    static synchronized void saving(long now){
        if(lastSave!=0 && now-lastSave<4000000000L)busyUntil=now+3200000000L;
        lastSave=now;
    }
    public static boolean busy(long now){
        return !control && (now-lastSave<900000000L && lastSave!=0 ||
                busyUntil!=0 && now-busyUntil<0);
    }
    static boolean apply(byte[] p,int w,int h,int[] lut,int level,int noise,TemporalColor history){
        path=control?"original":"fallback";
        if(control || !loaded)return false;
        int size=24*w;
        ByteBuffer buf=buffers.get();
        if(buf==null || buf.capacity()<size){
            try{buf=ByteBuffer.allocateDirect(size);buffers.set(buf);}
            catch(OutOfMemoryError e){return false;}
        }
        int used;
        try{used=process(p,w,h,lut,level,noise,history,buf);}
        catch(UnsatisfiedLinkError e){return false;}
        if(used<0)return false;
        path="native";
        if(history!=null)history.used=used;
        return true;
    }
    private static native int process(byte[] p,int w,int h,int[] lut,int level,int noise,
                                      TemporalColor history,ByteBuffer scratch);
}
