package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.*;

public class NightSkyTimelapseDeflickerTest {
    @Test public void boundedGainsReduceFrameFlickerWithoutChangingTheAnchor() {
        double[] means = {0.20, 0.12, 0.28, 0.13, 0.27, 0.19};
        double before = NightSkyTimelapseDeflicker.coefficientOfVariation(means);

        double[] gains = NightSkyTimelapseDeflicker.gains(means);
        double[] corrected = NightSkyTimelapseDeflicker.correctedMeans(means, gains);

        assertEquals(1.0, gains[0], 0.0);
        for (double gain : gains) {
            assertTrue(gain >= NightSkyTimelapseDeflicker.MINIMUM_GAIN);
            assertTrue(gain <= NightSkyTimelapseDeflicker.MAXIMUM_GAIN);
        }
        assertTrue(NightSkyTimelapseDeflicker.coefficientOfVariation(corrected) < before);
    }

    @Test public void invalidLumaOrIncompleteSequenceFailsExplicitly() {
        assertThrows(IllegalArgumentException.class,
                () -> NightSkyTimelapseDeflicker.gains(new double[]{0.2}));
        assertThrows(IllegalArgumentException.class,
                () -> NightSkyTimelapseDeflicker.gains(new double[]{0.2, Double.NaN}));
        assertThrows(IllegalArgumentException.class,
                () -> NightSkyTimelapseDeflicker.correctedMeans(
                        new double[]{0.2}, new double[]{1, 1}));
    }
}
