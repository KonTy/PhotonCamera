package com.particlesdevs.photoncamera.ui.camera.controls;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DialHapticsTest {
    @Test public void selectionOrder() {
        assertEquals(DialHaptics.Kind.PRIMITIVE_TICK, DialHaptics.choose(true, true, true));
        assertEquals(DialHaptics.Kind.PRIMITIVE_LOW_TICK, DialHaptics.choose(false, true, true));
        assertEquals(DialHaptics.Kind.EFFECT_TICK, DialHaptics.choose(false, false, true));
        assertEquals(DialHaptics.Kind.ONE_SHOT, DialHaptics.choose(false, false, false));
    }
}
