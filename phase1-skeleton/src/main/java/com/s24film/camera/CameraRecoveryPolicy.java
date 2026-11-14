package com.s24film.camera;

/** Three recovery attempts, replenished only by sustained frames or an explicit lens request. */
final class CameraRecoveryPolicy {
    private int attempts;
    private long healthySince = -1;
    synchronized void reset() { attempts = 0; healthySince = -1; }
    synchronized long nextDelay(long nowMs) {
        healthySince = -1;
        if (attempts >= 3) return -1;
        return 2000L << attempts++;
    }
    synchronized void frameReceived(long nowMs) {
        if (healthySince < 0) healthySince = nowMs;
        if (nowMs - healthySince >= 10_000) attempts = 0;
    }
    static long stallTimeout(long exposureNs, boolean receivedFrame) {
        long exposureMs = Math.max(0, exposureNs / 1_000_000L);
        return Math.max(receivedFrame ? 4500L : 9000L, exposureMs * 3 + 2000);
    }
}
