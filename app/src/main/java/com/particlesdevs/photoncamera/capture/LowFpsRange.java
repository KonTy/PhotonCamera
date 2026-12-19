package com.particlesdevs.photoncamera.capture;

import android.util.Range;

/** Picks the AE target range for low-power lapse streaming from what the sensor advertises. */
public final class LowFpsRange {
    private LowFpsRange() {}

    public static Range<Integer> choose(Range<Integer>[] supported, int targetFps, int fallbackFps) {
        int[][] bounds = new int[supported == null ? 0 : supported.length][];
        for (int i = 0; i < bounds.length; i++) {
            Range<Integer> range = supported[i];
            bounds[i] = range == null ? null
                    : new int[]{range.getLower(), range.getUpper()};
        }
        int[] picked = chooseBounds(bounds, targetFps, fallbackFps);
        return new Range<>(picked[0], picked[1]);
    }

    /**
     * Lowest fixed {lower, upper} at or above {@code targetFps}; the highest fixed range below it
     * when the target is out of reach (hike speeds ask for under 1 fps, sensors floor at about
     * 10); the range with the lowest upper bound when none is fixed; the fallback when empty.
     */
    static int[] chooseBounds(int[][] supported, int targetFps, int fallbackFps) {
        int[] atLeast = null, below = null, lowestUpper = null;
        if (supported != null) for (int[] range : supported) {
            if (range == null) continue;
            if (lowestUpper == null || range[1] < lowestUpper[1]) lowestUpper = range;
            if (range[0] != range[1]) continue;
            if (range[1] >= targetFps) {
                if (atLeast == null || range[1] < atLeast[1]) atLeast = range;
            } else if (below == null || range[1] > below[1]) {
                below = range;
            }
        }
        if (atLeast != null) return atLeast;
        if (below != null) return below;
        if (lowestUpper != null) return lowestUpper;
        return new int[]{fallbackFps, fallbackFps};
    }
}
