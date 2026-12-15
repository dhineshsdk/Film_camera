package studio.checks;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import java.lang.reflect.*;
import java.io.*;
import java.util.*;
public class Sweep extends Instrumentation {
 Bundle args;
 Activity a;
 Method pick,active,tag;
 Object listener;
 Field counter,engine;
 View shutter;
 int roll;
 volatile String fault="",fileTag="";
 public void onCreate(Bundle b){args=b;start();}
 void report(String s){Bundle b=new Bundle();b.putString("stream",s+"\n");sendStatus(1,b);}
 void main(Runnable r) throws Exception{
   runOnMainSync(()->{try{
    if(a.isFinishing()||a.isDestroyed()||!a.hasWindowFocus())throw new IllegalStateException("finder inactive");
    r.run();
   }catch(Throwable t){fault=t.toString();}});
   if(!fault.isEmpty())throw new Exception(fault);
 }
 int temp(){return a.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED)).getIntExtra("temperature",999);}
 public void onStart(){
  Bundle out=new Bundle();
  try{
   String pkg="com.s24film.studio";
   if(args.containsKey("editorSample")){
     String path=args.getString("editorSample");
     if(!path.matches("/sdcard/DCIM/Magix/IMG_[a-zA-Z0-9_-]+[.]jpg")) throw new Exception("test JPEG required");
     a=startActivitySync(new Intent().setClassName(pkg,"com.s24film.camera.EditorActivity")
         .putExtra("path",path).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
     Field preview=a.getClass().getDeclaredField("latestGraded");preview.setAccessible(true);
     Thread.sleep(3500);
     android.graphics.Bitmap bmp=(android.graphics.Bitmap)preview.get(a);
     if(bmp==null)throw new Exception("No preview");
     out.putString("stream","PREVIEW "+bmp.getWidth()+" x "+bmp.getHeight()+"\n");
     finish(-1,out);return;
   }
   a=startActivitySync(new Intent().setClassName(pkg,"com.s24film.camera.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
   Thread.sleep(2600);
   Class<?> c=a.getClass();
   Class<?> l=Class.forName(c.getName()+"$LookPicked");
   Constructor<?> ctor=l.getDeclaredConstructor(c);ctor.setAccessible(true);listener=ctor.newInstance(a);
   pick=l.getDeclaredMethod("onLookPicked",int.class);pick.setAccessible(true);
   active=Class.forName("com.s24film.camera.VulkanRenderer").getDeclaredMethod("nativeGetActiveLookIndex");active.setAccessible(true);
   tag=c.getDeclaredMethod("activeFileTag");tag.setAccessible(true);
   counter=c.getDeclaredField("rollFrameCounter");counter.setAccessible(true);
   engine=c.getDeclaredField("cameraEngine");engine.setAccessible(true);
   shutter=a.findViewById(a.getResources().getIdentifier("btn_shutter","id","com.s24film.camera"));
   PowerManager power=a.getSystemService(PowerManager.class);
   String[] ids=args.getString("ids","").split(",");
   for(String str:ids){
    int i=Integer.parseInt(str);
    if(i<0||i>=243)throw new Exception("invalid index");
    int t=temp();
    if(t>=410||power.getCurrentThermalStatus()>=3) throw new Exception("cooldown at "+i+" temp "+t);
    main(()->{try{
     pick.invoke(listener,i);roll=counter.getInt(a);
     fileTag=(String)tag.invoke(a);
    }catch(Exception e){throw new RuntimeException(e);}});
    Thread.sleep(850);
    Object camera=engine.get(a);
    Field arrival=camera.getClass().getDeclaredField("lastRawArrivalNs");
    arrival.setAccessible(true);
    long seen=arrival.getLong(camera),deadline=SystemClock.elapsedRealtime()+10000;
    int frames=0;
    while(frames<3&&SystemClock.elapsedRealtime()<deadline){
        Thread.sleep(60);
        long stamp=arrival.getLong(camera);
        if(stamp>seen && System.nanoTime()-stamp<500000000L)frames++;
        seen=stamp;
    }
    if(frames<3)throw new Exception("no live RAW frames at "+i);
    main(()->{try{
     if(!shutter.isShown()||!shutter.isEnabled()||!active.invoke(null).equals(i))throw new Exception("state "+active.invoke(null)+" expected "+i);
     if(!shutter.performClick())throw new Exception("shutter");
    }catch(Exception e){throw new RuntimeException(e);}});
    long start=SystemClock.elapsedRealtime();
    int[] n={roll};
    while(n[0]==roll&&SystemClock.elapsedRealtime()-start<18000){
      Thread.sleep(100);
      main(()->{try{n[0]=counter.getInt(a);}catch(Exception e){throw new RuntimeException(e);}});
    }
    if(n[0]==roll)throw new Exception("timeout "+i);
    report("SHOT "+i+" "+fileTag+" "+(SystemClock.elapsedRealtime()-start)+" "+t);
   }
   out.putString("stream","COMPLETE\n");finish(-1,out);
  }catch(Throwable e){out.putString("stream","STOP "+android.util.Log.getStackTraceString(e));finish(0,out);}
 }
}
