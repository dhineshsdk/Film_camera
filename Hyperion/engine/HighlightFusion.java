package studio.capture;

/** Merge a verified short exposure into a denoised base. Both inputs are SDR NV21.
 * Estimate the camera's nonlinear response by matching sampled luma percentiles.
 * Restore highlight color only for matched pixels. Preserve shadows and moving contours. */
public final class HighlightFusion {
    private static final byte[] TOE=new byte[256];
    static {
        for(int v=0;v<256;v++){
            double f=Math.max(0,1-Math.abs(v-58)/88.0);
            TOE[v]=(byte)(v+Math.round(11*f*f*Math.min(1,v/32.0)));
        }
    }
    public static void liftShadows(byte[] data,int count){
        for(int i=0;i<count;i++)data[i]=TOE[data[i]&255];
    }
    public static int recover(byte[] base,byte[] dark,byte[] normalized,int w,int h){
        int[] a=new int[256],b=new int[256],map=new int[256];
        int n=0,bright=0;
        for(int i=0;i<w*h;i+=17){
            int v=base[i]&255;
            if(v>=220)bright++;
            a[v]++;b[dark[i]&255]++;n++;
        }
        if(bright<Math.max(3,n/10000))return 0;
        int p=0,ac=a[0],bc=0;
        for(int v=0;v<256;v++){
            int mid=bc+(b[v]+1)/2;
            while(p<255 && ac<mid)ac+=a[++p];
            map[v]=p;
            bc+=b[v];
        }
        for(int i=0;i<w*h;i++)normalized[i]=(byte)map[dark[i]&255];
        int[] shift=StillFusion.shift(base,normalized,w,h);
        int dx=shift[0],dy=shift[1],offset=dy*w+dx,used=0;
        for(int y=Math.max(0,-dy);y<Math.min(h,h-dy);y++){
            int end=y*w+Math.min(w,w-dx);
            for(int i=y*w+Math.max(0,-dx);i<end;i++){
                int v=base[i]&255;
                if(v<157)continue;
                int j=i+offset,shortY=dark[j]&255;
                int err=Math.abs(v-(normalized[j]&255));
                // Clipped base values carry little alignment information.
                // Relax the photometric test gradually near saturation.
                int tolerance=32+Math.max(0,v-220);
                if(err>=tolerance || shortY>=v || shortY<55)continue;
                // Smooth transition into the short exposure. Leave headroom for
                // differences in leaves that clipped to the same base value.
                int weight=Math.min(80,v-156)*Math.min(16,tolerance-err);
                int drop=Math.min(75,Math.max(0,(v-shortY-14)*5/8));
                // Restore local contrast from the short image within the blend.
                if(y>0 && y<h-1 && j>w && j<w*h-w-1 && j%w>0 && j%w<w-1){
                    int edge=4*shortY-(dark[j-1]&255)-(dark[j+1]&255)-(dark[j-w]&255)-(dark[j+w]&255);
                    if(Math.abs(edge)>12)drop=Math.max(0,drop-Math.max(-8,Math.min(8,edge/6)));
                }
                int delta=(drop*weight+640)/1280;
                if(delta==0)continue;
                base[i]=(byte)(v-delta);
                used++;
                if((y&1)!=0 || (i&1)!=0)continue;
                int uv=w*h+(y/2)*w+i%w;
                int other=w*h+((y+dy)/2)*w+((i%w+dx)/2)*2;
                for(int k=0;k<2;k++){
                    int original=base[uv+k]&255;
                    int target=dark[other+k]&255;
                    int change=Math.max(-30,Math.min(30,target-original));
                    base[uv+k]=(byte)(original+change*weight/1600);
                }
            }
        }
        return used;
    }
}
