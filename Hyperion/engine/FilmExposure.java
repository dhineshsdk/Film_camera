package studio;

/** Camera-thread RAW metering. The scene owns the exposure, independent of film choice. */
final class FilmExposure {
    private int enter,exit,missing;
    private float original,applied;
    private float invalid(float current){
        enter=0;
        return ++missing>=4?release(current):current;
    }
    float amount(){
        if(!active())return 0;
        // Normalize log exposure loss to a full correction at 1.25 stops.
        return (float)Math.min(1,Math.log(original/applied)/Math.log(2)/1.25);
    }
    boolean active(){return applied>0;}
    void clear(){original=applied=0;enter=exit=missing=0;}
    float release(float current){
        float restore=active() && current==applied?original:current;
        clear();
        return restore;
    }
    // Run on the camera thread. Never restore a value changed by another control.
    float update(float current,float[] zones,int iso,long ns){
        if(active() && current!=applied)clear();
        if(zones==null || zones.length<26 || !Float.isFinite(current) || !(current>0)
                || !(zones[25]>=0 && zones[25]<=1) || iso<=0 || ns<=0)return invalid(current);
        float high=0,next=0;
        int low=0;
        for(int i=0;i<25;i++){
            float v=zones[i];
            if(!Float.isFinite(v) || v<0)return invalid(current);
            if(v>high){next=high;high=v;}else if(v>next)next=v;
        }
        for(int i=0;i<25;i++)if(zones[i]>0 && zones[i]*6<next)low++;
        missing=0;
        double exposure=iso*(ns/1e9);
        if(active()){
            // The highlight fraction itself drops once protected. Use contrast to
            // hold the setting, and require multiple samples to leave it.
            if(exposure>4 || next<.10f || low<3){
                if(++exit>=4)return release(current);
            }else exit=0;
            return current;
        }
        if(exposure<3.5 && current>.092f && current<.45f && low>=5 && next>.29f && zones[25]>.009f){
            if(++enter>=3){
                original=current;
                // Aim near the useful midrange of the RAW meter. Cap the pull at about one stop to retain texture in steep film toes.
                applied=Math.max(current*.51f,Math.min(.078f,Math.max(.064f,current*.205f/next)));
                enter=exit=missing=0;
                return applied;
            }
        }else enter=0;
        return current;
    }

}
