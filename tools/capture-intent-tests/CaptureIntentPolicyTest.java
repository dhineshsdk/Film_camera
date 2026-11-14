package com.s24film.camera;

public final class CaptureIntentPolicyTest {
    private static int checks;
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    private static CaptureIntentPolicy.Exposure choose(double product, int iso, boolean freeze) {
        return CaptureIntentPolicy.chooseConventional(product, iso, 25, 3200,
            85000, 33333333, 16666667, new int[]{100, 400, 800, 1600, 3200},
            new int[]{25, 50}, 250000, freeze);
    }
    private static void exposure(double product, int fixedIso, boolean freeze, int iso, long shutter) {
        CaptureIntentPolicy.Exposure got = choose(product, fixedIso, freeze);
        check(got.iso == iso && got.shutterNs == shutter,
            "Unexpected exposure for ISO-seconds=" + product + " freeze=" + freeze
            + ": " + got.iso + "/" + got.shutterNs);
    }
    public static void main(String[] args) {
        check(CaptureIntentPolicy.freezeActive(true, true, false, 0, 0), "Photo Freeze unavailable");
        check(!CaptureIntentPolicy.freezeActive(false, true, false, 0, 0), "Natural changed intent");
        check(!CaptureIntentPolicy.freezeActive(true, false, false, 0, 0), "PRO changed by Freeze");
        check(!CaptureIntentPolicy.freezeActive(true, true, true, 0, 0), "Video changed by Freeze");
        check(!CaptureIntentPolicy.freezeActive(true, true, false, 100000000, 0), "Manual shutter capped");
        for (int mode = 1; mode <= 5; mode++)
            check(!CaptureIntentPolicy.freezeActive(true, true, false, 0, mode), "Explicit stack overridden");
        check(CaptureIntentPolicy.automaticCap(66666667, 85000, 100000000, true) == 8000000, "Film cap");
        check(CaptureIntentPolicy.automaticCap(33333333, 85000, 33333333, true) == 8000000, "Conventional cap");
        check(CaptureIntentPolicy.automaticCap(4000000, 85000, 33333333, true) == 4000000, "Faster natural cap slowed down");
        check(CaptureIntentPolicy.automaticCap(66666667, 12000000, 100000000, true) == 12000000, "Impossible hardware minimum requested");
        check(CaptureIntentPolicy.automaticCap(66666667, 85000, 4000000, true) == 4000000, "Hardware maximum exceeded");
        check(CaptureIntentPolicy.automaticCap(66666667, 85000, 100000000, false) == 66666667, "Natural film limit changed");
        for (boolean night : new boolean[]{false, true}) {
            for (boolean autoMerge : new boolean[]{false, true}) {
                boolean allowed = CaptureIntentPolicy.automaticStackAllowed(true, false, 0);
                check(!(allowed && night), "Night slow still/burst defeated Freeze");
                check(!(allowed && autoMerge), "Auto merge defeated Freeze");
            }
        }
        check(CaptureIntentPolicy.automaticStackAllowed(false, false, 0), "Natural auto night/merge disabled");
        check(!CaptureIntentPolicy.automaticStackAllowed(false, true, 0), "Video auto stack enabled");
        check(!CaptureIntentPolicy.automaticStackAllowed(false, false, 2), "Manual HDR promoted to automatic stack");

        for (double invalid : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
            check(CaptureIntentPolicy.usableExposure(invalid, 100, 10000000) == 1.0, "Invalid meter did not use current exposure");
        check(CaptureIntentPolicy.usableExposure(2.5, 100, 10000000) == 2.5, "Valid meter exposure replaced");
        check(CaptureIntentPolicy.usableExposure(Double.NaN, 0, 10000000) == 0, "Missing ISO accepted as fallback");
        check(CaptureIntentPolicy.usableExposure(0, 100, 0) == 0, "Missing shutter accepted as fallback");

        // Fixed expected outputs of the original Natural policy: low light, target boundary,
        // bright sub-sweet ISO, manual ISO and hardware clamps. No policy change in Natural.
        exposure(0.5, 0, false, 100, 5000000);
        exposure(1.5, 0, false, 100, 15000000);
        exposure(2, 0, false, 400, 5000000);
        exposure(5, 0, false, 400, 12500000);
        exposure(160, 0, false, 3200, 33333333);
        exposure(0.01, 0, false, 25, 400000);
        exposure(0.001, 0, false, 50, 85000);
        exposure(5, 200, false, 200, 25000000);
        exposure(5, 9999, false, 3200, 1562500);
        exposure(0.8, 0, true, 100, 8000000);
        exposure(0.5, 0, true, 100, 5000000);
        exposure(1.5, 0, true, 400, 3750000);
        exposure(5, 0, true, 800, 6250000);
        exposure(160, 0, true, 3200, 8000000);
        exposure(5, 200, true, 200, 8000000); // fixed ISO stays fixed; shadows may darken.
        for (double product : new double[]{0.001, 0.01, 0.5, 1.5, 2, 5, 40, 160}) {
            CaptureIntentPolicy.Exposure got = choose(product, 0, true);
            check(got.shutterNs >= 85000 && got.shutterNs <= 8000000, "Freeze exceeded sensor/cap");
        }
        CaptureIntentPolicy.Exposure limited = CaptureIntentPolicy.chooseConventional(5, 200, 25, 3200,
            12000000, 33333333, 16666667, new int[]{100, 400, 3200}, new int[0], 250000, true);
        check(limited.shutterNs == 12000000 && limited.iso == 200, "Sensor minimum/fixed ISO not honored");
        System.out.println("Capture intent checks passed: " + checks);
    }
}
