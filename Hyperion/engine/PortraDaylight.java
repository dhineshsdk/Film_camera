package studio;

/** Backlight protection for the existing Portra 400 grade. No RGB matrix replacement. */
final class PortraDaylight {
    static final int STOCK=24;
    private int enter,exit;
    private float original,applied;
    private static final int[] CURVE=new int[256];
    static {
        // Fixed black and paper white. Open lower midtones without flattening the shoulder.
        int[] input={0,8,18,32,55,90,130,170,205,230,245,255};
        int[] output={0,15,47,73,90,113,140,167,194,219,238,255};
        for(int j=1;j<input.length;j++)for(int i=input[j-1];i<=input[j];i++){
            float t=(i-input[j-1])/(float)(input[j]-input[j-1]);
            CURVE[i]=Math.round(output[j-1]+t*(output[j]-output[j-1]));
        }
    }
    boolean active(){return applied>0;}
    void clear(){original=applied=0;enter=exit=0;}
    float release(float current){
        float restore=active() && current==applied?original:current;
        clear();
        return restore;
    }
    // Run on the camera thread. Never restore a value changed by another control.
    float update(float current,float[] zones,int iso,long ns){
        if(active() && current!=applied)clear();
        if(zones==null || zones.length<26 || !(current>0) || iso<=0 || ns<=0)return current;
        float high=0,next=0;
        int low=0;
        for(int i=0;i<25;i++){
            float v=zones[i];
            if(!Float.isFinite(v) || v<0)return current;
            if(v>high){next=high;high=v;}else if(v>next)next=v;
        }
        for(int i=0;i<25;i++)if(zones[i]>0 && zones[i]*6<next)low++;
        double exposure=iso*ns/1e9;
        if(active()){
            // The highlight fraction itself drops once protected. Use contrast to
            // hold the setting, and require multiple samples to leave it.
            if(exposure>4 || next<.10f || low<3){
                if(++exit>=4)return release(current);
            }else exit=0;
            return current;
        }
        if(exposure<3.5 && current>.092f && current<.45f && low>=5 && next>.29f && zones[25]>.009f){
            if(++enter>=3){
                original=current;
                // Aim near the useful midrange of the RAW meter. Cap the pull at 1.6 stops.
                applied=Math.max(current*.33f,Math.min(.078f,Math.max(.064f,current*.205f/next)));
                enter=exit=0;
                return applied;
            }
        }else enter=0;
        return current;
    }

    static int clamp(int n){return Math.max(0,Math.min(255,n));}
    private static void readRow(byte[] pixels,int index,int[] luma){
        for(int i=0;i<luma.length;i++,index+=4)
            luma[i]=(54*(pixels[index]&255)+183*(pixels[index+1]&255)+19*(pixels[index+2]&255)+128)>>8;
    }

    static void finish(byte[] rgba,int w,int h){
        if(rgba==null || w<1 || h<1 || rgba.length!=4L*w*h)return;
        // Retain original luma in three rows. Keep grain amplitude independent
        // of the slope of the lifted toe, without softening structured edges.
        int[] prev=new int[w],row=new int[w],next=new int[w];
        readRow(rgba,0,row);
        System.arraycopy(row,0,prev,0,w);
        for(int j=0;j<h;j++){
            if(j+1<h)readRow(rgba,(j+1)*4*w,next);
            else System.arraycopy(row,0,next,0,w);
            for(int i=0,k=j*w*4;i<w;i++,k+=4){
                if(rgba[k+3]!=(byte)255)continue;
                int r=rgba[k]&255,g=rgba[k+1]&255,b=rgba[k+2]&255;
                int v=row[i],out=CURVE[v];
                if(i>0 && i+1<w && v<70){
                    int l=row[i-1],right=row[i+1],u=prev[i],d=next[i];
                    int low=Math.min(Math.min(l,right),Math.min(u,d));
                    int high=Math.max(Math.max(l,right),Math.max(u,d));
                    if(high-low<=12){
                        int local=(l+right+u+d+2)>>2;
                        int delta=v-local;
                        if(Math.abs(delta)<=24){
                            int grain=Math.max(-8,Math.min(8,delta));
                            out=(CURVE[v]+3*(CURVE[local]+grain)+2)>>2;
                        }
                    }
                }
                // Scale color differences around luminance. Keep the native
                // stock's warm/cool balance, with a small boost in pale foliage.
                int gain=256+Math.min(65,Math.max(0,out-v)*2);
                if(v>160)gain+=Math.min(32,Math.min(v-160,255-v));
                rgba[k]=(byte)clamp(out+(((r-v)*gain+128)>>8));
                rgba[k+1]=(byte)clamp(out+(((g-v)*gain+128)>>8));
                rgba[k+2]=(byte)clamp(out+(((b-v)*gain+128)>>8));
            }
            int[] temp=prev;prev=row;row=next;next=temp;
        }
    }
}
