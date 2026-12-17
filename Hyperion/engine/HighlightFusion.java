package studio.capture;

/** Merge a verified short exposure into a denoised base. Both inputs are SDR NV21.
 * Estimate the camera's nonlinear response by matching sampled luma percentiles.
 * Preserve base color, edges with large registration error and shadow tones. */
public final class HighlightFusion {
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
                if(v<194)continue;
                int j=i+offset,shortY=dark[j]&255;
                int err=Math.abs(v-(normalized[j]&255));
                if(err>=22 || shortY>=v || shortY<60)continue;
                // Preserve a slope even when multiple short values map to clipped white.
                int weight=Math.min(48,v-193)*Math.min(12,22-err);
                int drop=Math.min(32,(v-shortY+2)/4);
                int delta=(drop*weight+288)/576;
                if(delta>0){base[i]=(byte)(v-delta);used++;}
            }
        }
        return used;
    }
}
