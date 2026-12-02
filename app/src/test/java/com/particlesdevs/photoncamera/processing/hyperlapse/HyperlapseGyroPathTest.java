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
}
