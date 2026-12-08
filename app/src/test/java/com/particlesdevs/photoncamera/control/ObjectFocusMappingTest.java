package com.particlesdevs.photoncamera.control;

import static org.junit.Assert.*;
import org.junit.Test;

public class ObjectFocusMappingTest {
    @Test public void gateRateLimitsAndIgnoresJitter() {
        ObjectFocusGate g = new ObjectFocusGate();
        assertTrue(g.accept(0, 100, 100, 1000));
        assertFalse(g.accept(100, 400, 400, 1000));
        assertFalse(g.accept(300, 105, 100, 1000));
        assertTrue(g.accept(400, 300, 100, 1000));
    }

    @Test public void centreMapsToCropCentreInEveryOrientation() {
        for (int so : new int[]{90, 270}) for (int rot : new int[]{0, 90, 180, 270}) for (boolean m : new boolean[]{false, true}) {
            int[] r = TouchFocus.mapTapToCrop(540, 1200, 1080, 2400, 100, 200, 4000, 3000, so, rot, m);
            assertNotNull(r);
            assertEquals(2100, r[0] + r[2] / 2.0, r[2]);
            assertEquals(1700, r[1] + r[2] / 2.0, r[2]);
        }
    }

    @Test public void boxMovesRightMovesRegionAlongOneSensorAxis() {
        int[] a = TouchFocus.mapTapToCrop(300, 1200, 1080, 2400, 0, 0, 4000, 3000, 90, 90, false);
        int[] b = TouchFocus.mapTapToCrop(700, 1200, 1080, 2400, 0, 0, 4000, 3000, 90, 90, false);
        assertTrue(a[0] != b[0] ^ a[1] != b[1]);
    }
}
