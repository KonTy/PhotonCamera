package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseCaptureSpecTest {
    @Test public void speedPresetsSampleAtTheirStride() {
        for (int speed : HyperlapseCaptureSpec.SPEED_PRESETS) {
            HyperlapseCaptureSpec spec = new HyperlapseCaptureSpec(
                    speed, 30, 1920, 1080, 30_000_000, true);
            assertEquals(30, spec.output().fps());
            assertEquals(HyperlapseCaptureSpec.ANALYSIS_FRAME_BUDGET, spec.sampling().maxFrames());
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

    @Test public void bitratesFollowSizeSoThe4kMovieIsNotStarved() {
        assertEquals(12, HyperlapseCaptureSpec.sourceCapMbps(60, 1920, 1080));
        assertEquals(30, HyperlapseCaptureSpec.sourceCapMbps(60, 3840, 2160));
        assertEquals(24, HyperlapseCaptureSpec.sourceCapMbps(8, 1920, 1080));
        assertEquals(60, HyperlapseCaptureSpec.sourceCapMbps(8, 3840, 2160));
        assertEquals(20_000_000, new HyperlapseCaptureSpec(60, 10, 1920, 1080, 12_000_000, true)
                .output().bitrateBps());
        assertEquals(50_000_000, new HyperlapseCaptureSpec(60, 10, 3840, 2160, 30_000_000, true)
                .outputBitrateBps());
    }

    @Test public void speedIsRelativeToOutputFpsAtAnyCaptureFps() {
        for (int fps : new int[]{24, 30, 60, 120}) {
            HyperlapseCaptureSpec spec = new HyperlapseCaptureSpec(8, fps, 1920, 1080, 30_000_000, true);
            assertEquals(8_000_000L / 30, spec.samplingIntervalUs());
        }
    }
}
