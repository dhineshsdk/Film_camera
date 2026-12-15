package com.s24film.camera;

/** Preview limits only. Time is monotonic milliseconds. No sensor or encoder controls. */
final class PreviewBudget {
    private static final int[] BURST = {3,2,1,1};
    private static final long[] SCOPE_MS = {240,320,500,750};
    private static final long[] DEPTH_MS = {66,140,260,450};
    private static final long[] IDLE_MS = {12000,7000,4500,3000};
    private int stage;
    private long coolingSince = -1;
    private long lastForecast = -1;
    private float forecast = Float.NaN;
    int burst, stride;
    long scopeMs, depthNs;

    void sampleForecast(long now, float value) {
        if (Float.isFinite(value) && value >= 0) {
            lastForecast = now;
            forecast = value;
        }
    }

    float forecastAt(long now) {
        return lastForecast >= 0 && now - lastForecast <= 15000 ? forecast : Float.NaN;
    }

    int update(long now, int status, float battery, int mode, boolean idleAllowed, long idleMs) {
        float heat = forecastAt(now);
        // Preserve the existing battery and OS thresholds. Enter severe at Android's 1.0.
        int target = status >= 3 || heat >= 1f || battery >= 43f ? 3
                : status >= 2 || heat >= .90f || battery >= 39.5f ? 2
                : status >= 1 || heat >= .76f || battery >= 37.5f ? 1 : 0;
        if (target >= stage) {
            stage = target;
            coolingSince = -1;
        } else if (status < 0 && !Float.isFinite(heat) && !(battery > 0)) {
            coolingSince = -1;
        } else if (coolingSince < 0) {
            coolingSince = now;
        } else if (now - coolingSince >= 15000) {
            stage--;
            coolingSince = stage > target ? now : -1;
        }

        // Apex is a preference, never an exemption from thermal pressure.
        boolean apex = mode == 1 && stage == 0;
        boolean eco = mode == 2;
        burst = eco ? 1 : apex ? 4 : BURST[stage];
        scopeMs = apex ? 200 : Math.max(eco ? 450 : 0, SCOPE_MS[stage]);
        depthNs = (apex ? 55 : Math.max(eco ? 140 : 0, DEPTH_MS[stage])) * 1000000L;
        long delay = Math.min(eco ? 15000 : Long.MAX_VALUE, IDLE_MS[stage]);
        stride = !apex && idleAllowed && idleMs >= delay ? 2 : 1;
        return stage;
    }

    void pause() { coolingSince = -1; }
}
