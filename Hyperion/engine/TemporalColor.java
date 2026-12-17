package studio;

/** Low frequency chroma from a separate, earlier finder frame. Never copy its luma. */
public final class TemporalColor {
    public static final int W=240,H=320;
    private final int[] pixels;
    final long stamp;
    final Object session;
    final int stock,lens;
    final float zoom;
    private int orientation;
    private int[] row;
    private int lastBase=-1;
    public int used;
    public TemporalColor(int[] p,long stamp,Object session,int stock,int lens,float zoom){
        this.pixels=p;this.stamp=stamp;this.session=session;this.stock=stock;this.lens=lens;this.zoom=zoom;
    }
    private int index(int x,int y,int w,int h,int rot){
        int u=x*((rot&1)==0?W:H)/w,v=y*((rot&1)==0?H:W)/h;
        switch(rot){
            case 1:return u*W+W-1-v;
            case 2:return (H-1-v)*W+W-1-u;
            case 3:return (H-1-u)*W+v;
            default:return v*W+u;
        }
    }
    private static int y(int p){return (((p>>16)&255)*54+((p>>8)&255)*183+(p&255)*19+128)>>8;}
    public boolean align(byte[] rgba,int w,int h){
        if(w<=0 || h<=0 || rgba==null || 4L*w*h!=rgba.length || pixels.length!=W*H)return false;
        int best=999999,second=999999;
        for(int k=0;k<4;k++){
            if((k%2==1)!=(w>h))continue;
            if(Math.abs((double)Math.max(w,h)/Math.min(w,h)-4.0/3)>.02)return false;
            int sum=0;
            for(int j=1;j<16;j++)for(int i=1;i<16;i++){
                int x=i*w/16,t=j*h/16,o=(t*w+x)*4;
                int l=((rgba[o]&255)*54+(rgba[o+1]&255)*183+(rgba[o+2]&255)*19+128)>>8;
                sum+=Math.abs(l-y(pixels[index(x,t,w,h,k)]));
            }
            if(sum<best){second=best;best=sum;orientation=k;}else second=sum;
        }
        if(best>225*15 || second-best<225*4)return false;
        row=new int[w];lastBase=-1;
        // Smooth the small reference once. Replicate no out-of-frame samples.
        int[] source=pixels.clone();
        for(int j=W;j<pixels.length-W;j++)if(j%W>0 && j%W<W-1){
            int r=0,g=0,b=0;
            for(int a=-W;a<=W;a+=W)for(int d=-1;d<=1;d++){
                int p=source[j+a+d];
                r+=(p>>16)&255;g+=(p>>8)&255;b+=p&255;
            }
            pixels[j]=((r+4)/9<<16)|((g+4)/9<<8)|(b+4)/9;
        }
        return true;
    }
    int[] line(int j,int w,int h){
        int base=index(0,j,w,h,orientation);
        if(base==lastBase)return row;
        lastBase=base;
        for(int x=0;x<w;x++)row[x]=pixels[index(x,j,w,h,orientation)];
        return row;
    }
}
