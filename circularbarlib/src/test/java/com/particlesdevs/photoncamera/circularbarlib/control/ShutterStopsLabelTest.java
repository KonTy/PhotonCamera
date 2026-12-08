package com.particlesdevs.photoncamera.circularbarlib.control;

import static org.junit.Assert.*;
import org.junit.After;
import org.junit.Test;

public class ShutterStopsLabelTest {
    @After public void reset() { ShutterStops.setAngleFirst(false); }

    @Test public void labelOrderFollowsToggle() {
        long ns = ShutterStops.shutter180(24);
        String speed = ShutterStops.label(ns, 0);
        assertEquals(speed, ShutterStops.label(ns, 0));
        String a = ShutterStops.label(ns, 24);
        assertTrue(a.startsWith(speed));
        ShutterStops.setAngleFirst(true);
        assertTrue(ShutterStops.label(ns, 24).endsWith(speed));
    }
}
