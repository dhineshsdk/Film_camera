package studio;

import java.util.Arrays;

public final class FilmExposureTest {
    private static void require(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        FilmExposure meter=new FilmExposure();
        float[] z=new float[26];
        Arrays.fill(z,.04f);
        z[2]=.6f;z[25]=.04f;
        float target=.176f;
        for(int i=0;i<8;i++)require(meter.update(target,z,400,3000000)==target);
        z[8]=.51f;
        for(int i=0;i<6;i++)require(meter.update(target,z,400,33000000)==target);
        for(int i=0;i<2;i++)require(meter.update(target,z,400,3000000)==target);
        float protectedTarget=meter.update(target,z,400,3000000);
        require(meter.active() && protectedTarget>=target*.5f && protectedTarget<target*.6f);
        z[25]=.001f;
        for(int i=0;i<8;i++)require(meter.update(protectedTarget,z,400,1320000)==protectedTarget);
        Arrays.fill(z,.08f);
        for(int i=0;i<3;i++)require(meter.update(protectedTarget,z,400,3000000)==protectedTarget);
        require(meter.update(protectedTarget,z,400,3000000)==target && !meter.active());
        z[2]=z[8]=.56f;
        for(int i=0;i<3;i++)meter.update(target,z,400,3000000);
        require(meter.active() && meter.release(.101f)==.101f);
        // Equivalent scene exposure across film speeds, plus invalid sample recovery.
        for(int iso:new int[]{50,100,200,250,400,500,800,1600,3200}){
            long ns=1000000000L/iso;
            float auto=target;
            for(int i=0;i<3;i++)auto=meter.update(auto,z,iso,ns);
            require(auto<target && meter.amount()>0 && meter.amount()<=1);
            for(int i=0;i<4;i++)auto=meter.update(auto,null,iso,ns);
            require(auto==target && !meter.active() && meter.amount()==0);
        }
        byte[] rgb=new byte[13*17*4];
        int last=-1;
        for(int v=0;v<256;v++){
            Arrays.fill(rgb,(byte)v);
            for(int j=3;j<rgb.length;j+=4)rgb[j]=-1;
            FilmTone.finish(rgb,13,17,1);
            int out=rgb[0]&255;
            require(out>=last && (v!=0 || out==0) && (v!=255 || out==255));
            for(int i=0;i<rgb.length;i++)require((rgb[i]&255)==(i%4==3?255:out));
            last=out;
        }
        // Check every point of each fixed scene LUT, including lifted black bases.
        for(int base=0;base<256;base++){
            Arrays.fill(rgb,(byte)base);
            for(int i=3;i<rgb.length;i+=4)rgb[i]=-1;
            for(float amount:new float[]{.1f,.5f,.8f,1}){
                int[] lut=FilmTone.curve(rgb,13,17,amount);
                require(lut[0]==0 && lut[255]==255);
                for(int i=1;i<256;i++)require(lut[i]>=lut[i-1]);
                if(base>=34)require(lut[30]==30);
            }
        }
        // Mixed backlight histograms exercise shoulder occupancy at fixed median.
        byte[] mixed=new byte[13*16*4];
        for(int sky=0;sky<=7;sky++){
            for(int i=0;i<13*16;i++){
                Arrays.fill(mixed,i*4,i*4+3,(byte)(i<sky*13?222:45));
                mixed[i*4+3]=-1;
            }
            int[] curve=FilmTone.curve(mixed,13*16,1,1);
            for(int i=1;i<256;i++)require(curve[i]>=curve[i-1]);
            require(curve[0]==0 && curve[255]==255 && curve[45]>=76);
            if(sky>=2)require(curve[215]<200);
        }
        for(float bad:new float[]{Float.NaN,Float.POSITIVE_INFINITY,-.1f,1.1f}){
            z[25]=bad;
            for(int i=0;i<6;i++)require(meter.update(target,z,100,1000000)==target);
        }
        byte[] texture=new byte[100];
        Arrays.fill(texture,(byte)30);
        for(int j=3;j<texture.length;j+=4)texture[j]=-1;
        Arrays.fill(texture,48,51,(byte)12);
        FilmTone.finish(texture,5,5,1);
        require(texture[44]==39 && texture[48]==26);
        byte[] warm={60,40,30,-1,80,60,50,100};
        FilmTone.finish(warm,2,1,1);
        require(warm[0]>warm[1] && warm[1]>warm[2] && warm[2]>30 && warm[4]==80 && warm[7]==100);
        System.out.println("Film exposure metering, restoration, ramp, hue order and alpha passed");
    }
}
