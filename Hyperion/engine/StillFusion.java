package studio.capture;

import java.util.concurrent.CompletableFuture;

/** Estimate translation on distributed textured samples. Uncertain matches use zero
 * displacement and the local motion gate. Offsets address the neighbor from the reference. */
public final class StillFusion {
    private static final int R=24;
    public static int[] shift(byte[] a,byte[] b,int w,int h){
        int[] zero={0,0};
        if(w<128 || h<128)return zero;
        int[] points=new int[192];
        int n=0;
        for(int gy=0;gy<12;gy++)for(int gx=0;gx<16;gx++){
            int x=R+3+gx*(w-2*R-6)/16,y=R+3+gy*(h-2*R-6)/12;
            int best=10,point=0;
            for(int j=0;j<5;j++)for(int i=0;i<5;i++){
                int k=(y+j*(h-2*R-6)/60)*w+x+i*(w-2*R-6)/80;
                int g=Math.abs((a[k-2]&255)-(a[k+2]&255))+Math.abs((a[k-2*w]&255)-(a[k+2*w]&255));
                if(g>best){best=g;point=k;}
            }
            if(point!=0)points[n++]=point;
        }
        if(n<32)return zero;
        int base=0;
        for(int i=0;i<n;i++){
            int k=points[i];
            base+=Math.min(40,Math.abs((a[k]&255)-(b[k]&255)));
        }
        if(base<=n*3)return zero;
        int best=base,bx=0,by=0;
        for(int dy=-R;dy<=R;dy++)for(int dx=-R;dx<=R;dx++){
            int d=dy*w+dx,score=0;
            for(int i=0;i<n && score<best;i++){
                int k=points[i];
                score+=Math.min(40,Math.abs((a[k]&255)-(b[k+d]&255)));
            }
            if(score<best){best=score;bx=dx;by=dy;}
        }
        return best*5<base*4 && best<12*n?new int[]{bx,by}:zero;
    }

    public static int merge(byte[] a,byte[] b,byte[] c,int w,int h){
        return merge(a,b,c,w,h,shift(a,b,w,h),shift(a,c,w,h));
    }
    public static int merge(byte[] a,byte[] b,byte[] c,int w,int h,int[] s,int[] t){
        int mid=(h/16)*8;
        CompletableFuture<Integer> top=CompletableFuture.supplyAsync(()->rows(a,b,c,w,h,s,t,0,mid));
        int bottom=rows(a,b,c,w,h,s,t,mid,h);
        return (top.join()+bottom)*100/(((w+7)/8)*((h+7)/8));
    }
    private static int rows(byte[] a,byte[] b,byte[] c,int w,int h,int[] s,int[] t,int from,int to){
        int stable=0,db=s[1]*w+s[0],dc=t[1]*w+t[0];
        // Nearest chroma sample, preserving NV21 V/U order even for odd luma offsets.
        int cb=s[1]/2*w+s[0]/2*2,cc=t[1]/2*w+t[0]/2*2;
        int left=Math.max(0,-Math.min(s[0],t[0])),top=Math.max(0,-Math.min(s[1],t[1]));
        int xmax=w-Math.max(0,Math.max(s[0],t[0])),ymax=h-Math.max(0,Math.max(s[1],t[1]));
        for(int y=from;y<to;y+=8)for(int x=0;x<w;x+=8){
            int right=Math.min(x+8,w),bottom=Math.min(y+8,h);
            if(x<left || y<top || right>xmax || bottom>ymax)continue;
            int diff=0,peak=0,lo=255,hi=0;
            for(int j=y;j<bottom;j++)for(int k=j*w+x;k<j*w+right;k++){
                int v=a[k]&255;
                lo=Math.min(lo,v);hi=Math.max(hi,v);
                int d=Math.max(Math.abs(v-(b[k+db]&255)),Math.abs(v-(c[k+dc]&255)));
                diff+=d;peak=Math.max(peak,d);
            }
            if(peak>26 || diff>7*(right-x)*(bottom-y))continue;
            stable++;
            if(hi-lo<36)for(int j=y;j<bottom;j++)for(int k=j*w+x;k<j*w+right;k++){
                int v=a[k]&255,u=b[k+db]&255,tv=c[k+dc]&255;
                if(Math.abs(v-u)<=10 && Math.abs(v-tv)<=10)
                    a[k]=(byte)(hi-lo<11?(v+u+tv+1)/3:(6*v+u+tv+4)/8);
            }
            for(int j=h+y/2;j<h+bottom/2;j++)for(int k=j*w+x;k<j*w+right;k++){
                int v=a[k]&255,u=b[k+cb]&255,tv=c[k+cc]&255;
                if(Math.abs(v-u)<=8 && Math.abs(v-tv)<=8)a[k]=(byte)((v+u+tv+1)/3);
            }
        }
        return stable;
    }
}
