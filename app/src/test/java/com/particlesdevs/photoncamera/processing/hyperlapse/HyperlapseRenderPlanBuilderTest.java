package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseRenderPlanBuilderTest {
    @Test public void cancellationInterruptsMotionPlanningBeforeAFullRender() {
        List<HyperlapseMotionEstimator.Frame> frames = List.of(
                texture(24, 18, 11), texture(24, 18, 13), texture(24, 18, 17));
        AtomicInteger checks = new AtomicInteger();
        assertThrows(IllegalStateException.class, () ->
                HyperlapseRenderPlanBuilder.build(
                        frames, config(), () -> checks.getAndIncrement() > 0));
    }

    @Test public void visualCostsSelectionAndSmoothingProduceOwnedRenderInputs() {
        HyperlapseMotionEstimator.Frame base = texture(24, 18, 11);
        List<HyperlapseMotionEstimator.Frame> frames = List.of(
                base, shifted(base, 1, 0), shifted(base, 2, -1),
                shifted(base, 3, -1), shifted(base, 4, -2));
        HyperlapseRenderPlanBuilder.Plan plan =
                HyperlapseRenderPlanBuilder.build(frames, config());

        assertArrayEquals(new int[]{0, 2, 4}, plan.sourceFrames());
        assertEquals(plan.sourceFrames().length, plan.corrections().size());
        assertFalse(plan.cost() == Double.POSITIVE_INFINITY);
        for (HyperlapsePathSmoother.Affine2D correction : plan.corrections()) {
            assertTrue(Math.abs(correction.tx()) <= 8);
            assertTrue(Math.abs(correction.ty()) <= 8);
        }
        int[] mutated = plan.sourceFrames();
        mutated[0] = 99;
        assertEquals(0, plan.sourceFrames()[0]);
    }

    @Test public void unreliableMotionStillProducesARenderPlan() {
        HyperlapseMotionEstimator.Frame texture = texture(24, 18, 7);
        HyperlapseMotionEstimator.Frame flat =
                HyperlapseMotionEstimator.Frame.fromLuminance(24, 18, new float[24 * 18]);
        HyperlapseRenderPlanBuilder.Plan plan =
                HyperlapseRenderPlanBuilder.build(List.of(texture, flat), config());
        assertEquals(2, plan.sourceFrames().length);
        HyperlapseMotionEstimator.Frame cut = texture(24, 18, 99);
        plan = HyperlapseRenderPlanBuilder.build(
                List.of(texture, flat, cut, flat, texture, flat), config());
        assertEquals(plan.sourceFrames().length, plan.corrections().size());
    }

    @Test public void invalidPlanBoundsFailBeforeFrameWork() {
        assertThrows(IllegalArgumentException.class,
                () -> new HyperlapseRenderPlanBuilder.Config(
                        0, 2, 4, .8, 1, 1, 1, 8, .1, .02));
        assertThrows(IllegalArgumentException.class,
                () -> new HyperlapseRenderPlanBuilder.Config(
                        2, 1, 4, .8, 1, 1, 1, 8, .1, .02));
        assertThrows(IllegalArgumentException.class,
                () -> new HyperlapseRenderPlanBuilder.Config(
                        2, 2, 4, 1.1, 1, 1, 1, 8, .1, .02));
    }

    private static HyperlapseRenderPlanBuilder.Config config() {
        return new HyperlapseRenderPlanBuilder.Config(
                2, 2, 6, .7, 1, 1, 1, 8, .2, .05);
    }

    private static HyperlapseMotionEstimator.Frame texture(int width, int height, long seed) {
        Random random = new Random(seed);
        float[] luma = new float[width * height];
        for (int index = 0; index < luma.length; index++) luma[index] = random.nextFloat();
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
