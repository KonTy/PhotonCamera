package com.particlesdevs.photoncamera.ui.camera.pull;

import static org.junit.Assert.*;

import org.junit.Test;

public class RampControllerTest {
    private static final long S = 1_000_000_000L;

    private static RampController focus(float initial) {
        return new RampController(new RampController.Target(0f, 10f), new RampController.Settings(), initial);
    }

    @Test public void curveEndpointsMonotonicAndSymmetric() {
        for (EasingCurve c : new EasingCurve[]{EasingCurve.LINEAR, EasingCurve.IN_OUT, new EasingCurve(1f, 0f), new EasingCurve(0.4f, 0.9f)}) {
            assertEquals(0f, c.apply(0f), 1e-6);
            assertEquals(1f, c.apply(1f), 1e-6);
            float prev = 0f;
            for (int i = 1; i <= 100; i++) {
                float v = c.apply(i / 100f);
                assertTrue(v >= prev - 1e-6f);
                prev = v;
            }
        }
        EasingCurve s = new EasingCurve(0.7f, 0.7f);
        for (int i = 0; i <= 10; i++) assertEquals(1f, s.apply(i / 10f) + s.apply(1f - i / 10f), 1e-5);
        assertTrue(new EasingCurve(1f, 0f).apply(0.2f) < 0.2f);
    }

    @Test public void pullReachesTargetOnTimeAndEasesInOut() {
        RampController r = focus(0f);
        r.pullTo(10f, 0);
        r.tick(0);
        assertTrue(r.tick(S / 10) < 0.1f * 10f);
        assertEquals(5f, r.tick(S * 3 / 2), 0.01f);
        assertEquals(10f, r.tick(S * 3), 1e-4f);
        assertFalse(r.active());
    }

    @Test public void holdMovesAtFullSpanRateAndClamps() {
        RampController r = focus(5f);
        r.hold(1);
        r.tick(0);
        assertEquals(5f + 10f / 3f, r.tick(S), 1e-3f);
        r.tick(10 * S);
        assertEquals(10f, r.value(), 1e-6f);
        r.hold(0);
        assertFalse(r.active());
    }

    @Test public void rockerSpeedMapping() {
        EasingCurve in = new EasingCurve(1f, 0f);
        assertEquals(0f, RampController.rockerSpeed(0f, 0.06f, in), 0f);
        assertEquals(0f, RampController.rockerSpeed(0.05f, 0.06f, in), 0f);
        assertEquals(1f, RampController.rockerSpeed(1f, 0.06f, in), 1e-5f);
        assertEquals(-1f, RampController.rockerSpeed(-1f, 0.06f, in), 1e-5f);
        float prev = 0f;
        for (int i = 7; i <= 100; i++) {
            float v = RampController.rockerSpeed(i / 100f, 0.06f, in);
            assertTrue(v >= prev);
            prev = v;
        }
        assertTrue(RampController.rockerSpeed(0.5f, 0.06f, in) < 0.5f);
    }

    @Test public void rockerStopsOnRelease() {
        RampController r = focus(5f);
        r.rocker(1f);
        r.tick(0);
        float moving = r.tick(S / 2);
        assertTrue(moving > 5f);
        r.rocker(0f);
        assertFalse(r.active());
        assertEquals(moving, r.tick(2 * S), 1e-6f);
    }
}
