package studio.checks;
import studio.capture.JpegPayload;

import java.io.IOException;
import java.nio.ByteBuffer;

public final class JpegPayloadTest {
    private static ByteBuffer bytes(int... values){
        ByteBuffer b=ByteBuffer.allocate(values.length);
        for(int v:values)b.put((byte)v);
        return b.flip();
    }
    public static void main(String[] args) throws Exception {
        // APP thumbnail, stuffed byte, restart, second scan, EOI, stale bytes and another EOI.
        ByteBuffer src=bytes(23,255,216,255,225,0,4,255,217,255,218,0,2,9,255,0,255,210,
                255,218,0,2,8,255,217,42,255,217);
        src.position(1);
        ByteBuffer out=JpegPayload.primary(src);
        if(out.remaining()!=24 || src.position()!=1 || (out.get(23)&255)!=217)
            throw new AssertionError("wrong primary JPEG length");
        for(ByteBuffer bad:new ByteBuffer[]{bytes(),bytes(255,216,255,217),
                bytes(255,216,255,225,0,22),bytes(255,216,255,218,0,2,1,255)}){
            try{JpegPayload.primary(bad);throw new AssertionError("accepted invalid stream");}
            catch(IOException expected){}
        }
        System.out.println("JPEG boundary tests passed");
    }
}
