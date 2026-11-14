package com.s24film.camera;

/** User-selected Photo intent, not a motion detector. No Android or renderer dependencies. */
final class CaptureIntentPolicy {
    static final long FREEZE_SHUTTER_NS = 8_000_000L; // approximately 1/125 s
    private CaptureIntentPolicy() {}

    static boolean freezeActive(boolean requested, boolean photoMode, boolean videoMode,
                                long manualShutterNs, int explicitStackMode) {
        return requested && photoMode && !videoMode && manualShutterNs == 0 && explicitStackMode == 0;
    }

    static long automaticCap(long naturalCapNs, long hardwareMinNs, long hardwareMaxNs, boolean freeze) {
        long cap = Math.max(hardwareMinNs, Math.min(naturalCapNs, hardwareMaxNs));
        return freeze ? Math.max(hardwareMinNs, Math.min(cap, FREEZE_SHUTTER_NS)) : cap;
    }

    static boolean automaticStackAllowed(boolean freeze, boolean videoMode, int explicitStackMode) {
        return !freeze && !videoMode && explicitStackMode == 0;
    }

    static double usableExposure(double desired, int fallbackIso, long fallbackShutterNs) {
        if (Double.isFinite(desired) && desired > 0) return desired;
        return fallbackIso > 0 && fallbackShutterNs > 0 ? fallbackIso * (fallbackShutterNs * 1e-9) : 0;
    }

    static final class Exposure {
        final int iso;
        final long shutterNs;
        Exposure(int iso, long shutterNs) { this.iso = iso; this.shutterNs = shutterNs; }
    }

    /** Existing clean-ISO ladder policy, with a shorter automatic target and cap for Freeze. */
    static Exposure chooseConventional(double isoSeconds, int manualIso, int deviceMinIso, int deviceMaxIso,
                                      long minShutterNs, long maxShutterNs, long naturalTargetNs,
                                      int[] isoLadder, int[] subSweetLadder, long subSweetThresholdNs,
                                      boolean freeze) {
        long cap = automaticCap(maxShutterNs, minShutterNs, maxShutterNs, freeze);
        long target = freeze ? Math.min(naturalTargetNs, cap) : naturalTargetNs;
        if (manualIso > 0) {
            int iso = Math.max(deviceMinIso, Math.min(deviceMaxIso, manualIso));
            long t = Math.max(minShutterNs, Math.min(cap, (long) (isoSeconds / iso * 1e9)));
            return new Exposure(iso, t);
        }
        int iso = isoLadder[isoLadder.length - 1];
        long t = (long) (isoSeconds / iso * 1e9);
        for (int candidate : isoLadder) {
            long tc = (long) (isoSeconds / candidate * 1e9);
            if (tc <= target) {
                iso = candidate;
                t = tc;
                break;
            }
        }
        if (iso == isoLadder[0] && t < subSweetThresholdNs) {
            for (int candidate : subSweetLadder) {
                iso = candidate;
                t = (long) (isoSeconds / candidate * 1e9);
                if (t >= subSweetThresholdNs) break;
            }
        }
        return new Exposure(iso, Math.max(minShutterNs, Math.min(cap, t)));
    }
}
