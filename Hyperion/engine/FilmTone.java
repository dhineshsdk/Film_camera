package studio;

/** Luminance compensation after the selected film response. */
public final class FilmTone {
    private static final float[] CURVE=new float[256];
    static {
        // Fixed black and paper white. Open lower midtones without flattening the shoulder.
        int[] input={0,8,18,32,55,90,130,170,205,230,245,255};
        int[] output={0,15,47,73,90,113,140,167,194,219,238,255};
        for(int j=1;j<input.length;j++)for(int i=input[j-1];i<=input[j];i++){
            float t=(i-input[j-1])/(float)(input[j]-input[j-1]);
            CURVE[i]=output[j-1]+t*(output[j]-output[j-1]);
        }
    }
    static int clamp(int n){return Math.max(0,Math.min(255,n));}
    private static void readRow(byte[] pixels,int index,int[] luma){
        for(int i=0;i<luma.length;i++,index+=4)
            luma[i]=(54*(pixels[index]&255)+183*(pixels[index+1]&255)+19*(pixels[index+2]&255)+128)>>8;
    }

    // Choose the correction from exposure loss and the graded midtone distribution.
    // Sample a sparse grid on the save worker. Keep the profile's black and white points.
    static int[] curve(byte[] rgba,int w,int h,float amount){
        int[] histogram=new int[256];
        int count=0;
        for(int j=0;j<h;j+=13)for(int i=0;i<w;i+=13){
            int k=(j*w+i)*4;
            if(rgba[k+3]!=(byte)255)continue;
            histogram[(54*(rgba[k]&255)+183*(rgba[k+1]&255)+19*(rgba[k+2]&255)+128)>>8]++;
            count++;
        }
        int floor=0,seen=0;
        // A raised film base is part of the grade. Avoid treating this pedestal
        // as recoverable detail. Fade in the lift above the second percentile.
        while(floor<34 && (seen+=histogram[floor])*50<count)floor++;
        int anchor=Math.max(0,floor-4);
        int midpoint=0;
        seen=0;
        while(midpoint<255 && (seen+=histogram[midpoint])*2<count)midpoint++;
        float shadows=amount*Math.max(.25f,Math.min(1f,(156-midpoint)/72f));
        // Bright-area occupancy controls the shoulder. Keep the grade's
        // black and white endpoints and avoid opening an already bright scene.
        int bright=0;
        for(int i=195;i<256;i++)bright+=histogram[i];
        float sky=amount*Math.min(1f,Math.max(0,180-midpoint)/65f)*Math.min(1f,bright*8f/Math.max(count,1));
        float room=shadows*Math.min(1f,Math.max(0,95-midpoint)/55f);
        int[] lut=new int[256];
        for(int v=0;v<256;v++){
            float delta=CURVE[v]-v;
            float toe=Math.min(1f,Math.max(0,v-anchor)/22f);
            float lift=room*toe*Math.max(0,1-Math.abs(v-45)/90f)*10;
            float shoulder=sky*Math.max(0,Math.min((v-150)/65f,(255-v)/40f))*10;
            lut[v]=v+Math.round(delta*(delta>0?shadows*toe:amount)+lift-shoulder);
        }
        return lut;
    }

    public static void finish(byte[] rgba,int w,int h,float amount){
        if(rgba==null || w<1 || h<1 || w>20000 || h>20000 || rgba.length!=4L*w*h
                || !(amount>0) || amount>1)return;
        int[] lut=curve(rgba,w,h,amount);
        int weight=Math.round(amount*256);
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
                int v=row[i],out=lut[v];
                if(i>0 && i+1<w && v<70){
                    int l=row[i-1],right=row[i+1],u=prev[i],d=next[i];
                    int low=Math.min(Math.min(l,right),Math.min(u,d));
                    int high=Math.max(Math.max(l,right),Math.max(u,d));
                    if(high-low<=12){
                        int local=(l+right+u+d+2)>>2;
                        int delta=v-local;
                        if(Math.abs(delta)<=24){
                            int grain=Math.max(-8,Math.min(8,delta));
                            int limited=(lut[v]+3*(lut[local]+grain)+2)>>2;
                            out+=((limited-out)*weight+128)>>8;
                        }
                    }
                }
                // Scale color differences around luminance. Keep the native
                // stock's warm/cool balance, with a small boost in pale foliage.
                int gain=256+Math.min(65,Math.max(0,out-v)*2);
                if(v>150)gain+=Math.min(48,Math.min(v-150,255-v))*weight>>8;
                rgba[k]=(byte)clamp(out+(((r-v)*gain+128)>>8));
                rgba[k+1]=(byte)clamp(out+(((g-v)*gain+128)>>8));
                rgba[k+2]=(byte)clamp(out+(((b-v)*gain+128)>>8));
            }
            int[] temp=prev;prev=row;row=next;next=temp;
        }
    }
}
