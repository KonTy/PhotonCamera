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

    @Test public void holdRampsToHalfRateAndClamps() {
        RampController r = focus(5f);
        r.hold(1);
        for (int i = 0; i <= 60; i++) r.tick(i * S / 30);
        float rate = 10f / 3f * RampController.HOLD_SCALE;
        assertEquals(5f + rate * (2f - 0.075f), r.value(), 0.05f);
        for (int i = 61; i < 600; i++) r.tick(i * S / 30);
        assertEquals(10f, r.value(), 1e-6f);
        r.hold(0);
        for (int i = 600; i < 700; i++) r.tick(i * S / 30);
        assertFalse(r.active());
    }

    private static RampController zoom() {
        RampController.Settings s = new RampController.Settings();
        s.rate = 1f;
        return new RampController(new RampController.Target(0.6f, 10f, true), s, 1f);
    }

    private static float[] run(RampController r, int fps, float deflection, float seconds) {
        r.rocker(deflection);
        int n = Math.round(seconds * fps);
        float[] z = new float[n + 1];
        z[0] = r.value();
        for (int i = 1; i <= n; i++) z[i] = r.tick(i * S / fps);
        return z;
    }

    @Test public void zoomFullDeflectionIsOneStopPerSecondAndNeverJumps() {
        RampController r = zoom();
        r.tick(0);
        float[] z = run(r, 30, 1f, 1f);
        assertTrue(z[30] <= 2.05f);
        for (int i = 1; i < z.length; i++) assertTrue(z[i] / z[i - 1] <= 1.025f);
        float[] more = run(r, 30, 1f, 3f);
        for (int i = 1; i < more.length; i++) assertTrue(more[i] / more[i - 1] <= 1.025f);
    }

    @Test public void zoomReleaseStopsWithinEaseTimeWithoutOvershoot() {
        RampController r = zoom();
        r.tick(0);
        run(r, 30, 1f, 1f);
        float at = r.value();
        r.rocker(0f);
        long t = 30 * S / 30;
        int i = 31;
        while (r.active() && i < 200) r.tick(i++ * S / 30);
        assertTrue((i - 31) / 30f <= 1.3f);
        assertTrue(r.value() >= at && r.value() < at * 1.6f);
    }

    @Test public void zoomIsFrameRateIndependent() {
        RampController a = zoom(), b = zoom();
        a.tick(0); b.tick(0);
        float za = run(a, 30, 1f, 1f)[30];
        float zb = run(b, 60, 1f, 1f)[60];
        assertEquals(za, zb, 0.03f);
    }

    @Test public void zoomClampsAtTop() {
        RampController r = zoom();
        r.tick(0);
        run(r, 30, 1f, 10f);
        assertEquals(10f, r.value(), 1e-4f);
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
        float v = r.tick(S / 2 + S / 30);
        for (int i = 2; i < 60; i++) v = r.tick(S / 2 + i * S / 30);
        assertFalse(r.active());
        assertTrue(v > moving && v < moving + 1.5f);
        assertEquals(v, r.tick(3 * S), 1e-6f);
    }

    @Test public void releaseCurveDistinguishesLinearFromCinemaEaseOut() {
        RampController.Settings lin = new RampController.Settings();
        lin.rate = 1f;
        lin.curve = new EasingCurve(0f, EasingCurve.Preset.LINEAR.strength);
        RampController.Settings cin = new RampController.Settings();
        cin.rate = 1f;
        cin.curve = new EasingCurve(0f, EasingCurve.Preset.CINEMA.strength);
        RampController rLin = new RampController(new RampController.Target(0.6f, 10f, true), lin, 1f);
        RampController rCin = new RampController(new RampController.Target(0.6f, 10f, true), cin, 1f);
        rLin.tick(0); rCin.tick(0);
        run(rLin, 60, 1f, 0.5f);
        run(rCin, 60, 1f, 0.5f);
        float startLin = rLin.value(), startCin = rCin.value();
        rLin.rocker(0f); rCin.rocker(0f);
        for (int i = 61; i <= 100; i++) {
            rLin.tick(i * S / 60);
            rCin.tick(i * S / 60);
        }
        // Half a second on, linear has stopped and cinema is still easing to rest.
        assertFalse(rLin.active());
        assertTrue(rCin.active());
        for (int i = 101; i <= 160; i++) rCin.tick(i * S / 60);
        assertFalse(rCin.active());
        assertTrue(rCin.value() - startCin > 2 * (rLin.value() - startLin));
    }

    @Test public void jumpToStartsPullFromMarkAAndClampsNegativeDt() {
        RampController r = focus(8f);
        r.jumpTo(2f);
        assertEquals(2f, r.value(), 1e-6f);
        r.pullTo(6f, 10 * S);
        // Simulate vsync timestamp slightly earlier than System.nanoTime()
        assertEquals(2f, r.tick(10 * S - 5_000_000L), 1e-6f);
        assertEquals(6f, r.tick(14 * S), 1e-4f);
        assertFalse(r.active());
    }
}
