package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** Checks the composed screen-to-sensor transform, not just the rotation angle. */
@RunWith(RobolectricTestRunner.class)
public class PreviewRotationTest {
    private static final float[] OPPO_ROTATED_WITH_Y_FLIP = {
            0, -1, 0, 0, -1, 0, 0, 0, 0, 0, 1, 0, 1, 1, 0, 1};
    private static final float[] Y_FLIP = {
            1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1};
    private static final float[] NO_Y_FLIP = {
            1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    private static final float[] ROTATED_NO_Y_FLIP = {
            0, -1, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1};
    private static final float[] CROPPED_Y_FLIP = {
            .9f, 0, 0, 0, 0, -.9f, 0, 0, 0, 0, 1, 0, .05f, .95f, 0, 1};
    private static final float[][] TRANSFORMS = {
            OPPO_ROTATED_WITH_Y_FLIP, Y_FLIP, NO_Y_FLIP, ROTATED_NO_Y_FLIP, CROPPED_Y_FLIP};

    /** Linear part of screen -> camera buffer coordinates (row 0 on top), as the shaders compute it. */
    private static double[][] screenToBuffer(PreviewOrientation o) {
        double[][] inverse = {{o.inversePosition[0], o.inversePosition[4]},
                {o.inversePosition[1], o.inversePosition[5]}};
        double[][] quad = {{1, 0}, {0, o.flipTextureV ? 1 : -1}};
        double a = o.st[0], b = o.st[4], c = o.st[1], d = o.st[5];
        double scale = Math.sqrt(Math.abs(a * d - b * c));
        double[][] surface = {{a / scale, b / scale}, {c / scale, d / scale}};
        return multiply(surface, multiply(quad, inverse));
    }

    /** Screen -> buffer map that shows the buffer rotated clockwise by the JPEG orientation. */
    private static double[][] expected(int sensor, int display, boolean mirrored) {
        double radians = Math.toRadians(((sensor - 90 * display) % 360 + 360) % 360);
        double[][] rotation = {{Math.cos(radians), -Math.sin(radians)},
                {Math.sin(radians), Math.cos(radians)}};
        double[][] bufferFlip = {{1, 0}, {0, -1}};
        double[][] screen = {{mirrored ? -1 : 1, 0}, {0, 1}};
        return multiply(bufferFlip, multiply(rotation, screen));
    }

    private static double[][] multiply(double[][] x, double[][] y) {
        double[][] out = new double[2][2];
        for (int i = 0; i < 2; i++)
            for (int j = 0; j < 2; j++)
                out[i][j] = x[i][0] * y[0][j] + x[i][1] * y[1][j];
        return out;
    }

    private static double det(double[][] m) {
        return m[0][0] * m[1][1] - m[0][1] * m[1][0];
    }

    @Test public void backCameraIsNeverMirroredAndFrontIsMirroredOnScreenXOnly() {
        for (float[] st : TRANSFORMS) {
            for (int sensor : new int[]{90, 270}) {
                for (int display = 0; display < 4; display++) {
                    for (boolean mirrored : new boolean[]{false, true}) {
                        PreviewOrientation o = PreviewOrientation.of(st, sensor, display, mirrored);
                        double[][] actual = screenToBuffer(o);
                        String label = java.util.Arrays.toString(st) + " sensor " + sensor
                                + " display " + display + " mirrored " + mirrored;
                        double[][] want = expected(sensor, display, mirrored);
                        for (int i = 0; i < 2; i++)
                            for (int j = 0; j < 2; j++)
                                assertEquals(label, want[i][j], actual[i][j], 1e-5);
                        assertEquals(label, mirrored ? 1 : -1, Math.signum(det(actual)), 0);
                    }
                }
            }
        }
    }

    @Test public void retainedOppoTransformMatchesTheBackCameraInBothLandscapes() {
        PreviewOrientation reverse = PreviewOrientation.of(OPPO_ROTATED_WITH_Y_FLIP, 90, 1, false);
        assertEquals(90, reverse.rotation);
        assertTrue(reverse.flipTextureV);
        PreviewOrientation landscape = PreviewOrientation.of(OPPO_ROTATED_WITH_Y_FLIP, 90, 3, false);
        assertEquals(270, landscape.rotation);
        assertEquals(0, PreviewOrientation.of(OPPO_ROTATED_WITH_Y_FLIP, 90, 0, false).rotation);
        assertEquals(180, PreviewOrientation.of(OPPO_ROTATED_WITH_Y_FLIP, 90, 2, false).rotation);
    }

    @Test public void mirrorOnlyNegatesScreenXAndKeepsTheInverseConsistent() {
        PreviewOrientation plain = PreviewOrientation.of(OPPO_ROTATED_WITH_Y_FLIP, 270, 1, false);
        PreviewOrientation mirrored = PreviewOrientation.of(OPPO_ROTATED_WITH_Y_FLIP, 270, 1, true);
        assertEquals(plain.rotation, mirrored.rotation);
        assertArrayEquals(plain.rotationMatrix, mirrored.rotationMatrix, 0f);
        for (int i = 0; i < 16; i += 4) assertEquals(-plain.position[i], mirrored.position[i], 0f);
        assertEquals(plain.position[1], mirrored.position[1], 0f);
        assertEquals(1f, mirrored.position[0] * mirrored.inversePosition[0]
                + mirrored.position[4] * mirrored.inversePosition[1], 1e-6f);
    }
}
