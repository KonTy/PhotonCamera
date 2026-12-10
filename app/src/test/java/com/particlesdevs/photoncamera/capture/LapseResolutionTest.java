package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LapseResolutionTest {
    @Test
    public void chipLabelMatchesOutputSize() {
        for (String option : LapseResolution.OPTIONS) {
            String label = LapseResolution.label(option);
            int h = LapseResolution.height(option);
            assertEquals(h >= 2160 ? "4K30" : "1080p30", label);
        }
        assertEquals("1080p30", LapseResolution.label("garbage"));
        assertEquals(3840, LapseResolution.width("3840x2160"));
    }

    @Test
    public void unsupportedFallsBackToHighestCompatible() {
        assertEquals(LapseResolution.HD, LapseResolution.highestSupported(r -> false));
        assertEquals(LapseResolution.UHD, LapseResolution.highestSupported(r -> true));
    }
}
