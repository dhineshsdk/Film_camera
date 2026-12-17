package studio.checks;

import java.nio.ByteBuffer;
import java.util.Arrays;
import studio.capture.NeutralTone;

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
        System.out.println("Neutral tone, stride and chroma tests passed");
    }
}
