package com.s24film.camera;

public final class VideoTrimPlanTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    private static void rejected(Runnable action) {
        boolean rejected = false;
        try { action.run(); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "Invalid range accepted");
    }
    public static void main(String[] args) {
        long second = 1000000;
        long[] syncs = {0, second, 2 * second, 3 * second};
        VideoTrimPlan plan = VideoTrimPlan.snap(1200000, 2400000, syncs, 3500000);
        check(plan.startUs == second && plan.endUs == 3 * second, "Outward keyframe snapping");
        plan = VideoTrimPlan.snap(second, 2 * second, syncs, 3500000);
        check(plan.startUs == second && plan.endUs == 2 * second, "Exact boundaries moved");
        plan = VideoTrimPlan.snap(3300000, 3500000, syncs, 3500000);
        check(plan.startUs == 3 * second && plan.endUs == 3500000, "Tail range discarded");
        plan = VideoTrimPlan.snap(100, 200, new long[]{0}, 3500000);
        check(plan.startUs == 0 && plan.endUs == 3500000, "Single GOP must remain complete");
        rejected(() -> VideoTrimPlan.snap(1, 1, syncs, 3500000));
        rejected(() -> VideoTrimPlan.snap(-1, second, syncs, 3500000));
        rejected(() -> VideoTrimPlan.snap(0, 3500001, syncs, 3500000));
        rejected(() -> VideoTrimPlan.snap(0, second, new long[0], 3500000));
        rejected(() -> VideoTrimPlan.snap(0, second, new long[]{0, second, second}, 3500000));
        rejected(() -> VideoTrimPlan.snap(0, second, new long[]{0, 3 * second, 2 * second}, 3500000));
        rejected(() -> VideoTrimPlan.snap(0, second, new long[]{0, 3500000}, 3500000));

        // A nonzero input origin and late audio must keep their original relative offset.
        VideoTrimPlan offset = VideoTrimPlan.snap(5500000, 6100000,
                new long[]{5000000, 6000000, 7000000}, 7500000);
        check(offset.startUs == 5000000 && offset.endUs == 7000000, "Nonzero origin snapping");
        check(offset.outputPtsUs(5000000) == 0, "Video start timestamp");
        check(offset.outputPtsUs(5023000) == 23000, "Audio offset was lost");
        check(offset.outputPtsUs(6089000) - offset.outputPtsUs(6066000) == 23000, "Audio cadence changed");
        check(offset.outputPtsUs(6041000) - offset.outputPtsUs(5023000) == 1018000, "Track timing changed");
        check(!offset.includes(4999999) && offset.includes(5000000) && !offset.includes(7000000), "Range is not half open");
        rejected(() -> offset.outputPtsUs(4999999));
        rejected(() -> offset.outputPtsUs(7000000));
        check(VideoTrimPlan.follows(-1, 0), "First timestamp rejected");
        check(VideoTrimPlan.follows(0, 41708), "Variable frame timestamp rejected");
        check(!VideoTrimPlan.follows(41708, 41708), "Duplicate timestamp accepted");
        check(!VideoTrimPlan.follows(83416, 41708), "Reordered timestamp accepted");
        check(!VideoTrimPlan.follows(-1, -5), "Negative timestamp accepted");

        // For every requested subrange, retained samples share exactly one timestamp translation.
        for (long start = 0; start < 3500000; start += 170000) {
            for (long end = start + 10000; end <= 3500000; end += 310000) {
                VideoTrimPlan range = VideoTrimPlan.snap(start, end, syncs, 3500000);
                check(range.startUs <= start && range.endUs >= end, "Snapping narrowed requested range");
                for (long sample = range.startUs; sample < range.endUs; sample += 41708)
                    check(range.outputPtsUs(sample) + range.startUs == sample, "Sample timestamp changed");
            }
        }
        System.out.println("Video trim timing checks passed: " + checks);
    }
}
