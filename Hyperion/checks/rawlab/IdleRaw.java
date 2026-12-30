package com.s24film.camera;

/** Request intervals for sustained idle; frame duration never replaces exposure time. */
final class IdleRaw {
    static long interval(long original,int stage,boolean sustained,boolean control){
        if(control || !sustained)return original;
        long min=stage>=2?166666667L:stage==1?125000000L:83333334L;
        return Math.max(original,min);
    }
    static boolean slow(boolean idle,boolean movie,boolean stack,boolean shutter){
        return idle && !movie && !stack && !shutter;
    }
}
