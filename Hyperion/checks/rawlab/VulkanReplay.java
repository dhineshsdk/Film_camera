package studio.lab;

import java.nio.*;
import java.nio.file.*;
import java.util.*;

// Only compile in the isolated desktop test directory.
class Bracket {
    static native void probe(ByteBuffer data,int[] summary);
}
public class VulkanReplay {
    public static void main(String[] args)throws Exception{
        System.loadLibrary("transport");
        if(args.length==0)throw new IllegalArgumentException("Expected recorded RAW files");
        for(String arg:args){
            byte[] raw=Files.readAllBytes(Path.of(arg));
            ByteBuffer buf=ByteBuffer.allocateDirect(raw.length);
            buf.put(raw).flip();
            int[] result=new int[11];
            Bracket.probe(buf,result);
            System.out.println(raw.length+" bytes: "+Arrays.toString(result));
            if(result[0]!=10 || result[1]!=0 || result[8]!=0 || !buf.equals(ByteBuffer.wrap(raw)))
                throw new AssertionError("Vulkan staging replay failed");
        }
    }
}
