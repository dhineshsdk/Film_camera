package com.s24film.camera;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import java.io.*;

public final class FilmResponse {
    private static volatile FilmResponse[] profiles;
    private final int[] m=new int[9];
    private final int[] curve=new int[768];

    FilmResponse(DataInputStream stream) throws IOException {
        for(int i=0;i<9;i++)m[i]=stream.readInt();
        for(int i=0;i<768;i++)curve[i]=stream.readUnsignedByte();
    }
    public static synchronized void init(AssetManager assets){
        if(profiles!=null)return;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(assets.open("studio-film.bin")))){
            FilmResponse[] p=new FilmResponse[243];
            for(int i=0;i<p.length;i++)p[i]=new FilmResponse(in);
            profiles=p;
        }catch(IOException e){throw new IllegalStateException(e);}
    }
    private static FilmResponse get(int id){
        FilmResponse[] p=profiles;
        return id>=0 && p!=null && id<p.length?p[id]:null;
    }
    private int channel(int n,int r,int g,int b){
        int k=n*3;
        int v=(m[k]*r+m[k+1]*g+m[k+2]*b+512)>>10;
        return curve[n*256+Math.min(255,Math.max(0,v))];
    }
    // The native editor returns tightly packed RGBA8. Grade opaque frames before
    // the first Bitmap copy. Translucent pixels need Android's alpha conversion.
    static boolean applyOpaque(byte[] rgba,int id){
        FilmResponse p=get(id);
        return p==null || p.gradeOpaque(rgba);
    }
    boolean gradeOpaque(byte[] rgba){
        if((rgba.length&3)!=0)return false;
        for(int i=3;i<rgba.length;i+=4)if(rgba[i]!=(byte)255)return false;
        for(int i=0;i<rgba.length;i+=4){
            int r=rgba[i]&255,g=rgba[i+1]&255,b=rgba[i+2]&255;
            rgba[i]=(byte)channel(0,r,g,b);
            rgba[i+1]=(byte)channel(1,r,g,b);
            rgba[i+2]=(byte)channel(2,r,g,b);
        }
        return true;
    }
    static Bitmap apply(Bitmap image,int id){
        FilmResponse p=get(id);
        if(p==null||image==null)return image;
        int w=image.getWidth(), h=image.getHeight();
        int[] block=new int[w*32];
        for(int y=0;y<h;y+=32){
            int rows=Math.min(32,h-y);
            image.getPixels(block,0,w,0,y,w,rows);
            for(int i=0;i<w*rows;i++){
                int c=block[i],r=(c>>16)&255,g=(c>>8)&255,b=c&255;
                block[i]=(c&0xff000000)|(p.channel(0,r,g,b)<<16)|(p.channel(1,r,g,b)<<8)|p.channel(2,r,g,b);
            }
            image.setPixels(block,0,w,0,y,w,rows);
        }
        return image;
    }
    static void map(float[] rgb,int id){
        FilmResponse p=get(id);
        if(p==null)return;
        int r=Math.round(rgb[0]*255),g=Math.round(rgb[1]*255),b=Math.round(rgb[2]*255);
        for(int i=0;i<3;i++)rgb[i]=p.channel(i,r,g,b)/255f;
    }
}
