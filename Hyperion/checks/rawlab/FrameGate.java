package studio.lab;

/** One decision per pending RAW buffer. No Android dependencies. */
final class FrameGate {
    static final class Action {
        static final int WAIT=0, DROP=1, RENDER=2, FALLBACK=3;
    }

    static final long LIMIT=1_500_000_000L, METADATA_LIMIT=120_000_000L;
    private final Object[] tags={null,new Object(),new Object(),new Object()};
    private final long start;
    private long last;
    FrameGate(long start){this.start=start;}
    Object tag(int phase){return tags[phase];}
    boolean expired(long now){return now-start>=LIMIT;}

    int decide(long now,long acquired,long stamp,Long metadataStamp,Object tag,
                  int phase,int iso,long ns,int targetIso,long targetNs){
        if(expired(now) || phase<0 || phase>3)return Action.FALLBACK;
        if(stamp<=last)return Action.DROP;
        if(metadataStamp==null)return now-acquired<METADATA_LIMIT?Action.WAIT:Action.DROP;
        if(metadataStamp!=stamp || iso<=0 || ns<=0)return Action.DROP;
        if(tag!=tags[phase] && !(phase==3 && tag==null))return Action.DROP;
        // The engine establishes its base from phase zero. Later targets are explicit.
        if(phase>0){
            if(targetIso<=0 || targetNs<=0)return Action.FALLBACK;
            if(Math.abs(ns-targetNs)>targetNs*.03+20000 ||
               Math.abs(iso-targetIso)>Math.max(2,targetIso/33))return Action.DROP;
        }
        last=stamp;
        return Action.RENDER;
    }
}
