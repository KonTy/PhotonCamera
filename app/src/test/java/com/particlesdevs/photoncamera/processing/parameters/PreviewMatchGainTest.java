package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PreviewMatchGainTest {
    @Test public void makesUpShorterShutterAndPreviewBoost() {
        float gain = IsoExpoSelector.previewMatchGain(66_000_000L, 9000, 400, 1.0, 33_000_000L, 9000);
        assertEquals(8f, gain, 1e-4f);
    }

    @Test public void leavesMatchingAndBrighterCapturesAlone() {
        assertEquals(1f, IsoExpoSelector.previewMatchGain(10_000_000L, 100, 100, 1.0, 10_000_000L, 100), 0);
        assertEquals(1f, IsoExpoSelector.previewMatchGain(10_000_000L, 100, 100, 1.0, 40_000_000L, 100), 0);
        assertEquals(1f, IsoExpoSelector.previewMatchGain(0, 0, 100, 1.0, 10_000_000L, 100), 0);
    }
}
