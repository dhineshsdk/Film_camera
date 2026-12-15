package studio.checks;
import android.app.Instrumentation;
import android.os.Bundle;
import android.graphics.Bitmap;
import java.lang.reflect.*;
import java.util.*;
import android.content.res.AssetManager;

// Synthetic patches pass through the installed Android editor. No media is saved.
public final class Chart extends Instrumentation {
  public void onCreate(Bundle args){start();}
  void emit(String s){Bundle b=new Bundle();b.putString("stream",s+"\n");sendStatus(1,b);}
  public void onStart(){
    Bundle result=new Bundle();
    try{
      Class<?> renderer=Class.forName("com.s24film.camera.VulkanRenderer");
      Class<?> recipe=Class.forName("com.s24film.camera.DarkroomRecipe");
      Class<?> processor=Class.forName("com.s24film.camera.DarkroomProcessor");
      Method grade=processor.getDeclaredMethod("gradeWithVulkan",Bitmap.class,recipe,List.class,float[].class,boolean.class,float[].class);
      grade.setAccessible(true);
      if(!Boolean.TRUE.equals(renderer.getMethod("nativeDarkroomInit",AssetManager.class).invoke(null,getTargetContext().getAssets())))throw new Exception("darkroom unavailable");
      int[] colors={0x000000,0x080808,0x101010,0x181818,0x202020,0x303030,0x404040,0x606060,0x808080,0xa0a0a0,0xc0c0c0,0xe0e0e0,0xf0f0f0,0xf8f8f8,0xfcfcfc,0xffffff,
          0xb52e42,0x418649,0x3155bb,0x1ba5c4,0xb83d94,0xeabd28,0x85543c,0xd19476,
          0xf2bf98,0x704838,0x557a43,0x81aed6,0xd77828,0x603e88,0x8d9ba5,0x968b77};
      Bitmap input=Bitmap.createBitmap(512,256,Bitmap.Config.ARGB_8888);
      for(int y=0;y<256;y++)for(int x=0;x<512;x++)input.setPixel(x,y,colors[(y/64)*8+x/64]|0xff000000);
      Object r=recipe.getConstructor().newInstance();
      float[] brush=new float[65536],ms=new float[1];
      for(int id=-1;id<243;id++){
        recipe.getField("lookIndex").setInt(r,id);
        ms[0]=-1;
        Bitmap b=(Bitmap)grade.invoke(null,input,r,null,brush,id==-1,ms);
        if(b==null||ms[0]<0)throw new Exception("fallback "+id);
        StringBuilder sb=new StringBuilder("PATCH "+id+" ");
        for(int i=0;i<32;i++){
          int red=0,green=0,blue=0;
          for(int dy=24;dy<40;dy++)for(int dx=24;dx<40;dx++){
            int color=b.getPixel(i%8*64+dx,i/8*64+dy);
            red+=color>>16&255;green+=color>>8&255;blue+=color&255;
          }
          sb.append(String.format(Locale.ROOT,"%02x%02x%02x",(red+128)/256,(green+128)/256,(blue+128)/256));
        }
        emit(sb.toString());b.recycle();
      }
      recipe.getField("lookIndex").setInt(r,24);
      Bitmap neutral=(Bitmap)grade.invoke(null,input,r,null,brush,false,ms);
      for(String key:new String[]{"ev","contrast","saturation","grain","halation","warmth","tint","fade","vignette","dichroicC","dichroicM","dichroicY"}){
        Field field=recipe.getField(key);
        field.setFloat(r,.7f);
        Bitmap test=(Bitmap)grade.invoke(null,input,r,null,brush,false,ms);
        boolean changed=!test.sameAs(neutral);
        field.setFloat(r,0f);
        Bitmap reset=(Bitmap)grade.invoke(null,input,r,null,brush,false,ms);
        emit("CONTROL "+key+" changed="+changed+" reset="+reset.sameAs(neutral));
        test.recycle();reset.recycle();
      }
      renderer.getMethod("nativeDarkroomDestroy").invoke(null);
      result.putString("stream","COMPLETE\n");finish(-1,result);
    }catch(Throwable e){result.putString("stream",android.util.Log.getStackTraceString(e));finish(0,result);}
  }
}
