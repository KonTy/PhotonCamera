package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class StealthDotPlannerTest {
    @Test
    public void blinksOnLongerThanOff() {
        assertTrue(StealthDotPlanner.blinkOn(0));
        assertTrue(StealthDotPlanner.blinkOn(999));
        assertTrue(StealthDotPlanner.blinkOn(1499));
        assertFalse(StealthDotPlanner.blinkOn(1500));
        assertFalse(StealthDotPlanner.blinkOn(1999));
        assertTrue(StealthDotPlanner.blinkOn(2000));
    }

    @Test
    public void movesEveryIntervalAndNeverRepeatsAPosition() {
        assertEquals(0, StealthDotPlanner.step(StealthDotPlanner.MOVE_INTERVAL_MS - 1));
        assertEquals(1, StealthDotPlanner.step(StealthDotPlanner.MOVE_INTERVAL_MS));
        Set<String> seen = new HashSet<>();
        float minX = 1f, maxX = 0f, minY = 1f, maxY = 0f;
        for (int i = 0; i < 300; i++) {
            float[] p = StealthDotPlanner.position(i);
            assertTrue(p[0] >= 0.05f && p[0] <= 0.95f && p[1] >= 0.05f && p[1] <= 0.95f);
            assertTrue("repeat at " + i, seen.add(p[0] + "," + p[1]));
            minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]);
        }
        assertTrue(maxX - minX > 0.7f && maxY - minY > 0.7f);
    }

    @Test
    public void consecutivePositionsAreFarApart() {
        for (int i = 0; i < 50; i++) {
            float[] a = StealthDotPlanner.position(i), b = StealthDotPlanner.position(i + 1);
            assertTrue(Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) > 0.1f);
        }
    }

    @Test
    public void stoppedRecorderBlinksFastWhileRunningBlinksSlow() {
        assertEquals(StealthDotPlanner.Indicator.WARNING, StealthDotPlanner.indicator(false, 0));
        assertEquals(StealthDotPlanner.Indicator.HIDDEN, StealthDotPlanner.indicator(false, 200));
        assertEquals(StealthDotPlanner.Indicator.DOT, StealthDotPlanner.indicator(true, 0));
        assertEquals(StealthDotPlanner.Indicator.HIDDEN, StealthDotPlanner.indicator(true, 1600));
    }

    @org.junit.Test public void overlayDrawsOnlyPureRedDotInEveryState() {
        for (boolean rec : new boolean[]{true, false}) {
            for (long t = 0; t < 20_000; t += 100) {
                StealthDotPlanner.Frame f = StealthDotPlanner.frame(rec, t);
                if (f.visible) org.junit.Assert.assertEquals(0xFFFF0000, f.color);
            }
        }
        org.junit.Assert.assertTrue(StealthDotPlanner.frame(false, 0).visible);
        org.junit.Assert.assertFalse(StealthDotPlanner.frame(false, 200).visible);
        org.junit.Assert.assertTrue(StealthDotPlanner.shouldAutoExit(6000));
        org.junit.Assert.assertFalse(StealthDotPlanner.shouldAutoExit(1000));
    }
}
