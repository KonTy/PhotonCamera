package com.particlesdevs.photoncamera.processing.hyperlapse;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class HyperlapsePathSmootherTest {
    @Test public void smoothingReducesHighFrequencyTranslationWithoutMovingEndpointsPastCrop() {
        List<HyperlapsePathSmoother.CameraPose> path = new ArrayList<>();
        path.add(new HyperlapsePathSmoother.CameraPose(0, 0, 0, 1));
        path.add(new HyperlapsePathSmoother.CameraPose(10, -10, .2, 1.01));
        path.add(new HyperlapsePathSmoother.CameraPose(-10, 10, -.2, .99));
        path.add(new HyperlapsePathSmoother.CameraPose(8, -8, .15, 1));
        path.add(new HyperlapsePathSmoother.CameraPose(0, 0, 0, 1));

        List<HyperlapsePathSmoother.Affine2D> corrections =
                HyperlapsePathSmoother.smooth(path, 1, 6, .2, .02);
        assertEquals(path.size(), corrections.size());
        for (HyperlapsePathSmoother.Affine2D correction : corrections) {
            assertTrue(Math.abs(correction.tx()) <= 6);
            assertTrue(Math.abs(correction.ty()) <= 6);
            assertTrue(Math.hypot(correction.m00(), correction.m10()) >= .979);
            assertTrue(Math.hypot(correction.m00(), correction.m10()) <= 1.021);
        }
        assertTrue(Math.abs(corrections.get(1).tx()) < 10);
        assertTrue(Math.abs(corrections.get(2).tx()) < 10);
    }

    @Test public void invalidPathsAndBoundsAreRejected() {
        List<HyperlapsePathSmoother.CameraPose> one =
                List.of(new HyperlapsePathSmoother.CameraPose(0, 0, 0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> HyperlapsePathSmoother.smooth(one, 1, 1, 1, .1));
        List<HyperlapsePathSmoother.CameraPose> two = List.of(
                new HyperlapsePathSmoother.CameraPose(0, 0, 0, 1),
                new HyperlapsePathSmoother.CameraPose(1, 1, 0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> HyperlapsePathSmoother.smooth(two, -1, 1, 1, .1));
        assertThrows(IllegalArgumentException.class,
                () -> HyperlapsePathSmoother.smooth(two, 1, -1, 1, .1));
        assertThrows(IllegalArgumentException.class,
                () -> HyperlapsePathSmoother.smooth(two, 1, 1, 1, 1));
    }
}
