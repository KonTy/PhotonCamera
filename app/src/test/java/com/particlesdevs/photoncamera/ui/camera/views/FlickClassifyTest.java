package com.particlesdevs.photoncamera.ui.camera.views;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FlickClassifyTest {
    @Test public void fastAlongAxisIsFlick() {
        assertEquals(-1, FlickLinearLayout.classify(-2000f, 100f, 1000f));
        assertEquals(1, FlickLinearLayout.classify(2000f, -100f, 1000f));
    }

    @Test public void slowOrDiagonalIsIgnored() {
        assertEquals(0, FlickLinearLayout.classify(500f, 0f, 1000f));
        assertEquals(0, FlickLinearLayout.classify(1500f, 1400f, 1000f));
    }
}
