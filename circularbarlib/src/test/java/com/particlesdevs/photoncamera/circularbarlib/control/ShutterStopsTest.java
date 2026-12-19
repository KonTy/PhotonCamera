package com.particlesdevs.photoncamera.circularbarlib.control;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public class ShutterStopsTest {
    private static final long MIN = 20_000L, MAX = 30L * ShutterStops.SEC_NS;

    @Test public void listContainsVideoAndFlickerStops() {
        List<Long> s = ShutterStops.stops(MIN, MAX, 0);
        for (int d : new int[]{48, 50, 120, 180, 240, 60, 100, 125})
            assertTrue("1/" + d, s.contains(ShutterStops.recip(d)));
        for (int i = 1; i < s.size(); i++) assertTrue(s.get(i) > s.get(i - 1));
    }

    @Test public void shutter180PerFps() {
        int[][] cases = {{24, 48}, {25, 50}, {30, 60}, {60, 120}, {120, 240}, {240, 480}};
        for (int[] c : cases) {
            assertEquals(ShutterStops.recip(c[1]), ShutterStops.shutter180(c[0]));
            assertTrue(ShutterStops.is180(ShutterStops.recip(c[1]), c[0]));
            assertTrue(ShutterStops.stops(MIN, MAX, c[0]).contains(ShutterStops.shutter180(c[0])));
        }
    }

    @Test public void longerThanFrameIsClamped() {
        List<Long> s = ShutterStops.stops(MIN, MAX, 30);
        assertTrue(s.get(s.size() - 1) <= ShutterStops.recip(30));
        assertEquals(ShutterStops.recip(30), ShutterStops.clamp(ShutterStops.SEC_NS, MIN, MAX, 30));
        assertEquals(MAX, ShutterStops.clamp(MAX * 2, MIN, MAX, 0));
        assertEquals(MIN, ShutterStops.clamp(1, MIN, MAX, 0));
    }

    @Test public void angleRoundTrips() {
        for (int fps : new int[]{24, 30, 60, 120})
            for (double a : ShutterStops.ANGLE_PRESETS)
                assertEquals(a, ShutterStops.nsToAngle(ShutterStops.angleToNs(a, fps), fps), 0.01);
    }

    @Test public void parsing() {
        assertEquals(ShutterStops.recip(180), ShutterStops.parse("180", 24));
        assertEquals(ShutterStops.recip(180), ShutterStops.parse("1/180", 0));
        assertEquals(ShutterStops.recip(48), ShutterStops.parse("180\u00b0", 24));
        assertEquals(500_000_000L, ShutterStops.parse("0.5s", 0));
        assertEquals(-1, ShutterStops.parse("abc", 0));
        assertEquals("1/180", ShutterStops.format(ShutterStops.recip(180)));
    }

    @Test public void nearestAndFine() {
        List<Long> s = ShutterStops.stops(MIN, MAX, 0);
        assertEquals(ShutterStops.recip(125), ShutterStops.nearest(ShutterStops.SEC_NS / 127, s));
        assertTrue(ShutterStops.fineStep(ShutterStops.recip(100), 1) > ShutterStops.recip(100));
    }
}
