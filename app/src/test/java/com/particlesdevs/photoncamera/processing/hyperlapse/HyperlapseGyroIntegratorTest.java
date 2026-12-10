package com.particlesdevs.photoncamera.processing.hyperlapse;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class HyperlapseGyroIntegratorTest {
    private static List<HyperlapseGyroPath.Sample> run(double sign, boolean batched) {
        HyperlapseGyroIntegrator g = new HyperlapseGyroIntegrator(1_000L, sign);
        long[] ts = new long[1001];
        for (int i = 0; i <= 1000; i++) ts[i] = 1_000L + i * 20_000_000L; // 50 Hz for 20 s
        // Constant 0.1 rad/s: the batched case delivers the same events in 5 s bursts.
        for (long t : ts) g.onGyro(t, 0.1);
        return g.samples();
    }

    @Test public void constantRateGivesLinearRoll() {
        List<HyperlapseGyroPath.Sample> s = run(1, false);
        HyperlapseGyroPath.Sample last = s.get(s.size() - 1);
        assertEquals(20_000_000L, last.timestampUs());
        assertEquals(2.0, last.rollRadians(), 1e-6);
        assertTrue(s.size() <= 201);
    }

    @Test public void signFlipsRollAndStallsAreNotIntegrated() {
        assertEquals(-2.0, run(-1, false).get(run(-1, false).size() - 1).rollRadians(), 1e-6);
        HyperlapseGyroIntegrator g = new HyperlapseGyroIntegrator(0, 1);
        g.onGyro(0, 1.0);
        g.onGyro(10_000_000_000L, 1.0); // 10 s FIFO stall
        g.onGyro(10_200_000_000L, 1.0);
        assertEquals(0.2, g.samples().get(g.samples().size() - 1).rollRadians(), 1e-9);
    }

    @Test public void lateAndDuplicateEventsAreIgnored() {
        HyperlapseGyroIntegrator g = new HyperlapseGyroIntegrator(0, 1);
        g.onGyro(100_000_000L, 1.0);
        g.onGyro(100_000_000L, 1.0);
        g.onGyro(50_000_000L, 1.0);
        g.onGyro(200_000_000L, 1.0);
        assertEquals(0.1, g.samples().get(g.samples().size() - 1).rollRadians(), 1e-9);
    }

    @Test public void threeAxisIntegratesYawAndPitchIndependently() {
        HyperlapseGyroIntegrator g = new HyperlapseGyroIntegrator(0, 1);
        g.onGyro(0, 0.5, 1.0, 0.0);
        g.onGyro(1_000_000_000L, 0.5, 1.0, 0.0);
        var last = g.samples().get(g.samples().size() - 1);
        assertEquals(1.0, last.yawRadians(), 1e-9);
        assertEquals(0.5, last.pitchRadians(), 1e-9);
        assertEquals(0.0, last.rollRadians(), 1e-9);
    }
}
