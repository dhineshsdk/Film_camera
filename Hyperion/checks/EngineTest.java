package com.s24film.camera;

import java.io.*;
import java.util.*;
import java.util.zip.ZipFile;

public final class EngineTest {
    static void check(boolean ok,String reason) {
        if (!ok) throw new AssertionError(reason);
    }
    static void thermal() {
        PreviewBudget p = new PreviewBudget();
        check(p.update(0,0,30,0,true,0)==0 && p.burst==3 && p.stride==1,"startup");
        p.update(30000,0,30,0,true,30000);
        check(p.stride==2,"idle");
        p.update(30001,0,30,0,false,30001);
        check(p.stride==1,"busy");
        p.sampleForecast(31000,1f);
        check(p.update(31000,0,30,1,true,0)==3 && p.burst==1,"Apex pressure");
        p.sampleForecast(32000,Float.NaN);
        check(p.update(46000,0,30,1,true,0)==3,"missing forecast grace");
        check(p.update(47000,0,30,1,true,0)==3,"no instant release");
        check(p.update(62000,0,30,1,true,0)==2,"slow cooldown");
        check(p.update(62001,3,30,1,true,0)==3,"instant escalation");
        p.update(63000,0,30,1,true,0);
        p.pause();
        check(p.update(100000,0,30,1,true,0)==3,"background time");
        check(p.update(115000,0,30,1,true,0)==2,"step 1");
        check(p.update(130000,0,30,1,true,0)==1,"step 2");
        check(p.update(145000,0,30,1,true,0)==0 && p.burst==4,"recovery");
        int n=0;
        for(int mode=0;mode<3;mode++)for(int status=0;status<=6;status++)
        for(float battery:new float[]{Float.NaN,30,37.5f,39.5f,40.2f,43})
        for(float head:new float[]{Float.NaN,0,.76f,.9f,1f,1.2f})
        for(boolean idle:new boolean[]{false,true}) {
            p=new PreviewBudget();
            p.sampleForecast(0,head);
            int stage=p.update(0,status,battery,mode,idle,60000);
            int os=Math.min(status,3);
            int byTemp=battery>=43?3:battery>=39.5f?2:battery>=37.5f?1:0;
            int byHead=head>=1?3:head>=.9f?2:head>=.76f?1:0;
            check(stage==Math.max(os,Math.max(byTemp,byHead)),"severity");
            check(idle || p.stride==1,"active frame skipping");
            check(stage<2 || (p.burst==1 && p.scopeMs>=500 && p.depthNs>=145000000L),"thermal cap");
            check(mode!=2 || p.burst==1,"eco burst");
            n++;
        }
        System.out.println(n+" thermal combinations plus escalation, expiry and recovery passed");
    }

    static void pixels(String apk) throws Exception {
        Random random=new Random(137);
        byte[] src=new byte[4096*4];
        random.nextBytes(src);
        for(int j=0;j<src.length;j+=4){
            src[j+3]=-1;
            if(j<1024) Arrays.fill(src,j,j+3,(byte)(j/4));
        }
        try(ZipFile zip=new ZipFile(apk);
            DataInputStream input=new DataInputStream(zip.getInputStream(zip.getEntry("assets/studio-film.bin")))){
            for(int id=0;id<243;id++){
                byte[] entry=input.readNBytes(804);
                FilmResponse film=new FilmResponse(new DataInputStream(new ByteArrayInputStream(entry)));
                DataInputStream old=new DataInputStream(new ByteArrayInputStream(entry));
                int[] matrix=new int[9];
                for(int i=0;i<9;i++)matrix[i]=old.readInt();
                byte[] lut=old.readNBytes(768);
                byte[] rgba=src.clone();
                rgba[rgba.length-1]=63;
                byte[] copy=rgba.clone();
                check(!film.gradeOpaque(rgba)&&Arrays.equals(copy,rgba),"partial grading on alpha");
                rgba[rgba.length-1]=-1;
                check(film.gradeOpaque(rgba),"opaque");
                for(int j=0;j<rgba.length;j+=4){
                    for(int channel=0;channel<3;channel++){
                        int sum=0;
                        for(int k=0;k<3;k++)sum+=matrix[channel*3+k]*Byte.toUnsignedInt(src[j+k]);
                        int x=Math.max(0,Math.min(255,Math.floorDiv(sum+512,1024)));
                        check(rgba[j+channel]==lut[channel*256+x],"pixel mismatch");
                    }
                    check(rgba[j+3]==-1,"alpha corrupted");
                }
                // Exercise the actual finish after every packaged profile's grade.
                byte[] baseline=rgba.clone();
                studio.FilmTone.finish(rgba,64,64,0);
                check(Arrays.equals(baseline,rgba),"inactive finish changed grade "+id);
                for(float amount:new float[]{.35f,1f}){
                    byte[] output=baseline.clone();
                    studio.FilmTone.finish(output,64,64,amount);
                    check(!Arrays.equals(output,baseline),"inactive correction "+id);
                    for(int j=0;j<output.length;j+=4){
                        check(output[j+3]==-1,"alpha changed "+id);
                        for(int c=0;c<3;c++){
                            int a=j+c,b=j+(c+1)%3;
                            int oldDiff=(baseline[a]&255)-(baseline[b]&255);
                            int newDiff=(output[a]&255)-(output[b]&255);
                            check(oldDiff*newDiff>=0 && (oldDiff!=0 || newDiff==0),"hue ordering "+id);
                        }
                    }
                }
            }
            check(input.read()==-1,"profile size");
        }
        System.out.println("995328 opaque pixel comparisons passed across 243 profiles, alpha fallback intact");
        System.out.println("All 243 graded buffers passed inactive, partial and full Film tone checks");
    }
    public static void main(String[] args) throws Exception { thermal(); pixels(args[0]); }
}
