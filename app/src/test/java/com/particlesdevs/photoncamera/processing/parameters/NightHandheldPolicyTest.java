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

    @Test
    public void maxPresetStreamsUpToSixty() {
        assertEquals(60, NightHandheldPolicy.Preset.MAX.frames);
        assertEquals(60, NightHandheldPolicy.streamFrames(Long.MAX_VALUE));
        assertEquals(NightHandheldPolicy.MIN_HANDHELD_FRAMES, NightHandheldPolicy.streamFrames(0));
        assertTrue(NightHandheldPolicy.streamFrames(1L << 30) < 60);
        assertTrue(60 <= NightHandheldPolicy.HARD_FRAME_LIMIT);
        assertEquals(NightHandheldPolicy.Preset.MAX, NightHandheldPolicy.next(NightHandheldPolicy.Preset.BRIGHT));
    }

    @Test
    public void contributorMasksSurviveBeyondThirtyTwoFrames() {
        assertEquals(0, NightHandheldPolicy.committedMask(1));
        assertEquals(1, NightHandheldPolicy.candidateMask(1));
        assertEquals(-1, NightHandheldPolicy.committedMask(40));
        assertEquals(1 << 31, NightHandheldPolicy.candidateMask(40));
    }

    @Test
    public void statsHelpers() {
        assertEquals(100.0, NightHandheldPolicy.integrationMs(new long[]{40_000_000L, 60_000_000L}), 1e-9);
        assertEquals(255.0, NightHandheldPolicy.meanLuma(new int[]{0xFFFFFFFF}, 1), 0.01);
        assertEquals(0.0, NightHandheldPolicy.meanLuma(new int[0], 0), 0);
    }

    private static int[][] flatHist(int code) {
        int[][] h = new int[3][256];
        for (int c = 0; c < 3; c++) h[c][code] = 1000;
        return h;
    }

    @Test
    public void measuredLiftEngagesOnDarkRenderAndHitsTarget() {
        int[][] h = flatHist(28);
        float g = NightHandheldPolicy.measuredGamma(h);
        assertTrue("gamma " + g, g < 0.5f);
        double after = NightHandheldPolicy.measuredLuma(h, g);
        assertEquals(NightHandheldPolicy.MEASURE_TARGET_LUMA, after, 1.0);
    }

    @Test
    public void measuredLiftIsNoOpWhenAlreadyBright() {
        assertEquals(1.0f, NightHandheldPolicy.measuredGamma(flatHist(120)), 0f);
    }
}
