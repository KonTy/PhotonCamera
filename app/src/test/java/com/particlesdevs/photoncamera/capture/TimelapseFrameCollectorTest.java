package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import java.nio.file.Paths;

import static org.junit.Assert.*;

public class TimelapseFrameCollectorTest {
    private final TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
            2, 1_000, 1920, 1080, 30, 8_000_000, true);

    @Test public void collectorCompletesOnceAndPreservesCaptureOrder() {
        TimelapseFrameCollector collector = new TimelapseFrameCollector(spec);
        assertFalse(collector.accept(Paths.get("frame-002.jpg")));
        assertTrue(collector.accept(Paths.get("frame-001.jpg")));
        assertEquals(2, collector.frames().size());
        assertEquals(Paths.get("frame-002.jpg").toAbsolutePath().normalize(),
                collector.frames().get(0));
        assertEquals(Paths.get("frame-001.jpg").toAbsolutePath().normalize(),
                collector.frames().get(1));
        assertTrue(collector.complete());
        assertThrows(UnsupportedOperationException.class,
                () -> collector.frames().add(Paths.get("late.jpg")));
        assertThrows(IllegalStateException.class,
                () -> collector.accept(Paths.get("late.jpg")));
    }

    @Test public void duplicateAndNonRenderedFramesCannotEnterMovieSequence() {
        TimelapseFrameCollector collector = new TimelapseFrameCollector(spec);
        collector.accept(Paths.get("frame.jpg"));
        assertThrows(IllegalStateException.class,
                () -> collector.accept(Paths.get("./frame.jpg")));
        assertThrows(IllegalArgumentException.class,
                () -> collector.accept(Paths.get("frame.dng")));
        assertThrows(IllegalArgumentException.class, () -> collector.accept(null));
        assertEquals(1, collector.size());
    }

    @Test public void heicIsAnAdmittedRenderedInput() {
        TimelapseFrameCollector collector = new TimelapseFrameCollector(spec);
        collector.accept(Paths.get("frame-1.heic"));
        assertTrue(collector.accept(Paths.get("frame-2.HEIC")));
    }
}
