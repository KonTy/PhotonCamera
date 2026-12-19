package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseMotionEstimatorTest {
    @Test public void visualTranslationFeedsPlannerCostsAndCumulativePath() {
        HyperlapseMotionEstimator.Frame first = texture(24, 18, 17);
        HyperlapseMotionEstimator.Frame second = shifted(first, 3, -2);
        HyperlapseMotionEstimator.Frame third = shifted(first, 5, -3);
        HyperlapseMotionEstimator.Estimate estimate =
                HyperlapseMotionEstimator.estimate(first, second, 6);

        assertEquals(3, estimate.xPixels(), 0);
        assertEquals(-2, estimate.yPixels(), 0);
        assertTrue(estimate.reliable(.7));

        double[][] costs = HyperlapseMotionEstimator.matchingCosts(
                List.of(first, second, third), 2, 6, .7);
        assertTrue(Double.isFinite(costs[0][0]));
        assertTrue(Double.isFinite(costs[0][1]));
        HyperlapseFramePlanner.Plan plan =
                new HyperlapseFramePlanner(1, 1).select(costs, 2, 2);
        assertArrayEquals(new int[]{0, 2}, plan.selectedFrames());

        HyperlapseMotionEstimator.MotionPath path =
                HyperlapseMotionEstimator.cumulativePath(
                        List.of(first, second, third), 6, .7);
        assertTrue(path.complete());
        assertEquals(5, path.poses().get(2).x(), 0);
        assertEquals(-3, path.poses().get(2).y(), 0);
    }

    @Test public void flatFramesRejectInsteadOfClaimingStableMotion() {
        float[] flat = new float[64];
        Arrays.fill(flat, .5f);
        HyperlapseMotionEstimator.Frame frame =
                HyperlapseMotionEstimator.Frame.fromLuminance(8, 8, flat);

        HyperlapseMotionEstimator.Estimate estimate =
                HyperlapseMotionEstimator.estimate(frame, frame, 2);

        assertEquals(0, estimate.confidence(), 0);
        assertFalse(estimate.reliable(0));
        assertFalse(Double.isFinite(estimate.matchingCost()));
    }

    @Test public void argbConversionAndInputOwnershipPreserveLumaContract() {
        int[] argb = new int[]{0xffff0000, 0xff00ff00, 0xff0000ff, 0xffffffff};
        HyperlapseMotionEstimator.Frame frame =
                HyperlapseMotionEstimator.Frame.fromArgb(argb, 2, 2);
        float[] first = frame.luminance();
        first[0] = 1;

        float[] retained = frame.luminance();
        assertEquals(.2126, retained[0], 1.0e-3);
        assertEquals(1, retained[3], 0);
        assertThrows(IllegalArgumentException.class,
                () -> HyperlapseMotionEstimator.Frame.fromLuminance(
                        1, 1, new float[]{Float.NaN}));
    }

    @Test public void mismatchedFramesAndExcessiveSearchAreRejected() {
        HyperlapseMotionEstimator.Frame small = texture(8, 8, 1);
        HyperlapseMotionEstimator.Frame wide = texture(9, 8, 1);
        assertThrows(IllegalArgumentException.class,
                () -> HyperlapseMotionEstimator.estimate(small, wide, 2));
        assertThrows(IllegalArgumentException.class,
                () -> HyperlapseMotionEstimator.estimate(small, small, 4));
    }

    private static HyperlapseMotionEstimator.Frame texture(int width, int height, long seed) {
        Random random = new Random(seed);
        float[] luma = new float[width * height];
        for (int index = 0; index < luma.length; index++)
            luma[index] = random.nextFloat();
        return HyperlapseMotionEstimator.Frame.fromLuminance(width, height, luma);
    }

    private static HyperlapseMotionEstimator.Frame shifted(
            HyperlapseMotionEstimator.Frame source, int dx, int dy) {
        float[] original = source.luminance();
        float[] values = new float[original.length];
        Arrays.fill(values, .5f);
        for (int y = 0; y < source.height(); y++) {
            for (int x = 0; x < source.width(); x++) {
                int targetX = x + dx;
                int targetY = y + dy;
                if (targetX < 0 || targetX >= source.width()
                        || targetY < 0 || targetY >= source.height()) continue;
                values[targetY * source.width() + targetX] =
                        original[y * source.width() + x];
            }
        }
        return HyperlapseMotionEstimator.Frame.fromLuminance(
                source.width(), source.height(), values);
    }
}
