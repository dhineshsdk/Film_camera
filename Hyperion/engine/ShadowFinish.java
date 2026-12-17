package studio;

/** Display-referred finish on the still worker. A rolling three-line window, no frame copy. */
public final class ShadowFinish {
    private static final int[][] LIFT = new int[4][256];
    private static final int[][] PORTRA = new int[4][256];
    public static final String PORTRA_TAG="kodak_portra_400";
    static int portraOverlay(int level){return (level*15<<24)|0x505050;}
    static {
        for(int level=1;level<=3;level++) for(int y=1;y<160;y++) {
            // A pinned black point and soft toe.
            double t=1-y/160.0;
            LIFT[level][y]=(int)Math.round(level*8*(1-Math.exp(-y/16.0))*t*t);
        }
        // Separate near-white tones while retaining paper white. This cannot reconstruct
        // a region already clipped in every channel by the native renderer.
        for(int level=1;level<=3;level++)for(int y=161;y<255;y++){
            double s=Math.sin(Math.PI*(y-160)/95.0);
            LIFT[level][y]=-(int)Math.round(3.2*level*s*s);
        }
        // The catalog Portra master already opens the shadows. Preserve middle
        // gray and fade the correction at both endpoints to retain black and white.
        for(int level=1;level<=3;level++)for(int y=1;y<255;y++){
            double taper=Math.min(1.0,Math.min(y/16.0,(255-y)/35.0));
            PORTRA[level][y]=(int)Math.round((80-y)*level*15.0/255*taper);
        }
    }

    private static int clamp(int v){ return Math.min(255,Math.max(0,v)); }

