package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UprightSwipeTest {
    private static final int W = 3168, H = 1440;

    @Test public void swipeUpFromTheBottomAsHeldLeaves() {
        assertTrue(UprightSwipe.leaves(-90, 3100, 700, 2300, 720, W, H));
        assertTrue(UprightSwipe.leaves(90, 60, 700, 900, 720, W, H));
    }

    @Test public void otherGesturesStayWithTheCamera() {
        assertFalse("downwards", UprightSwipe.leaves(-90, 2300, 700, 3100, 700, W, H));
        assertFalse("from the top half", UprightSwipe.leaves(-90, 1500, 700, 600, 700, W, H));
        assertFalse("sideways", UprightSwipe.leaves(-90, 3100, 200, 2900, 1200, W, H));
        assertFalse("a tap", UprightSwipe.leaves(-90, 3100, 700, 3095, 702, W, H));
        assertFalse("landscape", UprightSwipe.leaves(0, 1500, 1400, 1500, 200, W, H));
    }
}
