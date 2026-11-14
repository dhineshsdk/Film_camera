package com.s24film.camera;

public final class VolumeShutterPolicyTest {
    private static int checks;
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        check(VolumeShutterPolicy.eligible(true, true, true, true, false), "Ready Photo/PRO unavailable");
        check(!VolumeShutterPolicy.eligible(false, true, true, true, false), "Disabled setting intercepted keys");
        check(!VolumeShutterPolicy.eligible(true, false, true, true, false), "Paused app intercepted keys");
        check(!VolumeShutterPolicy.eligible(true, true, false, true, false), "Missing/invalid camera surface accepted");
        check(!VolumeShutterPolicy.eligible(true, true, true, false, false), "Video intercepted volume");
        check(!VolumeShutterPolicy.eligible(true, true, true, true, true), "Open settings intercepted volume");
        for (int key : new int[]{VolumeShutterPolicy.VOLUME_UP, VolumeShutterPolicy.VOLUME_DOWN}) {
            VolumeShutterPolicy keys = new VolumeShutterPolicy();
            check(!keys.up(key), "Unowned key-up consumed");
            check(keys.down(key, 0, true, true) == VolumeShutterPolicy.SHUTTER, "Initial press did not fire");
            for (int repeat = 1; repeat <= 20; repeat++)
                check(keys.down(key, repeat, true, true) == VolumeShutterPolicy.CONSUME, "Held key fired or changed volume");
            check(keys.down(key, 0, true, true) == VolumeShutterPolicy.CONSUME, "Duplicate initial down fired twice");
            check(keys.up(key), "Matching key-up not consumed");
            check(!keys.up(key), "Extra release consumed");
            check(keys.down(key, 1, true, true) == VolumeShutterPolicy.PASS, "Unowned repeat initiated capture");
            check(!keys.up(key), "Unowned repeat caused release ownership");
            check(keys.down(key, 0, false, true) == VolumeShutterPolicy.PASS, "Modified press initiated capture");
            check(!keys.up(key), "Modified key release consumed");
            check(keys.down(key, 0, true, false) == VolumeShutterPolicy.PASS, "Inactive press initiated capture");
            check(keys.down(key, 2, true, true) == VolumeShutterPolicy.PASS, "Hold begun in Video/settings became shutter");
            check(!keys.up(key), "Inactive hold release consumed");
            check(keys.down(key, 0, true, true) == VolumeShutterPolicy.SHUTTER, "Next physical press did not fire");
            check(keys.down(key, 1, true, false) == VolumeShutterPolicy.CONSUME, "Mode change retriggered owned press");
            check(keys.up(key), "Owned release lost after mode change");
            check(keys.down(key, 0, true, true) == VolumeShutterPolicy.SHUTTER, "Press before pause unavailable");
            keys.reset();
            check(!keys.up(key), "Pause kept stale key ownership");
            check(keys.down(key, 1, true, true) == VolumeShutterPolicy.PASS, "Hold across pause fired on resume");
            check(keys.down(key, 0, true, true) == VolumeShutterPolicy.SHUTTER, "Fresh press after pause unavailable");
        }
        VolumeShutterPolicy keys = new VolumeShutterPolicy();
        check(keys.down(66, 0, true, true) == VolumeShutterPolicy.PASS, "Non-volume key intercepted");
        check(!keys.up(66), "Non-volume key release intercepted");
        check(keys.down(24, 0, true, true) == VolumeShutterPolicy.SHUTTER, "Up press unavailable");
        check(keys.down(25, 0, true, true) == VolumeShutterPolicy.SHUTTER, "Down press interfered with up");
        check(keys.up(24) && keys.up(25), "Independent releases not owned");
        System.out.println("Volume shutter checks passed: " + checks);
    }
}
