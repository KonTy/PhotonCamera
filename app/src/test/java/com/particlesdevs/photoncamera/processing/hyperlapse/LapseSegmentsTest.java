package com.particlesdevs.photoncamera.processing.hyperlapse;

import static org.junit.Assert.*;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class LapseSegmentsTest {
    private static final long SEG = LapseSegments.SEGMENT_MS * 1000L;

    @Test public void onlyAnEmptyArmedPartIsRemovable() {
        org.junit.Assert.assertTrue(LapseSegments.isUnusedPart("VID_1798866587849_92341.mp4", 0));
        org.junit.Assert.assertFalse(LapseSegments.isUnusedPart("VID_1798866587849_92341.mp4", 10));
        org.junit.Assert.assertFalse(LapseSegments.isUnusedPart("VID_20270101_210947_21050.mp4", 0));
    }

    @Test public void rotationPlanner() {
        assertEquals(0, LapseSegments.indexAt(0));
        assertEquals(0, LapseSegments.indexAt(SEG - 1));
        assertEquals(1, LapseSegments.indexAt(SEG));
        assertEquals(2 * SEG, LapseSegments.startUs(2));
    }

    @Test public void gyroPathIsContinuousAcrossASplit() {
        List<HyperlapseGyroPath.Sample> all = List.of(
                new HyperlapseGyroPath.Sample(0, 0, 0, 0),
                new HyperlapseGyroPath.Sample(SEG - 500_000, 1.0, 2.0, 3.0),
                new HyperlapseGyroPath.Sample(SEG + 500_000, 2.0, 4.0, 6.0),
                new HyperlapseGyroPath.Sample(2 * SEG, 3.0, 6.0, 9.0));
        var a = LapseSegments.slice(all, 0, SEG);
        var b = LapseSegments.slice(all, SEG, 2 * SEG);
        var endA = a.get(a.size() - 1);
        var startB = b.get(0);
        assertEquals(SEG, endA.timestampUs());
        assertEquals(0, startB.timestampUs());
        assertEquals(endA.rollRadians(), startB.rollRadians(), 1e-9);
        assertEquals(endA.yawRadians(), startB.yawRadians(), 1e-9);
        assertEquals(endA.pitchRadians(), startB.pitchRadians(), 1e-9);
        assertEquals(1.5, startB.rollRadians(), 1e-9);
        for (int i = 1; i < b.size(); i++) assertTrue(b.get(i).timestampUs() > b.get(i - 1).timestampUs());
    }

    @Test public void concatenatesInRecordingOrder() {
        List<Path> order = LapseSegments.concatOrder(List.of(
                new LapseSegments.Part(2, Path.of("c")), new LapseSegments.Part(0, Path.of("a")),
                new LapseSegments.Part(1, Path.of("b"))));
        assertEquals(List.of(Path.of("a"), Path.of("b"), Path.of("c")), order);
    }

    @Test public void crashKeepsCompletedSegments() {
        assertFalse(LapseSegments.readyToConcat(true, Set.of(), false, 2));
        assertFalse(LapseSegments.readyToConcat(false, Set.of(2), false, 2));
        assertTrue(LapseSegments.readyToConcat(false, Set.of(), false, 2));
        assertFalse(LapseSegments.readyToConcat(false, Set.of(), true, 2));
        assertFalse(LapseSegments.readyToConcat(false, Set.of(), false, 0));
    }
}
