package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
        assertEquals(24, NightHandheldPolicy.Preset.MAX.frames);
        assertEquals(24, NightHandheldPolicy.streamFrames(Long.MAX_VALUE));
        assertEquals(NightHandheldPolicy.MIN_HANDHELD_FRAMES, NightHandheldPolicy.streamFrames(0));
        assertTrue(NightHandheldPolicy.streamFrames(1L << 30) <= 24);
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
        assertTrue("gamma " + g, g >= NightHandheldPolicy.MIN_FLOAT_GAMMA && g < 1f);
        double after = NightHandheldPolicy.measuredLuma(h, g, NightHandheldPolicy.floatStretch(h, g));
        assertEquals(NightHandheldPolicy.MEASURE_TARGET_LUMA, after, 1.0);
    }

    @Test
    public void measuredLiftIsNoOpWhenAlreadyBright() {
        assertEquals(1.0f, NightHandheldPolicy.measuredGamma(flatHist(120)), 0f);
    }

    @Test
    public void floatBlackAndWhiteFixFlatHaze() {
        int[][] h = new int[3][256];
        for (int c = 0; c < 3; c++) {
            int b = 12 + c * 3;
            for (int i = b; i < b + 80; i++) h[c][i] = 100;
        }
        float[] black = NightHandheldPolicy.floatBlack(h);
        int[][] sub = NightHandheldPolicy.subtractBlack(h, black);
        float g = NightHandheldPolicy.measuredGamma(sub);
        float st = NightHandheldPolicy.floatStretch(sub, g);
        assertTrue(black[0] > 0.04f && black[2] > black[0]);
        assertTrue(NightHandheldPolicy.percentile(sub[0], 0.005) < 0.03f);
        assertTrue(st >= 1f && st <= 2f);
        assertTrue(g >= NightHandheldPolicy.MIN_FLOAT_GAMMA);
        double mean = NightHandheldPolicy.measuredLuma(sub, g, st);
        assertTrue("mean " + mean, mean < 100);
        float hi = NightHandheldPolicy.liftEncoded(NightHandheldPolicy.percentile(sub[1], 0.995), g) * st;
        assertTrue("p99.5 " + hi, hi * 255 >= 150);
    }

    @Test
    public void steadyHandsLengthenFramesToHitIsoTarget() {
        long preset = 125_000_000L;
        // Scene needing 1/8 s @ ISO 4800 (normalised): steady hands -> 1/3 s @ ~1800.
        double energy = preset * 4800.0;
        long steady = NightHandheldPolicy.handheldCapEndNs(preset, 0.2, energy, 1600);
        assertEquals(1_000_000_000L / 3, steady);
        assertEquals(preset, NightHandheldPolicy.handheldCapEndNs(preset, 3.6, energy, 1600));
        long mid = NightHandheldPolicy.handheldCapEndNs(preset, 1.3, energy, 1600);
        assertTrue(mid > preset && mid < steady);
    }

    @Test
    public void exposureNeverLongerThanNeededForIsoTarget() {
        long preset = 125_000_000L;
        double energy = preset * 1000.0;
        assertEquals(preset, NightHandheldPolicy.handheldCapEndNs(preset, 0.1, energy, 1600));
        long l = NightHandheldPolicy.handheldCapEndNs(preset, 0.1, 200_000_000L * 1600.0, 1600);
        assertEquals(200_000_000L, l, 1);
    }

    @Test
    public void longerFramesReduceCountButKeepFloor() {
        long preset = 125_000_000L;
        assertEquals(24, NightHandheldPolicy.framesForExposure(24, preset, preset));
        assertEquals(12, NightHandheldPolicy.framesForExposure(24, preset, 1_000_000_000L / 3));
        assertEquals(18, NightHandheldPolicy.framesForExposure(24, preset, 166_666_667L));
        assertEquals(10, NightHandheldPolicy.framesForExposure(10, preset, 1_000_000_000L / 3));
    }

    @Test
    public void gyroWindowRemovesBiasAndIgnoresTap() {
        NightHandheldPolicy.resetGyro();
        double bias = Math.toRadians(2.5);
        for (int i = 0; i < 200; i++) {
            long t = i * 5_000_000L;
            double tap = t > 900_000_000L ? Math.toRadians(40) : 0;
            double tremor = Math.toRadians(0.4) * Math.sin(i);
            NightHandheldPolicy.observeGyro(t, (float) (bias + tremor + tap), 0f, 0f);
        }
        double[] w = NightHandheldPolicy.gyroWindow(800_000_000L, 500_000_000L);
        assertTrue("rms " + w[0], w[0] < 0.6 && w[0] > 0.1);
        assertEquals(2.5, w[1], 0.2);
        assertEquals(99, NightHandheldPolicy.gyroWindow(5_000_000_000L, 100_000_000L)[0], 0);
    }

    @Test
    public void steadyThresholdsAllowLongFrames() {
        long preset = 125_000_000L;
        assertEquals(1_000_000_000L / 3, NightHandheldPolicy.gyroCeilingNs(preset, 1.1));
        assertEquals(preset, NightHandheldPolicy.gyroCeilingNs(preset, 3.5));
    }

    @Test
    public void tripodKeepsIsoAtTargetWithinOneSecond() {
        assertEquals(500_000_000L, NightHandheldPolicy.tripodExposureNs(250_000_000L, 1600, 800, 1_000_000_000L));
        assertEquals(1_000_000_000L, NightHandheldPolicy.tripodExposureNs(500_000_000L, 6400, 800, 1_000_000_000L));
        assertEquals(300_000_000L, NightHandheldPolicy.tripodExposureNs(300_000_000L, 400, 800, 1_000_000_000L));
    }

    @Test
    public void subWindowMinIgnoresReachForShutter() {
        NightHandheldPolicy.resetGyro();
        long end = 2_000_000_000L;
        for (long t = end - 1_500_000_000L; t <= end; t += 5_000_000L) {
            boolean reach = t > end - 500_000_000L;
            float v = (float) Math.toRadians(reach ? (((t / 5_000_000L) % 2 == 0) ? 6 : -6) : (((t / 5_000_000L) % 2 == 0) ? 0.4 : -0.4));
            NightHandheldPolicy.observeGyro(t, v, 0, 0);
        }
        double whole = NightHandheldPolicy.gyroWindow(end, 500_000_000L)[0];
        double min = NightHandheldPolicy.minSubWindowRms(end);
        assertTrue(whole > 3);
        assertTrue(min < 0.6);
    }

    @Test
    public void integrationTargetRaisesFramesWithinCap() {
        long e = 220_000_000L;
        assertEquals(19, NightHandheldPolicy.framesForIntegration(15, e, 4000, 24));
        assertEquals(24, NightHandheldPolicy.framesForIntegration(15, 100_000_000L, 4000, 24));
        assertEquals(15, NightHandheldPolicy.framesForIntegration(15, 500_000_000L, 4000, 24));
    }

    @Test
    public void baselineIsDefaultOutsideAndroid() {
        assertFalse(NightHandheldPolicy.experimental());
    }

    @Test
    public void onlyAMaxedOutViewfinderCountsAsDarkerThanMetering() {
        assertTrue(NightHandheldPolicy.darkerThanMetering(66_000_000L, 9052, 9100));
        assertFalse(NightHandheldPolicy.darkerThanMetering(66_000_000L, 3200, 9100));
        assertFalse(NightHandheldPolicy.darkerThanMetering(10_000_000L, 9052, 9100));
    }

    @Test public void aChosenDarkerExposureIsNotBrightened() {
        assertTrue(NightHandheldPolicy.mayBrighten(0, 0));
        assertFalse(NightHandheldPolicy.mayBrighten(-0.5, 0));
        assertFalse(NightHandheldPolicy.mayBrighten(0, -3));
    }
}
