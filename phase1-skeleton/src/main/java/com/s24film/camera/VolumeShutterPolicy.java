package com.s24film.camera;

/** Physical-key ownership only; the activity's existing shutter action owns timer/busy rules. */
final class VolumeShutterPolicy {
    static final int VOLUME_UP = 24, VOLUME_DOWN = 25; // Android KeyEvent key codes
    static final int PASS = 0, CONSUME = 1, SHUTTER = 2;
    private int handledKeys;

    static boolean eligible(boolean enabled, boolean resumed, boolean cameraReady,
                            boolean photoMode, boolean settingsOpen) {
        return enabled && resumed && cameraReady && photoMode && !settingsOpen;
    }

    private static int mask(int keyCode) {
        return keyCode == VOLUME_UP ? 1 : keyCode == VOLUME_DOWN ? 2 : 0;
    }

    int down(int keyCode, int repeatCount, boolean unmodified, boolean eligible) {
        int bit = mask(keyCode);
        if (bit == 0) return PASS;
        if ((handledKeys & bit) != 0) return CONSUME; // Own this press through its matching release.
        if (!eligible || !unmodified || repeatCount != 0) return PASS;
        handledKeys |= bit;
        return SHUTTER;
    }

    boolean up(int keyCode) {
        int bit = mask(keyCode);
        boolean handled = (handledKeys & bit) != 0;
        handledKeys &= ~bit;
        return handled;
    }

    void reset() { handledKeys = 0; }
}
