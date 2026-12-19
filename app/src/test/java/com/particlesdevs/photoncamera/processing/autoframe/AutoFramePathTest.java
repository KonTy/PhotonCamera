package com.particlesdevs.photoncamera.processing.autoframe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AutoFramePathTest {
    private static final long FRAME = 33_333_333L;

    private static AutoFramePath path() {
        return new AutoFramePath(new AutoFramePath.Config());
    }

    @Test
    public void cropSizes() {
        double[] land = AutoFramePath.cropFor(7680, 4320, 16.0 / 9, 0.5);
        assertEquals(0.5, land[0], 1e-9);
        assertEquals(0.5, land[1], 1e-9);
        double[] port = AutoFramePath.cropFor(7680, 4320, 9.0 / 16, 1.0);
        assertEquals(0.3164, port[0], 1e-3);
        assertEquals(1.0, port[1], 1e-9);
    }

    @Test
    public void subjectInsideDeadZoneKeepsCropStill() {
        AutoFramePath p = path();
        long t = 0;
        p.update(t, new double[]{0.5, 0.5});
        for (int i = 0; i < 90; i++) {
            t += FRAME;
            p.update(t, new double[]{0.51, 0.5});
        }
        assertEquals(0.5, p.crop().cx, 0.01);
    }

    @Test
    public void followsWithoutOvershootAndStaysInFrame() {
        AutoFramePath p = path();
        long t = 0;
        p.update(t, new double[]{0.5, 0.5});
        double prev = 0.5;
        for (int i = 0; i < 600; i++) {
            t += FRAME;
            AutoFramePath.Crop c = p.update(t, new double[]{0.9, 0.5});
            assertTrue(c.cx >= prev - 1e-9);
            assertTrue(c.cx + c.w / 2 <= 1 + 1e-9);
            prev = c.cx;
        }
        assertEquals(0.75, p.crop().cx, 0.02);
    }

    @Test
    public void lostHoldsThenRecentres() {
        AutoFramePath p = path();
        long t = 0;
        p.update(t, new double[]{0.5, 0.5});
        for (int i = 0; i < 300; i++) {
            t += FRAME;
            p.update(t, new double[]{0.8, 0.5});
        }
        double at = p.crop().cx;
        for (int i = 0; i < 30; i++) {
            t += FRAME;
            p.update(t, null);
        }
        assertEquals(at, p.crop().cx, 0.02);
        for (int i = 0; i < 400; i++) {
            t += FRAME;
            p.update(t, null);
        }
        assertEquals(0.5, p.crop().cx, 0.02);
    }

    @Test
    public void rotationMapsCropCentreToSensor() {
        AutoFramePath.Crop c = path().crop();
        double[] s0 = AutoFramePath.sensorPoint(c, 0.5, 0.5, 0);
        assertEquals(0.5, s0[0], 1e-9);
        assertEquals(0.5, s0[1], 1e-9);
        double[] s90 = AutoFramePath.sensorPoint(c, 0.5, 0.5, 90);
        assertEquals(0.5, s90[0], 1e-9);
        assertEquals(0.5, s90[1], 1e-9);
    }
}
