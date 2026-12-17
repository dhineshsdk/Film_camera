package studio.capture;

/** Merge NV21 samples only where the reference and both neighbors agree.
 * Unregistered motion, strong contours and color changes retain the first frame. */
public final class StillFusion {
    public static int merge(byte[] a,byte[] b,byte[] c,int w,int h){
        int stable=0,total=0;
        for(int y=0;y<h;y+=8)for(int x=0;x<w;x+=8){
            int right=Math.min(x+8,w),bottom=Math.min(y+8,h);
            int diff=0,peak=0,lo=255,hi=0;
            for(int j=y;j<bottom;j++)for(int k=j*w+x;k<j*w+right;k++){
                int v=a[k]&255;
                lo=Math.min(lo,v);hi=Math.max(hi,v);
                int d=Math.max(Math.abs(v-(b[k]&255)),Math.abs(v-(c[k]&255)));
                diff+=d;peak=Math.max(peak,d);
            }
            total++;
            if(peak>26 || diff>7*(right-x)*(bottom-y))continue;
            stable++;
            if(hi-lo<40)for(int j=y;j<bottom;j++)for(int k=j*w+x;k<j*w+right;k++){
                int v=a[k]&255,u=b[k]&255,t=c[k]&255;
                if(Math.abs(v-u)<=10 && Math.abs(v-t)<=10)
                    a[k]=(byte)(hi-lo<18?(v+u+t+1)/3:(2*v+u+t+2)/4);
            }
            for(int j=h+y/2;j<h+bottom/2;j++)for(int k=j*w+x;k<j*w+right;k++){
                int v=a[k]&255,u=b[k]&255,t=c[k]&255;
                if(Math.abs(v-u)<=8 && Math.abs(v-t)<=8)a[k]=(byte)((v+u+t+1)/3);
            }
        }
        return 100*stable/total;
    }
}
