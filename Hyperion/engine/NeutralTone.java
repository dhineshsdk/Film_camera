package studio.capture;

import java.nio.ByteBuffer;

/** Single-frame SDR processing on the save worker. Only the encoded JPEG is published. */
public final class NeutralTone {
    private static final byte[] CURVE=new byte[256];
    static {
        for(int y=0;y<256;y++){
            double lift=16*(1-Math.exp(-y/15.0))*Math.min(1,(240-y)/125.0);
            double shoulder=y<=192?0:6*Math.pow(Math.sin(Math.PI*(y-192)/63.0),2);
            CURVE[y]=(byte)Math.round(y+Math.max(0,lift)-shoulder);
        }
    }
    public static int tone(int y){return CURVE[y]&255;}

    /** Plane positions, interleaving and row padding may differ across devices. */
    public static void pack(byte[] nv,int w,int h,int plane,ByteBuffer buffer,int rows,int stride){
        if(plane<0 || plane>2 || w<2 || h<2 || (w|h)%2!=0 || stride<1 || 3L*w*h/2>nv.length)
            throw new IllegalArgumentException("Bad plane dimensions");
        int cw=plane==0?w:w/2,ch=plane==0?h:h/2;
        int span=(cw-1)*stride+1;
        if(rows<span || buffer.remaining()<(ch-1L)*rows+span)throw new IllegalArgumentException("Bad stride");
        ByteBuffer src=buffer.slice();
        byte[] line=new byte[span];
        for(int y=0;y<ch;y++){
            src.position(y*rows);
            if(plane==0 && stride==1){src.get(nv,y*w,w);continue;}
            src.get(line);
            int p=plane==0?y*w:w*h+y*w+2-plane;
            int step=plane==0?1:2;
            for(int x=0;x<span;x+=stride,p+=step)nv[p]=line[x];
        }
    }

    public static void apply(byte[] data,int w,int h){
        apply(data,w,h,false);
    }
    public static void apply(byte[] data,int w,int h,boolean detail){
        luma(data,data,w,h,detail,0,h,3);
        chroma(data,data,w,h,1);
    }
    public static void render(byte[] data,byte[] out,int w,int h,boolean detail){
        render(data,out,w,h,detail,3,1);
    }
    public static void adaptive(byte[] data,byte[] out,int w,int h,boolean detail,int iso,long ns){
        int light=PhotoPolicy.light(iso,ns),noise=PhotoPolicy.noise(iso,light);
        if(out==null){
            luma(data,data,w,h,false,0,h,light);
            chroma(data,data,w,h,noise);
        }else render(data,out,w,h,detail,light,noise);
    }
    private static void render(byte[] data,byte[] out,int w,int h,boolean detail,int light,int noise){
        if(data==out)throw new IllegalArgumentException("Separate output required");
        int mid=h/2;
        var top=java.util.concurrent.CompletableFuture.runAsync(()->luma(data,out,w,h,detail,0,mid,light));
        var color=java.util.concurrent.CompletableFuture.runAsync(()->chroma(data,out,w,h,noise));
        luma(data,out,w,h,detail,mid,h,light);
        top.join();
        color.join();
    }
    private static void luma(byte[] data,byte[] outData,int w,int h,boolean detail,int first,int limit,int light){
        byte[] prev=new byte[w],row=new byte[w],older=new byte[w];
        if(first>=1)System.arraycopy(data,(first-1)*w,prev,0,w);
        if(first>=2)System.arraycopy(data,(first-2)*w,older,0,w);
        for(int y=first;y<limit;y++){
            int base=y*w;
            System.arraycopy(data,base,row,0,w);
            for(int x=0;x<w;x++){
                int v=row[x]&255, out=tone(v);
                if(light<3)out=v+((out-v)*(light+1)+2>>2);
                if(y>0 && y<h-1 && x>0 && x<w-1){
                    int edge=4*v-(row[x-1]&255)-(row[x+1]&255)-(prev[x]&255)-(data[base+w+x]&255);
                    // Restrict sharpening to moderate edges. Preserve smooth surfaces.
                    if(detail && x>=2 && x<w-2 && y>=2 && y<h-2){
                        int wide=4*v-(row[x-2]&255)-(row[x+2]&255)-(older[x]&255)-(data[base+2*w+x]&255);
                        // Boost coherent, low-contrast contours. Cap overshoot on strong edges.
                        int spread=Math.max(Math.abs((row[x-1]&255)-(row[x+1]&255)),
                                            Math.abs((prev[x]&255)-(data[base+w+x]&255)));
                        if(light>=2 && v<110 && spread<=5 && Math.abs(edge)<=24 && Math.abs(wide)<=22){
                            // Attenuate isolated luma noise without smoothing across contours.
                            out-=Math.round(edge/10f);
                            out=Math.max(0,out);
                        }else if(spread>=5 && Math.abs(wide)>18 && Math.abs(wide)<175 && edge*wide>0){
                            int gain=Math.min(7,(Math.abs(wide)+Math.abs(edge))/9);
                            out=Math.max(0,Math.min(255,out+(wide>0?gain:-gain)));
                        }
                    }else if(Math.abs(edge)>14 && Math.abs(edge)<110)
                        out=Math.max(0,Math.min(255,out+Math.round(edge/10f)));
                }
                outData[base+x]=(byte)out;
            }
            byte[] tmp=older;older=prev;prev=row;row=tmp;
        }
    }
    private static void chroma(byte[] data,byte[] outData,int w,int h,int noise){
        int end=w*h;
        byte[] prev=new byte[w],row=new byte[w];
        if(data!=outData)System.arraycopy(data,end,outData,end,end/2);
        if(noise==0)return;
        int limit=noise==2?10:8;
        for(int y=0;y<h/2;y++){
            int base=end+y*w;
            System.arraycopy(data,base,row,0,w);
            if(y>0 && y<h/2-1)for(int x=2;x<w-2;x++){
                int v=row[x]&255;
                int l=row[x-2]&255,r=row[x+2]&255,u=prev[x]&255,d=data[base+w+x]&255;
                if(Math.abs(v-l)<limit && Math.abs(v-r)<limit && Math.abs(v-u)<limit && Math.abs(v-d)<limit){
                    int sum=l+r+u+d;
                    // The spare buffer leaves the original Y plane intact during Fusion.
                    // Widen only in shadows and reject diagonal color boundaries.
                    if(data!=outData && (data[2*y*w+(x&~1)]&255)<100){
                        int a=prev[x-2]&255,b=prev[x+2]&255;
                        int c=data[base+w+x-2]&255,e=data[base+w+x+2]&255;
                        if(Math.abs(v-a)<limit && Math.abs(v-b)<limit && Math.abs(v-c)<limit && Math.abs(v-e)<limit){
                            outData[base+x]=(byte)((sum+a+b+c+e+2*v+5)/10);
                            continue;
                        }
                    }
                    outData[base+x]=(byte)(noise==2?(sum+2*v+3)/6:((sum+4*v+4)>>3));
                }
            }
            byte[] tmp=prev;prev=row;row=tmp;
        }
    }
}
