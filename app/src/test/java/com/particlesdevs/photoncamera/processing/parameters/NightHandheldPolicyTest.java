package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NightHandheldPolicyTest {
    @Test public void presetsTradeShutterForFrames() {
        assertEquals(NightHandheldPolicy.Preset.HANDHELD, NightHandheldPolicy.Preset.parse(null));
        assertEquals(NightHandheldPolicy.Preset.STEADY, NightHandheldPolicy.Preset.parse("steady"));
        assertTrue(NightHandheldPolicy.Preset.HANDHELD.capEndNs < NightHandheldPolicy.Preset.STEADY.capEndNs);
        assertTrue(NightHandheldPolicy.Preset.HANDHELD.frames > NightHandheldPolicy.Preset.STEADY.frames);
    }

    @Test
    public void handheldRaisesFrameCountButTripodDoesNot() {
        assertEquals(24, NightHandheldPolicy.frames(8, 20, false));
        assertEquals(30, NightHandheldPolicy.frames(40, 8, false));
        assertEquals(8, NightHandheldPolicy.frames(8, 20, true));
    }

    @Test
    public void rejectsBlurredOutliersButKeepsHalf() {
        float[] s = {10, 11, 10, 12, 11, 90, 80, 10};
        int keep = NightHandheldPolicy.keepCount(s);
        assertEquals(6, keep);
        float[] allBad = {10, 100, 100, 100, 100, 100, 100, 10};
        assertTrue(NightHandheldPolicy.keepCount(allBad) >= 4);
        assertEquals(3, NightHandheldPolicy.keepCount(new float[]{1, 50, 90}));
    }

    @Test
    public void capIsHandheldSafe() {
        assertTrue(NightHandheldPolicy.CAP_END_NS <= 125_000_000L);
    }
}
