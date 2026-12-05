package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NightFloatLiftTest {
    @Test
    public void darkSceneGetsLiftWithBlacksPinned() {
        double[] outs = new double[256];
        long[] w = new long[256];
        for (int i = 0; i < 256; i++) { outs[i] = Math.pow(i / 255.0, 2.2) * 0.2; w[i] = 1; }
        float g = NightHandheldPolicy.nightGamma(outs, w, 256);
        assertTrue("gamma " + g, g < 0.9f && g >= 0.30f);
        assertEquals(0.0001f, NightHandheldPolicy.nightLift(0.0001f, g), 1e-6f);
        assertTrue(NightHandheldPolicy.nightLift(0.05f, g) > 0.1f);
    }

    @Test
    public void brightSceneKeepsIdentity() {
        double[] outs = {0.5, 0.6};
        assertEquals(1f, NightHandheldPolicy.nightGamma(outs, new long[]{5, 5}, 10), 0f);
    }

    @Test
    public void floatLiftHasNoQuantisationGaps() {
        float g = 0.33f;
        int prev = -1, gaps = 0;
        for (int q = 0; q < 1024; q++) {
            double enc = Math.pow(NightHandheldPolicy.nightLift((float) Math.pow(q / 1023.0 * 0.05, 2.2), g), 1 / 2.2);
            int v = (int) Math.round(enc * 255);
            if (prev >= 0 && v - prev > 1) gaps++;
            prev = v;
        }
        assertEquals(0, gaps);
    }

    @Test
    public void longStackBounds() {
        assertEquals(20, NightHandheldPolicy.longStackFrames(Long.MAX_VALUE));
        assertEquals(6, NightHandheldPolicy.longStackFrames(0));
        assertEquals(1_000_000_000L, NightHandheldPolicy.longStackExposureNs(30_000_000_000L));
        assertEquals(250_000_000L, NightHandheldPolicy.longStackExposureNs(250_000_000L));
    }
}