    // Pack luminance plus RGB in one register.
    private static void load(byte[] pixels,int offset,int[] row) {
        for(int x=0;x<row.length;x++){
            int r=pixels[offset]&255,g=pixels[offset+1]&255,b=pixels[offset+2]&255;
            int y=(r*54+g*183+b*19+128)>>8;
            row[x]=(y<<24)|(r<<16)|(g<<8)|b;
            offset+=4;
        }
    }
    static int strength(int iso,long ns){
        return studio.capture.PhotoPolicy.light(iso,ns);
    }
    public static int finish(byte[] pixels,int w,int h,int iso,long ns) {
        return finish(pixels,w,h,iso,ns,null);
    }
    public static int finish(byte[] pixels,int w,int h,int iso,long ns,TemporalColor history) {
        return finish(pixels,w,h,iso,ns,history,null);
    }
    public static int finish(byte[] pixels,int w,int h,int iso,long ns,TemporalColor history,String tag) {
        if(pixels==null || w<3 || h<3 || w>20000 || h>20000 ||
                pixels.length!=4L*w*h || iso<=0 || ns<=0)return 0;
        int level=strength(iso,ns);
        if(level==0)return 0;
        if(history!=null && !history.align(pixels,w,h))history=null;
        int[] lut=PORTRA_TAG.equals(tag)?PORTRA[level]:LIFT[level];
        int[] above=new int[w],row=new int[w],below=new int[w];
        load(pixels,0,row);
        System.arraycopy(row,0,above,0,w);
        int noise=studio.capture.PhotoPolicy.noise(iso,level);
        int threshold=noise==2?24:noise==1?18:12;
        for(int j=0;j<h;j++){
            int[] prior=history==null?null:history.line(j,w,h);
            if(j+1<h)load(pixels,(j+1)*w*4,below);
            else System.arraycopy(row,0,below,0,w);
            int offset=j*w*4;
            for(int x=0;x<w;x++,offset+=4){
                int p=row[x],y=p>>>24;
                if(y==0 || pixels[offset+3]!=(byte)255)continue;
                int r=(p>>16)&255,g=(p>>8)&255,b=p&255;
                if(y>=160){
                    int drop=Math.min(-lut[y],Math.min(r,Math.min(g,b)));
                    if(drop>0){
                        pixels[offset]=(byte)(r-drop);
                        pixels[offset+1]=(byte)(g-drop);
                        pixels[offset+2]=(byte)(b-drop);
                    }
                    continue;
                }
                int lift=lut[y]<0 ? Math.max(lut[y],-Math.min(r,Math.min(g,b)))
                        : Math.min(lut[y],255-Math.max(r,Math.max(g,b)));
                // Restrict filtering to smooth regions. Subtract the luma component
                // of the chroma correction so grain texture and edge contrast survive.
                if(x>0 && x+1<w && y<130 && level>=2) {
                    int a=above[x],d=below[x],l=row[x-1],q=row[x+1];
                    if(Math.abs((a>>>24)-y)<threshold && Math.abs((d>>>24)-y)<threshold
                            && Math.abs((l>>>24)-y)<threshold && Math.abs((q>>>24)-y)<threshold){
                        int dr=((a>>16)&255)+((d>>16)&255)+((l>>16)&255)+((q>>16)&255)-4*r;
                        int dg=((a>>8)&255)+((d>>8)&255)+((l>>8)&255)+((q>>8)&255)-4*g;
                        int db=(a&255)+(d&255)+(l&255)+(q&255)-4*b;
                        int dy=(dr*54+dg*183+db*19+128)>>8;
                        if(Math.max(Math.abs(dr-dy),Math.max(Math.abs(dg-dy),Math.abs(db-dy)))<72){
                            int yy=dy*((y<64 && noise>0)?2:1);
                            int aa=above[x-1],ab=above[x+1],ba=below[x-1],bb=below[x+1];
                            if(Math.abs((aa>>>24)-y)<threshold && Math.abs((ab>>>24)-y)<threshold
                                    && Math.abs((ba>>>24)-y)<threshold && Math.abs((bb>>>24)-y)<threshold){
                                int u=dr+((aa>>16)&255)+((ab>>16)&255)+((ba>>16)&255)+((bb>>16)&255)-4*r;
                                int v=dg+((aa>>8)&255)+((ab>>8)&255)+((ba>>8)&255)+((bb>>8)&255)-4*g;
                                int z=db+(aa&255)+(ab&255)+(ba&255)+(bb&255)-4*b;
                                int k=(u*54+v*183+z*19+128)>>8;
                                if(Math.max(Math.abs(u-k),Math.max(Math.abs(v-k),Math.abs(z-k)))<112) {
                                    // Eight-neighbor color average on smooth shadows. Keep luminance separate.
                                    if(noise>0 && y<100){dr=2*u;dg=2*v;db=2*z;dy=2*k;}
                                    else {dr+=u;dg+=v;db+=z;dy+=k;}
                                } else {dr*=3;dg*=3;db*=3;dy*=3;}
                            } else {dr*=3;dg*=3;db*=3;dy*=3;}
                            r+=(dr-dy+yy+8)>>4;
                            g+=(dg-dy+yy+8)>>4;
                            b+=(db-dy+yy+8)>>4;
                        }
                    }
                }
                if(prior!=null && y<112 && y>5){
                    int ref=prior[x];
                    int dr=((ref>>16)&255)-r,dg=((ref>>8)&255)-g,db=(ref&255)-b;
                    int dy=(54*dr+183*dg+19*db+128)>>8;
                    dr-=dy;dg-=dy;db-=dy;
                    int delta=Math.max(Math.abs(dy),Math.max(Math.abs(dr),Math.max(Math.abs(dg),Math.abs(db))));
                    int weight=Math.min(10,Math.min(15-delta,(112-y)>>2));
                    if(weight>0){
                        r+=(weight*dr+8)>>4;
                        g+=(weight*dg+8)>>4;
                        b+=(weight*db+8)>>4;
                        history.used++;
                    }
                }
                pixels[offset]=(byte)clamp(r+lift);
                pixels[offset+1]=(byte)clamp(g+lift);
                pixels[offset+2]=(byte)clamp(b+lift);
            }
            int[] old=above;above=row;row=below;below=old;
        }
        return level;
    }
}
