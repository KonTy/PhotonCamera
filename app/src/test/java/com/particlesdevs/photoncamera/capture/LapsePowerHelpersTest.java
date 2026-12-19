package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.*;

import org.junit.Test;

public class LapsePowerHelpersTest {
    @Test public void idleSleepsOnlyWhenWorthIt() {
        assertEquals(0L, IdleShotPlanner.sleepMs(3_000L));
        assertEquals(0L, IdleShotPlanner.sleepMs(-5L));
        assertEquals(8_500L, IdleShotPlanner.sleepMs(10_000L));
    }

    @Test public void telemetryDrainAndFormat() {
        assertTrue(Double.isNaN(LapseTelemetry.drainPerHour(80, 79, 30_000L)));
        assertEquals(2.0, LapseTelemetry.drainPerHour(80, 79, 1_800_000L), 1e-9);
        assertEquals(42.5f, LapseTelemetry.zoneCelsius(42_500L), 0f);
        assertEquals(-1f, LapseTelemetry.zoneCelsius(0L), 0f);
        assertEquals("Lapse telemetry: shot=3 t=30s batt=79% drain=n/a%/h battTemp=31.5C cpuTemp=n/a charging=false",
                LapseTelemetry.line(3, 30_000L, 80, 79, 315, -1f, false));
        assertTrue(LapseTelemetry.line(4, 1_800_000L, 80, 79, 300, 40f, true)
                .contains("drain=2.00%/h"));
    }

    @Test public void deviceCloseOnlyWhenEnabledAndGapIsLong() {
        assertEquals(0L, IdleClosePlanner.closedMs(false, false, 120_000L));
        assertEquals(0L, IdleClosePlanner.closedMs(true, true, 120_000L));
        assertEquals(0L, IdleClosePlanner.closedMs(true, false, 49_999L));
        assertEquals(46_000L, IdleClosePlanner.closedMs(true, false, 50_000L));
    }

    @Test public void gyroLatencyClampedToFifo() {
        assertEquals(0, HikeGyroBatching.maxLatencyUs(0, 20_000, 10_000_000));
        assertEquals(2_000_000, HikeGyroBatching.maxLatencyUs(100, 20_000, 10_000_000));
        assertEquals(10_000_000, HikeGyroBatching.maxLatencyUs(10_000, 20_000, 10_000_000));
    }

    @Test public void deflickerRemovesFlickerKeepsRamp() {
        double[] flicker = {0.4, 0.5, 0.4, 0.5, 0.4, 0.5, 0.4, 0.5, 0.4, 0.5};
        double[] g = LapseDeflicker.gains(flicker);
        double lo = 9, hi = 0;
        for (int i = 2; i < 8; i++) { double v = flicker[i] * g[i]; lo = Math.min(lo, v); hi = Math.max(hi, v); }
        assertTrue(hi - lo < 0.1 * 0.5);
        double[] ramp = new double[20];
        for (int i = 0; i < 20; i++) ramp[i] = 0.2 + 0.02 * i;
        double[] r = LapseDeflicker.gains(ramp);
        for (int i = 4; i < 16; i++) assertEquals(1.0, r[i], 0.02);
    }

    @Test public void deflickerBoundsAndEdges() {
        assertEquals(1.0, LapseDeflicker.gains(new double[]{0.3})[0], 0);
        double[] g = LapseDeflicker.gains(new double[]{0.5, 0.5, 0.0, Double.NaN, 0.5, 0.01, 0.5});
        assertEquals(1.0, g[2], 0); assertEquals(1.0, g[3], 0);
        for (double v : g) assertTrue(v >= 0.8 && v <= 1.25);
    }

    @Test public void stopWhileDeviceClosedReopensOnlyWhenTheCameraIsStillShowing() {
        assertTrue(IdleClosePlanner.reopenOnStop(true, true, false));
        assertFalse(IdleClosePlanner.reopenOnStop(false, true, false));
        assertFalse(IdleClosePlanner.reopenOnStop(true, false, false));
        assertFalse(IdleClosePlanner.reopenOnStop(true, true, true));
    }
}
