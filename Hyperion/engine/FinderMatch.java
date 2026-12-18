package studio;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.SurfaceView;
import java.lang.reflect.Field;
import java.util.ArrayDeque;

/** The camera SurfaceView sits under the controls. A small neutral veil approximates the
 * JPEG toe in preview. PixelCopy reads only the source surface, excluding controls and veil. */
final class FinderMatch implements Runnable {
    private final Activity a;
    private final SurfaceView surface;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ColorDrawable veil=new ColorDrawable(0x00ffffff);
    private final ArrayDeque<TemporalColor> history=new ArrayDeque<>(4);
    private boolean running,copying;
    private int generation;
    private Bitmap small;
    private int toneStock=Integer.MIN_VALUE;
    private boolean portraTone;
    private static Object read(Object o,String name)throws ReflectiveOperationException{
        Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);
    }
    FinderMatch(Activity a)throws ReflectiveOperationException{
        this.a=a;
        surface=(SurfaceView)read(a,"surfaceView");
        if(surface==null)throw new IllegalStateException("missing preview");
    }
    void resume(){
        if(running)return;
        running=true;
        surface.getOverlay().add(veil);
        main.post(this);
    }
    private synchronized void clear(){generation++;history.clear();}
    void pause(){
        running=false;
        main.removeCallbacks(this);
        surface.getOverlay().remove(veil);
        clear();
    }
    private int selectedStock() throws ReflectiveOperationException {
        int picked=(int)read(a,"pickedLookIndex");
        return picked>=0?picked:-1-(int)read(a,"activeStockIndex");
    }
    synchronized TemporalColor take(long press){
        try{
            Object c=read(a,"cameraEngine");
            Object session=read(c,"captureSession");
            while(!history.isEmpty()){
                TemporalColor f=history.removeLast();
                long age=press-f.stamp;
                if(age>=40000000 && age<480000000 && f.session==session && session!=null
                        && f.stock==selectedStock() && f.lens==(int)read(a,"activeLensIndex")
                        && f.zoom==(float)read(a,"userSensorZoom"))return f;
            }
        }catch(ReflectiveOperationException | RuntimeException ignored){}
        return null;
    }
    public void run(){
        if(!running)return;
        int level=0;
        boolean protectedPortra=false;
        try{
            Object c=read(a,"cameraEngine");
            if(c!=null && surface.isShown() && surface.getHolder().getSurface().isValid()
                    && StillWorker.automaticPhoto(a) && !(boolean)read(c,"stackActive")){
                int iso=(int)read(c,"resultIso");
                level=ShadowFinish.strength(iso,(long)read(c,"resultExposureNs"));
                int stock=selectedStock();
                protectedPortra=stock==PortraDaylight.STOCK && ExposureRecovery.protectedFor(read(c,"captureSession"));
                if(level>0 && stock!=toneStock){
                    java.lang.reflect.Method tag=a.getClass().getDeclaredMethod("activeFileTag");
                    tag.setAccessible(true);
                    portraTone=ShadowFinish.PORTRA_TAG.equals(tag.invoke(a));
                    toneStock=stock;
                }
                com.s24film.camera.MagixThermalGovernor g=(com.s24film.camera.MagixThermalGovernor)read(a,"thermalGovernor");
                if(level>0 && iso>=320 && g!=null && g.getStage()<2 && !g.isEcoIdle()
                        && g.getMode()!=2 && !(boolean)read(a,"captureInFlight")
                        && surface.getHeight()>=surface.getWidth()){
                    if(!copying)sample(read(c,"captureSession"));
                }else if(g==null || g.getStage()>=2 || g.isEcoIdle() || iso<320)clear();
            }
        }catch(ReflectiveOperationException | RuntimeException ignored){clear();}
        if(level==0)clear();
        veil.setBounds(imageArea(surface.getWidth(),surface.getHeight()));
        // Approximate the toe and shoulder together, without a per-frame GPU readback.
        int color=protectedPortra?0x33959595:portraTone?ShadowFinish.portraOverlay(level):(level*9<<24)|0x919191;
        if(veil.getColor()!=color)veil.setColor(color);
        main.postDelayed(this,level==0?500:300);
    }
    // The renderer centers the 3:4 finder in a full-height SurfaceView. Its
    // Vulkan buffer can be smaller than the view, so crop in buffer coordinates.
    private static Rect imageArea(int width,int height){
        int w=Math.min(width,height*3/4),h=Math.min(height,width*4/3);
        int left=(width-w)/2,top=(height-h)/2;
        return new Rect(left,top,left+w,top+h);
    }
    private void sample(Object session)throws ReflectiveOperationException{
        int stock=selectedStock(),lens=(int)read(a,"activeLensIndex"),gen=generation;
        float zoom=(float)read(a,"userSensorZoom");
        int w=TemporalColor.W,h=TemporalColor.H;
        if(small==null)small=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Rect buffer=surface.getHolder().getSurfaceFrame();
        Rect source=imageArea(buffer.width(),buffer.height());
        PixelCopy.request(surface.getHolder().getSurface(),source,small,status->{
            copying=false;
            if(status!=PixelCopy.SUCCESS || !running || gen!=generation)return;
            int[] data=new int[w*h];
            small.getPixels(data,0,w,0,0,w,h);
            synchronized(this){
                if(history.size()==4)history.removeFirst();
                history.addLast(new TemporalColor(data,System.nanoTime(),session,stock,lens,zoom));
            }
        },main);
        copying=true;
    }
}
