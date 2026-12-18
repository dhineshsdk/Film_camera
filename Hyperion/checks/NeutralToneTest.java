package studio.checks;

import java.nio.ByteBuffer;
import java.util.Arrays;
import studio.capture.NeutralTone;
import studio.capture.StillFusion;
import studio.capture.PhotoPolicy;

public class NeutralToneTest {
    static void check(boolean condition){if(!condition)throw new AssertionError();}
    public static void main(String[] args){
        check(PhotoPolicy.light(100,1000000)==0 && PhotoPolicy.light(400,30000000)==3);
        check(PhotoPolicy.noise(100,3)==0 && PhotoPolicy.noise(800,2)==2);
        check(PhotoPolicy.reserve(3,1600)==0 && PhotoPolicy.reserve(0,100)==0);
        check(PhotoPolicy.filmCeiling(3,400)>.067 && PhotoPolicy.filmCeiling(3,400)<.068);
        check(!PhotoPolicy.reduce(1,404) && PhotoPolicy.reduce(2,350) && PhotoPolicy.reduce(0,405));
        check(PhotoPolicy.idleSeconds(0,350)>PhotoPolicy.idleSeconds(1,380));
        for(int iso:new int[]{100,300,500,900}){
            int prev=-1;
            for(int y=0;y<256;y++){
                byte[] frame=new byte[96];
                Arrays.fill(frame,(byte)y);
                NeutralTone.adaptive(frame,null,8,8,false,iso,10000000L);
                int next=frame[27]&255;
                check(next>=prev && (y!=0 || next==0) && (y!=255 || next==255));
                prev=next;
            }
        }
        check(NeutralTone.tone(0)==0 && NeutralTone.tone(255)==255);
        for(int i=1;i<256;i++)check(NeutralTone.tone(i)>=NeutralTone.tone(i-1));
        check(NeutralTone.tone(40)>40 && NeutralTone.tone(220)<220);
        byte[] n=new byte[12];
        ByteBuffer y=ByteBuffer.wrap(new byte[]{0,1,2,3,4,0,5,6,7,8});
        y.position(1);
        NeutralTone.pack(n,4,2,0,y,5,1);
        check(y.position()==1);
        NeutralTone.pack(n,4,2,1,ByteBuffer.wrap(new byte[]{10,0,12}),4,2);
        NeutralTone.pack(n,4,2,2,ByteBuffer.wrap(new byte[]{9,11}),2,1);
        for(int i=0;i<n.length;i++)check(n[i]==i+1);
        try{NeutralTone.pack(n,4,2,0,y,6,1);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
        n=new byte[96];
        Arrays.fill(n,(byte)100);
        n[74]=106;n[75]=125;
        NeutralTone.apply(n,8,8);
        check(n[24]==NeutralTone.tone(100) && n[74]==103 && n[75]==125);
        Arrays.fill(n,(byte)50);
        n[74]=56;n[75]=89;
        byte[] result=new byte[96];
        NeutralTone.adaptive(n,result,8,8,true,500,30000000);
        check(result[74]==51 && result[75]==89 && n[74]==56);
        NeutralTone.adaptive(n,result,8,8,true,100,1000000);
        check(result[74]==56 && result[75]==89);
        byte[] a=new byte[16*8*3/2];
        Arrays.fill(a,(byte)100);
        byte[] b=a.clone(),c=a.clone();
        b[0]=106;c[0]=103;
        b[128]=104;c[128]=105;
        b[10]=50;b[11]=105;c[11]=104;
        b[136]=104;c[136]=105;
        check(StillFusion.merge(a,b,c,16,8)==50);
        check(a[0]==103 && a[128]==103 && a[10]==100 && a[11]==100 && a[136]==100);
        Arrays.fill(a,(byte)90);
        for(int i=0;i<8;i++)Arrays.fill(a,16*i+8,16*i+16,(byte)115);
        NeutralTone.apply(a,16,8,true);
        check(a[67]==NeutralTone.tone(90) && a[71]<NeutralTone.tone(90));
        check((a[72]&255)>NeutralTone.tone(115) && (a[72]&255)<=NeutralTone.tone(115)+12);
        int w=258,h=194;
        byte[] src=new byte[w*h*3/2];
        new java.util.Random(823).nextBytes(src);
        for(int[] d:new int[][]{{0,0},{-24,24},{23,-17},{-1,3},{6,-8}}){
            byte[] shifted=new byte[src.length];
            for(int row=0;row<h;row++)for(int x=0;x<w;x++){
                int i=x+d[0],j=row+d[1];
                if(i>=0 && i<w && j>=0 && j<h)shifted[j*w+i]=src[row*w+x];
            }
            check(Arrays.equals(d,StillFusion.shift(src,shifted,w,h)));
            check(StillFusion.merge(src.clone(),shifted,shifted,w,h)>65);
        }
        check(Arrays.equals(new int[]{0,0},StillFusion.shift(new byte[src.length],src,w,h)));
        // Preserve low-contrast texture when two neighbors soften a ridge.
        byte[] ridge=new byte[96];
        Arrays.fill(ridge,(byte)100);
        ridge[27]=116;
        byte[] soft=ridge.clone();
        soft[27]=108;
        check(StillFusion.merge(ridge,soft,soft,8,8)==100);
        check(ridge[27]==114 && ridge[26]==100);
        // Alternating brightness above base saturation should become distinguishable.
        byte[] white=new byte[96],shorter=new byte[96],work=new byte[96];
        Arrays.fill(white,(byte)255);
        for(int i=0;i<64;i++)shorter[i]=(byte)(i%2==0?150:210);
        check(studio.capture.HighlightFusion.recover(white,shorter,work,8,8)==64);
        check((white[0]&255)<(white[1]&255) && (white[64]&255)==231);
        int[] meter=new int[1000];
        Arrays.fill(meter,0x505050);
        check(!PhotoPolicy.backlit(meter,false));
        byte[] ramp=new byte[256];
        for(int i=0;i<256;i++)ramp[i]=(byte)i;
        studio.capture.HighlightFusion.liftShadows(ramp,256);
        check(ramp[0]==0 && ramp[58]==69);
        for(int i=1;i<256;i++){
            check((ramp[i]&255)>=(ramp[i-1]&255));
            if(i>=146)check((ramp[i]&255)==i);
        }
        Arrays.fill(meter,0,20,0xfafafa);
        check(PhotoPolicy.backlit(meter,false));
        Arrays.fill(meter,0,20,0xdcdcdc);
        check(PhotoPolicy.backlit(meter,true) && !PhotoPolicy.backlit(meter,false));
        Arrays.fill(meter,0xffffff);
        check(!PhotoPolicy.backlit(meter,false));
        Arrays.fill(white,(byte)90);
        check(studio.capture.HighlightFusion.recover(white,shorter,work,8,8)==0);
        check(white[0]==90);
        Arrays.fill(white,(byte)50);
        white[27]=55;
        NeutralTone.adaptive(white,work,8,8,true,500,30000000L);
        check((work[27]&255)<NeutralTone.tone(55) && (work[27]&255)>NeutralTone.tone(50));
        for(boolean detail:new boolean[]{true,false}){
            byte[] serial=src.clone(),parallel=new byte[src.length];
            NeutralTone.apply(serial,w,h,detail);
            NeutralTone.render(src,parallel,w,h,detail);
            check(Arrays.equals(serial,parallel));
        }
        System.out.println("Alignment, parallel output, stride, motion rejection, detail and chroma tests passed");
    }
}
