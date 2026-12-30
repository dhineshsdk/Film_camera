package studio.lab;

import java.nio.file.*;
import java.util.*;
import static studio.lab.FrameGate.Action.*;

public final class FrameGateTest {
    static int checks;
    static void expect(int want,int actual){
        if(want!=actual)throw new AssertionError("Check "+checks+" expected "+want+" got "+actual);
        checks++;
    }
    static void faults(){
        FrameGate g=new FrameGate(0);
        Object shortTag=g.tag(1);
        expect(DROP,g.decide(0,0,1,1L,new FrameGate(0).tag(1),1,400,5000000,400,5000000));
        expect(DROP,g.decide(0,0,1,1L,g.tag(2),1,400,5000000,400,5000000));
        expect(DROP,g.decide(0,0,1,1L,null,1,400,5000000,400,5000000));
        expect(DROP,g.decide(0,0,1,1L,shortTag,0,400,5000000,0,0));
        expect(WAIT,g.decide(1,0,1,null,null,0,0,0,0,0));
        expect(DROP,g.decide(FrameGate.METADATA_LIMIT,0,1,null,null,0,0,0,0,0));
        expect(DROP,g.decide(0,0,1,2L,null,0,400,5000000,0,0));
        expect(DROP,g.decide(0,0,1,1L,null,0,0,5000000,0,0));
        expect(DROP,g.decide(0,0,1,1L,shortTag,1,413,5000000,400,5000000));
        expect(DROP,g.decide(0,0,1,1L,shortTag,1,400,5170001,400,5000000));
        expect(RENDER,g.decide(0,0,2,2L,shortTag,1,412,5170000,400,5000000));
        expect(DROP,g.decide(0,0,2,2L,shortTag,1,400,5000000,400,5000000));
        expect(DROP,g.decide(0,0,1,1L,shortTag,1,400,5000000,400,5000000));
        expect(FALLBACK,g.decide(0,0,3,3L,shortTag,1,400,5000000,0,0));
        expect(FALLBACK,g.decide(0,0,3,3L,null,4,400,5000000,400,5000000));
        expect(RENDER,g.decide(1,0,3,3L,null,3,400,5000000,400,5000000));
        expect(FALLBACK,g.decide(FrameGate.LIMIT,0,4,4L,null,3,400,5000000,400,5000000));
    }
    // Legacy traces recorded exposure and timestamps but no request tags.
    // Reconstruct the tag from the expected slot, replay actual renderer inputs.
    static long replay(Path file)throws Exception{
        var lines=Files.readAllLines(file);
        long start=0,elapsed=0;
        int count=0,iso=0;
        long ns=0;
        FrameGate gate=null;
        for(String line:lines.subList(1,lines.size())){
            long[] r=Arrays.stream(line.split(",")).mapToLong(Long::parseLong).toArray();
            if(gate==null){start=r[0];gate=new FrameGate(start);}
            elapsed=r[0]-start;
            if(r[16]<0 || r[3]!=r[16])throw new AssertionError("Unresolved result "+file);
            expect(RENDER,gate.decide(r[0],r[0],r[2],r[2],gate.tag(count),count,(int)r[17],r[18],iso,ns));
            if(r[9]>count)expect(++count,(int)r[9]);
            iso=(int)r[13];ns=r[14];
        }
        expect(4,count);
        return elapsed;
    }
    public static void main(String[] args)throws Exception{
        faults();
        System.out.println(checks+" fault and boundary checks passed");
        int shots=0;
        long max=0;
        for(String dir:args)try(var files=Files.newDirectoryStream(Path.of(dir),"shot*.json")){
            for(Path f:files){
                if(!Files.readString(f).contains("\"stack\":2"))continue;
                max=Math.max(max,replay(f.resolveSibling(f.getFileName().toString().replace(".json",".csv"))));
                shots++;
            }
        }
        if(args.length>0 && shots==0)throw new AssertionError("No HDR recordings");
        System.out.println(shots+" HDR traces, "+(4*shots)+" merged inputs, longest callback span "+max/1e6+" ms");
    }
}
