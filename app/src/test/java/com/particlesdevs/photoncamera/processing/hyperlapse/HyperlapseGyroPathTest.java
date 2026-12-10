package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.util.List;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseGyroPathTest {
    @Test public void sparseGyroSamplesBoundAndComposeRollCorrection() {
        List<HyperlapsePathSmoother.Affine2D> visual = List.of(
                new HyperlapsePathSmoother.Affine2D(1, 0, 0, 1, 2, 3),
                new HyperlapsePathSmoother.Affine2D(1, 0, 0, 1, 4, 3));
        List<HyperlapseGyroPath.Sample> gyro = List.of(
                new HyperlapseGyroPath.Sample(0, 0),
                new HyperlapseGyroPath.Sample(1_000, 0.1));

        List<HyperlapsePathSmoother.Affine2D> combined =
                HyperlapseGyroPath.combine(visual, gyro, List.of(0L, 1_000L));

        assertEquals(2, combined.size());
        assertNotEquals(visual.get(0).m00(), combined.get(0).m00());
        assertNotEquals(visual.get(1).m01(), combined.get(1).m01());
        assertTrue(Math.abs(Math.atan2(
                combined.get(0).m10(), combined.get(0).m00())) <= 0.0800001);
    }

    @Test public void missingGyroEvidenceRetainsTheVisualPath() {
        List<HyperlapsePathSmoother.Affine2D> visual = List.of(
                new HyperlapsePathSmoother.Affine2D(1, 0, 0, 1, 0, 0),
                new HyperlapsePathSmoother.Affine2D(1, 0, 0, 1, 1, 1));
        assertEquals(visual, HyperlapseGyroPath.combine(
                visual, List.of(), List.of(0L, 1_000L)));
    }

    @Test public void yawAndPitchBecomeBoundedShifts() {
        List<HyperlapsePathSmoother.Affine2D> visual = List.of(
                new HyperlapsePathSmoother.Affine2D(1, 0, 0, 1, 0, 0),
                new HyperlapsePathSmoother.Affine2D(1, 0, 0, 1, 0, 0),
                new HyperlapsePathSmoother.Affine2D(1, 0, 0, 1, 0, 0));
        List<HyperlapseGyroPath.Sample> gyro = List.of(
                new HyperlapseGyroPath.Sample(0, 0, 0, 0),
                new HyperlapseGyroPath.Sample(1_000, 0, 0.3, -0.3),
                new HyperlapseGyroPath.Sample(2_000, 0, 0, 0));
        var off = HyperlapseGyroPath.combine(visual, gyro, List.of(0L, 1_000L, 2_000L));
        var on = HyperlapseGyroPath.combine(visual, gyro, List.of(0L, 1_000L, 2_000L), 1000d, 20d);
        assertEquals(0d, off.get(1).tx(), 0d);
        assertNotEquals(0d, on.get(1).tx(), 1e-6);
        assertNotEquals(0d, on.get(1).ty(), 1e-6);
        for (var a : on) {
            assertTrue(Math.abs(a.tx()) <= 20.0000001);
            assertTrue(Math.abs(a.ty()) <= 20.0000001);
        }
    }
}
