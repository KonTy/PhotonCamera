package com.particlesdevs.photoncamera.ui.camera.views;

import static org.junit.Assert.*;
import org.junit.Test;

public class TrackBoxModelTest {
    private static final float[] R = {100, 100, 200, 200};

    @Test public void alternatingScoresNeverBlinkOrStrobe() {
        TrackBoxModel m = new TrackBoxModel();
        long t = 1000;
        m.setTarget(R, t);
        for (int f = 0; f < 15; f++, t += 16) { m.setTarget(R, t); m.step(t); }
        int toggles = 0;
        boolean prevHigh = true;
        float min = 1f;
        for (int f = 0; f < 300; f++, t += 16) {
            if (f % 2 == 0) m.setTarget(R, t);
            m.step(t);
            min = Math.min(min, m.alpha);
            boolean high = m.alpha > 0.7f;
            if (high != prevHigh) toggles++;
            prevHigh = high;
        }
        assertTrue(min > 0.9f);
        assertEquals(0, toggles);
    }

    @Test public void lostTargetIsHeldDimmedThenFadesOnce() {
        TrackBoxModel m = new TrackBoxModel();
        long t = 0;
        m.setTarget(R, t);
        for (; t < 300; t += 16) m.step(t);
        assertTrue(m.alpha > 0.4f && m.alpha < 1f);
        for (; t < 480; t += 16) assertTrue(m.step(t));
        for (; t < 1000; t += 16) m.step(t);
        assertEquals(0f, m.alpha, 0f);
        assertFalse(m.step(t));
    }

    @Test public void alphaStepsAreRateLimited() {
        TrackBoxModel m = new TrackBoxModel();
        long t = 0;
        m.setTarget(R, t);
        float prev = m.alpha;
        for (; t < 1500; t += 16) {
            if (t > 600 && t < 700) m.setTarget(R, t);
            m.step(t);
            assertTrue(Math.abs(m.alpha - prev) <= 16 / 150f + 1e-4f);
            prev = m.alpha;
        }
    }

    @Test public void restingBoxDoesNotJitter() {
        TrackBoxModel m = new TrackBoxModel();
        long t = 0;
        m.setTarget(R, t);
        for (int f = 0; f < 120; f++, t += 16) {
            m.setTarget(new float[]{R[0] + (f % 2), R[1], R[2] + (f % 2), R[3]}, t);
            m.step(t);
        }
        assertEquals(100.5f, m.rect[0], 1f);
    }
}
