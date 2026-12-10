package com.particlesdevs.photoncamera.ui.camera.viewmodel;

import static org.junit.Assert.*;

import org.junit.Test;

public class QuickThumbGateTest {
    @Test public void quickThumbOnlyBeforeFinal() {
        QuickThumbGate g = new QuickThumbGate();
        assertFalse(g.allowed());
        g.begin();
        assertTrue(g.allowed());
        g.finalRequested();
        assertFalse(g.allowed());
        g.begin();
        assertTrue(g.allowed());
    }
}
