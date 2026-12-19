package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WindowOrientationPolicyTest {
    @Test public void reportedSequenceReturnsToStepTwoRotation() {
        WindowOrientationPolicy p = new WindowOrientationPolicy();
        p.update(0);                       // step 2: portrait, USB down
        boolean step2 = p.isReverse();
        assertFalse(step2);
        p.update(300); p.update(270);      // USB right landscape
        assertFalse(p.isReverse());
        p.update(180);                     // upside down
        assertFalse(p.isReverse());
        assertTrue(p.update(90));          // step 3: USB left -> reverse landscape
        assertTrue(p.isReverse());
        assertTrue(p.update(0));           // step 4: portrait again
        assertEquals(step2, p.isReverse());
    }

    @Test public void hysteresisAndFlatReadings() {
        WindowOrientationPolicy p = new WindowOrientationPolicy();
        assertFalse(p.update(45));         // not yet inside the entry band
        p.update(90);
        assertFalse(p.update(50));         // still inside the leave band
        assertFalse(p.update(-1));         // flat keeps state
        assertTrue(p.isReverse());
        assertTrue(p.update(20));
    }
}
