package com.s24film.camera;

/** Pure timing policy: keep complete groups between video sync samples. Times are source PTS. */
final class VideoTrimPlan {
    final long startUs, endUs;
    VideoTrimPlan(long startUs, long endUs) {
        if (startUs < 0 || endUs <= startUs) throw new IllegalArgumentException("Choose a longer range");
        this.startUs = startUs; this.endUs = endUs;
    }

    static VideoTrimPlan snap(long requestedStartUs, long requestedEndUs, long[] syncUs, long endUs) {
        if (syncUs.length == 0 || endUs <= syncUs[0]) throw new IllegalArgumentException("No playable range");
        if (requestedStartUs < syncUs[0] || requestedStartUs >= requestedEndUs || requestedEndUs > endUs)
            throw new IllegalArgumentException("Choose a valid range");
        long start = syncUs[0], end = endUs, previous = -1;
        boolean foundEnd = false;
        for (long sync : syncUs) {
            if (sync <= previous || sync >= endUs) throw new IllegalArgumentException("Invalid keyframe times");
            previous = sync;
            if (sync <= requestedStartUs) start = sync;
            if (!foundEnd && sync >= requestedEndUs) { end = sync; foundEnd = true; }
        }
        return new VideoTrimPlan(start, end);
    }

    boolean includes(long sourcePtsUs) { return sourcePtsUs >= startUs && sourcePtsUs < endUs; }
    static boolean follows(long previousPtsUs, long ptsUs) { return ptsUs >= 0 && (previousPtsUs < 0 || ptsUs > previousPtsUs); }
    long outputPtsUs(long sourcePtsUs) {
        if (!includes(sourcePtsUs)) throw new IllegalArgumentException("Sample outside range");
        return sourcePtsUs - startUs; // One common origin preserves audio/video offsets.
    }
}
