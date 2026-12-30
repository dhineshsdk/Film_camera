package com.s24film.camera;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public class JpegReplay {
    static int offset(byte[] b){
        if(b.length>=6 && (b[2]&255)==255 && (b[3]&255)==224){
            int end=4+((b[4]&255)<<8)+(b[5]&255);
            if(end<=b.length)return end;
        }
        return 2;
    }
    // Reproduce the pinned builder's array assembly with the original APP1 bytes.
    static byte[] insert(byte[] b,byte[] app){
        if(b.length<4 || b[0]!=-1 || b[1]!=(byte)216)return b;
        int i=offset(b);
        ByteArrayOutputStream out=new ByteArrayOutputStream(b.length+app.length);
        out.write(b,0,i);out.writeBytes(app);out.write(b,i,b.length-i);
        return out.toByteArray();
    }
    static byte[] pack(byte[] data,byte[] app,boolean original,int block){
        JpegBlocks out=new JpegBlocks(2097152,original);
        for(int i=0;i<data.length;i+=block){
            int n=Math.min(block,data.length-i);
            if(n==1)out.write(data[i]);else out.write(data,i,n);
        }
        if(out.size()!=data.length)throw new AssertionError();
        return out.finish(b->insert(b,app));
    }
    static void check(byte[] a,byte[] b){
        int i=Arrays.mismatch(a,b);
        if(i!=-1)throw new AssertionError("Byte mismatch "+i);
    }
    static void edges(){
        var random=new Random(539);
        for(int n:new int[]{0,1,3,4,5,6,65540,262143,262144,262145,524289,8781824}){
            byte[] b=new byte[n];
            random.nextBytes(b);
            for(int kind=0;kind<4;kind++){
                if(kind>0 && n>=4){b[0]=-1;b[1]=(byte)216;b[2]=-1;b[3]=(byte)(kind==1?219:224);}
                if(n>=6){b[4]=-1;b[5]=(byte)(kind==2?255:243);}
                byte[] app={-1,-31,0,5,1,2,3};
                check(insert(b,app),pack(b,app,false,131071));
            }
        }
        System.out.println("48 stream boundary cases passed");
    }
    public static void main(String[] args)throws Exception{
        edges();
        List<Long> a=new ArrayList<>(),b=new ArrayList<>();
        long total=0;
        for(String arg:args){
            byte[] saved=Files.readAllBytes(Path.of(arg));
            int i=offset(saved);
            if(saved[i]!=-1 || saved[i+1]!=(byte)225 || saved[i+4]!='E')throw new AssertionError(arg);
            int end=i+2+((saved[i+2]&255)<<8)+(saved[i+3]&255);
            byte[] app=Arrays.copyOfRange(saved,i,end);
            byte[] source=Arrays.copyOf(saved,saved.length-app.length);
            System.arraycopy(saved,end,source,i,saved.length-end);
            for(int j=-1;j<3;j++)for(int k=0;k<2;k++){
                boolean original=((j+k)&1)==0;
                long t=System.nanoTime();
                byte[] out=pack(source,app,original,4096);
                long dt=System.nanoTime()-t;
                check(saved,out);
                if(j>=0)(original?a:b).add(dt);
            }
            total+=saved.length;
        }
        if(!a.isEmpty()){
            Collections.sort(a);Collections.sort(b);
            System.out.printf("%d files, %d bytes identical. Median stream+EXIF ms %.3f -> %.3f%n",
                args.length,total,a.get(a.size()/2)/1e6,b.get(b.size()/2)/1e6);
        }
    }
}
