package com.particlesdevs.photoncamera.control;

import static org.junit.Assert.*;
import org.junit.Test;

public class EyeFaceBoxesTest {
    @Test public void faceIsCentredOnEyesAndEyeSitsInUpperFace() {
        float[] f = new float[4], e = new float[3];
        assertTrue(EyeFaceBoxes.derive(100, 80, 20, 200, 160, f, e));
        assertEquals(100f, (f[0] + f[2]) / 2, 0.01f);
        assertEquals(44f, f[2] - f[0], 0.01f);
        assertTrue(f[1] < 80 && f[3] > 80);
        assertEquals(90f, e[0], 0.01f);
        assertEquals(80f, e[1], 0.01f);
        assertTrue(e[1] > f[1] && e[1] < (f[1] + f[3]) / 2);
        assertEquals(5f, e[2], 0.01f);
    }

    @Test public void faceIsClampedToTheFrame() {
        float[] f = new float[4], e = new float[3];
        assertTrue(EyeFaceBoxes.derive(5, 5, 20, 200, 160, f, e));
        assertEquals(0f, f[0], 0f);
        assertEquals(0f, f[1], 0f);
    }

    @Test public void rejectsTinyOrInvalidInput() {
        float[] f = new float[4], e = new float[3];
        assertFalse(EyeFaceBoxes.derive(10, 10, 1, 100, 100, f, e));
        assertFalse(EyeFaceBoxes.derive(10, 10, Float.NaN, 100, 100, f, e));
        assertFalse(EyeFaceBoxes.derive(10, 10, 20, 0, 100, f, e));
        assertFalse(EyeFaceBoxes.derive(500, 10, 20, 100, 100, f, e));
    }
}
