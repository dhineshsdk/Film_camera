package studio.capture;

/** Shared scene thresholds for automatic stills. Sensor time is in nanoseconds. */
public final class PhotoPolicy {
    public static int light(int iso,long ns){
        if(iso<=0 || ns<=0)return 0;
        double product=iso*(ns*1e-9);
        return product>=8?3:product>=4?2:product>=1.5?1:0;
    }
    public static int noise(int iso,int light){
        return light<1 || iso<250?0:iso>=800?2:1;
    }
    // Reserve a little extra headroom in dim interiors. Leave very dark scenes alone.
    public static float reserve(int level,int iso){
        if(iso>=1600)return 0;
        return level>=2?.25f:0;
    }
    public static float filmCeiling(int level,int iso){
        return .080f*(float)Math.pow(2,-reserve(level,iso));
    }
    // Hysteresis keeps exposure compensation from turning itself on and off.
    public static boolean backlit(int[] pixels,boolean active){
        int white=0,shadow=0;
        for(int p:pixels){
            int y=(54*((p>>>16)&255)+183*((p>>>8)&255)+19*(p&255))>>8;
            if(y>=(active?213:236))white++;
            if(y<95)shadow++;
        }
        return pixels.length>0 && white*1000>=pixels.length*(active?8:16)
                && shadow*100>=pixels.length*(active?8:15);
    }
    public static boolean reduce(int status,int batteryTenths){
        return status>=2 || batteryTenths>=405;
    }
    public static int idleSeconds(int status,int batteryTenths){
        return reduce(status,batteryTenths)?3:status>0 || batteryTenths>=375?10:15;
    }
}
