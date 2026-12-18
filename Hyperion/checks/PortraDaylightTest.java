package studio;

import java.util.Arrays;

public final class PortraDaylightTest {
    private static void require(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        PortraDaylight meter=new PortraDaylight();
        float[] z=new float[26];
        Arrays.fill(z,.04f);
        z[2]=.6f;z[25]=.04f;
        float target=.176f;
        for(int i=0;i<8;i++)require(meter.update(target,z,400,3000000)==target);
        z[8]=.51f;
        for(int i=0;i<6;i++)require(meter.update(target,z,400,33000000)==target);
        for(int i=0;i<2;i++)require(meter.update(target,z,400,3000000)==target);
        float protectedTarget=meter.update(target,z,400,3000000);
        require(meter.active() && protectedTarget>.065f && protectedTarget<.08f);
        z[25]=.001f;
        for(int i=0;i<8;i++)require(meter.update(protectedTarget,z,400,1320000)==protectedTarget);
        Arrays.fill(z,.08f);
        for(int i=0;i<3;i++)require(meter.update(protectedTarget,z,400,3000000)==protectedTarget);
        require(meter.update(protectedTarget,z,400,3000000)==target && !meter.active());
        z[2]=z[8]=.56f;
        for(int i=0;i<3;i++)meter.update(target,z,400,3000000);
        require(meter.active() && meter.release(.101f)==.101f);
        byte[] rgb=new byte[13*17*4];
        int last=-1;
        for(int v=0;v<256;v++){
            Arrays.fill(rgb,(byte)v);
            for(int j=3;j<rgb.length;j+=4)rgb[j]=-1;
            PortraDaylight.finish(rgb,13,17);
            int out=rgb[0]&255;
            require(out>=last && (v!=0 || out==0) && (v!=255 || out==255));
            for(int i=0;i<rgb.length;i++)require((rgb[i]&255)==(i%4==3?255:out));
            last=out;
        }
        byte[] texture=new byte[100];
        Arrays.fill(texture,(byte)30);
        for(int j=3;j<texture.length;j+=4)texture[j]=-1;
        Arrays.fill(texture,48,51,(byte)12);
        PortraDaylight.finish(texture,5,5);
        require(texture[48]>45 && texture[48]<texture[44]);
        byte[] warm={60,40,30,-1,80,60,50,100};
        PortraDaylight.finish(warm,2,1);
        require(warm[0]>warm[1] && warm[1]>warm[2] && warm[2]>30 && warm[4]==80 && warm[7]==100);
        System.out.println("Portra daylight metering, restoration, ramp, hue order and alpha passed");
    }
}
