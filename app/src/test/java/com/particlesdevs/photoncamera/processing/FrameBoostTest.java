package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.assertEquals;

import com.particlesdevs.photoncamera.processing.parameters.FrameNumberSelector;
import org.junit.Test;

public class FrameBoostTest {
    @Test public void noBoostWhenUncapped() {
        assertEquals(8, FrameNumberSelector.boostForShutterCap(8, 10_000_000L, 15));
    }
    @Test public void boostsWithSqrtOfLostGain() {
        assertEquals(12, FrameNumberSelector.boostForShutterCap(8, 45_000_000L, 15));
    }
    @Test public void clampedToMaxAndDouble() {
        assertEquals(10, FrameNumberSelector.boostForShutterCap(8, 500_000_000L, 10));
        assertEquals(8, FrameNumberSelector.boostForShutterCap(8, 500_000_000L, 8));
    }
}
