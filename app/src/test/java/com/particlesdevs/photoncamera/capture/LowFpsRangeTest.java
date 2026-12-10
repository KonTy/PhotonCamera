package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.*;

import org.junit.Test;

public class LowFpsRangeTest {
    private static int[] pick(int target, int[]... ranges) {
        return LowFpsRange.chooseBounds(ranges, target, 10);
    }

    @Test public void picksLowestFixedAtOrAboveTarget() {
        assertArrayEquals(new int[]{15, 15},
                pick(10, new int[]{7, 30}, new int[]{30, 30}, new int[]{15, 15}, new int[]{24, 24}));
    }

    @Test public void unreachableTargetTakesHighestBelow() {
        assertArrayEquals(new int[]{15, 15}, pick(20, new int[]{15, 15}, new int[]{10, 10}));
    }

    @Test public void noFixedRangeUsesLowestUpper() {
        assertArrayEquals(new int[]{7, 24}, pick(10, new int[]{7, 30}, new int[]{7, 24}));
    }

    @Test public void emptyFallsBack() {
        assertArrayEquals(new int[]{10, 10}, LowFpsRange.chooseBounds(null, 10, 10));
    }
}
