package studio.capture;

import java.io.IOException;
import java.nio.ByteBuffer;

/** The camera may expose an entire reused allocation. Export only the primary SDR JPEG. */
public final class JpegPayload {
    public static ByteBuffer primary(ByteBuffer input) throws IOException {
        ByteBuffer b=input.slice();
        if(b.remaining()<4 || b.getShort()!=(short)0xffd8)throw new IOException("Missing SOI");
        boolean scan=false,seenScan=false;
        while(b.hasRemaining()){
            // Scan entropy data a word at a time. A marker always starts with
            // FF, so look for any zero byte in the complemented word. A hit
            // still goes through the normal marker and byte-stuffing checks.
            if(scan && b.remaining()>=8){
                long word=~b.getLong(b.position());
                if(((word-0x0101010101010101L)&~word&0x8080808080808080L)==0){
                    b.position(b.position()+8);
                    continue;
                }
            }
            if((b.get()&255)!=255){
                if(scan)continue;
                throw new IOException("Missing marker");
            }
            int marker;
            do{
                if(!b.hasRemaining())throw new IOException("Truncated marker");
                marker=b.get()&255;
            }while(marker==255);
            if(scan && (marker==0 || (marker>=0xd0 && marker<=0xd7)))continue;
            if(marker==0xd9 && seenScan)return b.flip();
            if(marker==0 || marker==0xd8 || marker==0xd9 || b.remaining()<2)
                throw new IOException("Invalid JPEG");
            // Skip APP segments including embedded thumbnails and their EOI markers.
            int len=(b.getShort()&65535)-2;
            if(len<0 || len>b.remaining())throw new IOException("Invalid segment length");
            b.position(b.position()+len);
            scan=marker==0xda;
            seenScan|=scan;
        }
        throw new IOException("No EOI");
    }
}
