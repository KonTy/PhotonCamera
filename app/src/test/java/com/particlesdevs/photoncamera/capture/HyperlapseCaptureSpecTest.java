package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseCaptureSpecTest {
    @Test public void speedPresetsBoundTheSourceToTwentySecondsOfOutput() {
        for (int speed : HyperlapseCaptureSpec.SPEED_PRESETS) {
            HyperlapseCaptureSpec spec = new HyperlapseCaptureSpec(
                    speed, 30, 1920, 1080, 30_000_000, true);
            assertEquals(600 * speed / 30 * 1000, spec.maximumSourceDurationMs());
            assertEquals(30, spec.output().fps());
            assertEquals(600, spec.sampling().maxFrames());
            assertTrue(spec.sampling().intervalUs() > 0);
            assertEquals(1, spec.planning().targetStride());
            assertEquals(1, spec.planning().maxStride());
        }
    }

    @Test public void invalidSpeedAndRecorderGeometryAreRejected() {
        assertThrows(IllegalArgumentException.class, () ->
                new HyperlapseCaptureSpec(3, 30, 1920, 1080, 30_000_000, true));
        assertThrows(IllegalArgumentException.class, () ->
                new HyperlapseCaptureSpec(8, 0, 1920, 1080, 30_000_000, true));
        assertThrows(IllegalArgumentException.class, () ->
                new HyperlapseCaptureSpec(8, 30, 1921, 1080, 30_000_000, true));
    }

    @Test public void hikeSpeedsAreUncappedAndSampleSlowly() {
        for (int speed : HyperlapseCaptureSpec.HIKE_SPEED_PRESETS) {
            HyperlapseCaptureSpec spec = new HyperlapseCaptureSpec(speed, HyperlapseCaptureSpec.HIKE_SOURCE_FPS, 1920, 1080, 20_000_000, true);
            assertTrue(spec.maxOutputFrames() > 600);
            assertEquals(1_000_000L * speed / 30, spec.samplingIntervalUs());
        }
        // 2 h at 60x keeps every 2 s: 3601 output frames, beyond the old 600 cap.
        assertTrue(TimelapseCaptureSpec.hyperlapse(3601, 1920, 1080, 30, 20_000_000, true).frameCount() > 600);
    }
}
