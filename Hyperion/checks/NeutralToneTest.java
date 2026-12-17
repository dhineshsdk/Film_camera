package studio.checks;

import java.nio.ByteBuffer;
import java.util.Arrays;
import studio.capture.NeutralTone;
import studio.capture.StillFusion;

public class NeutralToneTest {
    static void check(boolean condition){if(!condition)throw new AssertionError();}
    public static void main(String[] args){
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
        System.out.println("Neutral tone, stride, motion rejection, detail and chroma tests passed");
    }
}
