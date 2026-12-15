package com.s24film.camera;
import java.util.Arrays;
import studio.ShadowFinish;
import studio.TemporalColor;
public final class FinishTest {
  public static void main(String[] args){
    byte[] rgba=new byte[5*5*4];
    int last=-1;
    for(int x=0;x<256;x++){
      Arrays.fill(rgba,(byte)x);
      for(int p=3;p<rgba.length;p+=4)rgba[p]=-1;
      byte[] copy=rgba.clone();
      ShadowFinish.finish(rgba,5,5,100,1000000);
      if(!Arrays.equals(rgba,copy))throw new AssertionError("daylight");
      ShadowFinish.finish(rgba,5,5,500,33000000);
      int y=rgba[48]&255;
      if(y<last || (x<160 && y<x) || (x>=160 && (y>x || x-y>10)) ||
              (x==0 && y!=0) || (x==255 && y!=255) || (x==220 && y>214))throw new AssertionError("curve "+x);
      for(int k=0;k<rgba.length;k++)if((rgba[k]&255)!=(k%4==3?255:y))throw new AssertionError("neutral");
      last=y;
    }
    for(long ns:new long[]{1000000,5000000,12000000,33000000}){
      int prev=-1;
      for(int x=0;x<256;x++){
        Arrays.fill(rgba,(byte)x);
        for(int p=3;p<rgba.length;p+=4)rgba[p]=-1;
        byte[] original=rgba.clone(),other=rgba.clone();
        ShadowFinish.finish(original,5,5,500,ns);
        ShadowFinish.finish(other,5,5,500,ns,null,"kodak_portra_400_push_1");
        if(!Arrays.equals(original,other))throw new AssertionError("stock isolation");
        ShadowFinish.finish(rgba,5,5,500,ns,null,ShadowFinish.PORTRA_TAG);
        int v=rgba[48]&255;
        if(v<prev || (ns==1000000 && v!=x) || ((x==0 || x==80 || x==255) && v!=x)
            || (ns==33000000 && x==218 && v!=194))throw new AssertionError("Portra curve "+x);
        prev=v;
      }
    }
    if(DepthPacer.budgetMs(650,1,false)!=1040 || DepthPacer.budgetMs(650,2,false)!=1300
        || DepthPacer.budgetMs(2000,3,true)!=1800)throw new AssertionError("pacing");
    int[] ref=new int[240*320];
    if(DepthPacer.idleFloor(1,true)!=100000000L || DepthPacer.idleFloor(2,true)!=125000000L
        || DepthPacer.idleFloor(0,true)!=62500000L)throw new AssertionError("idle cooling");
    byte[] frame=new byte[ref.length*4];
    for(int i=0;i<ref.length;i++){
        int y=i<ref.length/2?32:180;
        ref[i]=y*0x10101;
        frame[4*i]=(byte)(y+6);
        frame[4*i+1]=(byte)y;
        frame[4*i+2]=(byte)(y-5);
        frame[4*i+3]=-1;
    }
    Arrays.fill(ref,240*30,240*40,0xd0d0d0);
    TemporalColor prior=new TemporalColor(ref,1,null,0,0,1);
    byte[] still=frame.clone();
    ShadowFinish.finish(still,240,320,500,33000000);
    ShadowFinish.finish(frame,240,320,500,33000000,prior);
    if(prior.used<30000 || frame[400]>=still[400])throw new AssertionError("stable color");
    int changed=240*35*4;
    if(frame[changed]!=still[changed])throw new AssertionError("motion");
    // Slide a colored patch across a stable two-tone frame. Neither the old
    // nor new position may borrow color from the other frame.
    for(int shift:new int[]{1,5,24,60}){
      for(int i=0;i<ref.length;i++){
        int x=i%240, y=i/240, base=y<160?40:180;
        boolean old=y>40 && y<90 && x>=60 && x<100;
        boolean now=y>40 && y<90 && x>=60+shift && x<100+shift;
        ref[i]=old?0xb51f1f:base*0x10101;
        frame[4*i]=(byte)(now?181:base);
        frame[4*i+1]=frame[4*i+2]=(byte)(now?31:base);
        frame[4*i+3]=-1;
      }
      still=frame.clone();
      ShadowFinish.finish(still,240,320,500,33000000);
      prior=new TemporalColor(ref,1,null,0,0,1);
      ShadowFinish.finish(frame,240,320,500,33000000,prior);
      if(prior.used==0)throw new AssertionError("unused history");
      for(int x=0;x<240;x++){
        boolean was=x>=60 && x<100,now=x>=60+shift && x<100+shift;
        int p=(240*60+x)*4;
        if(was!=now)for(int k=0;k<3;k++)
          if(frame[p+k]!=still[p+k])throw new AssertionError("ghost at "+x+" shift="+shift);
      }
    }
    Arrays.fill(ref,0);
    if(new TemporalColor(ref,1,null,0,0,1).align(frame,240,320))throw new AssertionError("scene cut");
    System.out.println("Shadow ramp, alpha, daylight bypass, temporal motion rejection and depth intervals passed");
  }
}
