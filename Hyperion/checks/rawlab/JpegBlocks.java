package com.s24film.camera;

import java.io.ByteArrayOutputStream;
import java.util.*;

/** One-shot Bitmap.compress sink. The immutable output is owned by the saver. */
public final class JpegBlocks extends ByteArrayOutputStream {
    private static final int SIZE=256*1024;
    private static final ThreadLocal<ArrayDeque<byte[]>> free=ThreadLocal.withInitial(ArrayDeque::new);
    private final ArrayList<byte[]> pages=new ArrayList<>();
    final boolean original;
    final long start=System.nanoTime();
    public static volatile boolean control;

    public JpegBlocks(int initial){this(initial,control);}
    JpegBlocks(int initial,boolean original){
        super(original?initial:0);
        this.original=original;
    }
    private byte[] page(){
        if(count%SIZE==0){
            byte[] b=free.get().pollFirst();
            pages.add(b==null?new byte[SIZE]:b);
        }
        return pages.get(count/SIZE);
    }
    @Override public synchronized void write(int b){
        if(original){super.write(b);return;}
        page()[count%SIZE]=(byte)b;
        count++;
    }
    @Override public synchronized void write(byte[] b,int off,int len){
        if(original){super.write(b,off,len);return;}
        Objects.checkFromIndexSize(off,len,b.length);
        if(len>Integer.MAX_VALUE-count)throw new OutOfMemoryError();
        while(len>0){
            int pos=count%SIZE,n=Math.min(SIZE-pos,len);
            System.arraycopy(b,off,page(),pos,n);
            off+=n;count+=n;len-=n;
        }
    }
    private void copy(byte[] dst,int out,int from,int len){
        while(len>0){
            int n=Math.min(len,SIZE-from%SIZE);
            System.arraycopy(pages.get(from/SIZE),from%SIZE,dst,out,n);
            len-=n;from+=n;out+=n;
        }
    }
    @Override public synchronized byte[] toByteArray(){
        if(original)return super.toByteArray();
        byte[] data=new byte[count];
        copy(data,0,0,count);
        return data;
    }
    interface Metadata {byte[] insert(byte[] jpeg);}
    synchronized byte[] finish(Metadata metadata){
        if(original)return metadata.insert(super.toByteArray());
        try{
            // The pinned EXIF builder reads SOI and at most the first APP0 segment.
            // Leave all bytes following that segment (including MPF and gain map) opaque.
            if(count<6)return metadata.insert(toByteArray());
            byte[] head=pages.get(0);
            if((head[0]&255)!=255 || (head[1]&255)!=216)return metadata.insert(toByteArray());
            int n=6;
            if((head[2]&255)==255 && (head[3]&255)==224){
                n=4+((head[4]&255)<<8)+(head[5]&255);
                if(n<6 || n>count)return metadata.insert(toByteArray());
            }
            byte[] prefix=metadata.insert(Arrays.copyOf(head,n));
            byte[] result=new byte[Math.addExact(count-n,prefix.length)];
            System.arraycopy(prefix,0,result,0,prefix.length);
            copy(result,prefix.length,n,count-n);
            return result;
        }finally{
            ArrayDeque<byte[]> cache=free.get();
            for(byte[] b:pages)if(cache.size()<8)cache.addLast(b);
            pages.clear();
            count=0;
        }
    }
    public static ByteArrayOutputStream defer(ByteArrayOutputStream stream){return stream;}
}
