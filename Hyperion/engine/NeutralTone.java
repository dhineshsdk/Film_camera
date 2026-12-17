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
        luma(data,data,w,h,detail,0,h);
        chroma(data,data,w,h);
    }
    public static void render(byte[] data,byte[] out,int w,int h,boolean detail){
        if(data==out)throw new IllegalArgumentException("Separate output required");
        int mid=h/2;
        var top=java.util.concurrent.CompletableFuture.runAsync(()->luma(data,out,w,h,detail,0,mid));
        var color=java.util.concurrent.CompletableFuture.runAsync(()->chroma(data,out,w,h));
        luma(data,out,w,h,detail,mid,h);
        top.join();
        color.join();
    }
    private static void luma(byte[] data,byte[] outData,int w,int h,boolean detail,int first,int limit){
        byte[] prev=new byte[w],row=new byte[w],older=new byte[w];
        if(first>=1)System.arraycopy(data,(first-1)*w,prev,0,w);
        if(first>=2)System.arraycopy(data,(first-2)*w,older,0,w);
        for(int y=first;y<limit;y++){
            int base=y*w;
            System.arraycopy(data,base,row,0,w);
            for(int x=0;x<w;x++){
                int v=row[x]&255, out=tone(v);
                if(y>0 && y<h-1 && x>0 && x<w-1){
                    int edge=4*v-(row[x-1]&255)-(row[x+1]&255)-(prev[x]&255)-(data[base+w+x]&255);
                    // Restrict sharpening to moderate edges. Preserve smooth surfaces.
                    if(detail && x>=2 && x<w-2 && y>=2 && y<h-2){
                        int wide=4*v-(row[x-2]&255)-(row[x+2]&255)-(older[x]&255)-(data[base+2*w+x]&255);
                        // Boost coherent, low-contrast contours. Cap overshoot on strong edges.
                        if(Math.abs(wide)>20 && Math.abs(wide)<175 && edge*wide>0){
                            int gain=Math.min(9,(Math.abs(wide)+Math.abs(edge))/8);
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
    private static void chroma(byte[] data,byte[] outData,int w,int h){
        int end=w*h;
        byte[] prev=new byte[w],row=new byte[w];
        if(data!=outData)System.arraycopy(data,end,outData,end,end/2);
        for(int y=0;y<h/2;y++){
            int base=end+y*w;
            System.arraycopy(data,base,row,0,w);
            if(y>0 && y<h/2-1)for(int x=2;x<w-2;x++){
                int v=row[x]&255;
                int l=row[x-2]&255,r=row[x+2]&255,u=prev[x]&255,d=data[base+w+x]&255;
                if(Math.abs(v-l)<7 && Math.abs(v-r)<7 && Math.abs(v-u)<7 && Math.abs(v-d)<7)
                    outData[base+x]=(byte)((l+r+u+d+4*v+4)>>3);
            }
            byte[] tmp=prev;prev=row;row=tmp;
        }
    }
}
