package com.particlesdevs.photoncamera.processing.eis;

import static org.junit.Assert.*;

import org.junit.Test;

public class EisMathTest {
    private static final double F = 2760.0;

    @Test public void cameraQuarterTurnDoesNotSwapSensorAxesOrLoseTextureCrop() {
        float[] m = {0,-1,0,0, -1,0,0,0, 0,0,1,0, 1,1,0,1};
        EisGlRenderer.sensorTextureTransform(m);
        assertArrayEquals(new float[]{1,0,0,0, 0,-1,0,0, 0,0,1,0, 0,1,0,1}, m, 1e-6f);
        float[] cropped = {0,.8f,0,0, .9f,0,0,0, 0,0,1,0, .05f,.1f,0,1};
        EisGlRenderer.sensorTextureTransform(cropped);
        assertArrayEquals(new float[]{.9f,0,0,0, 0,-.8f,0,0, 0,0,1,0, .05f,.9f,0,1}, cropped, 1e-6f);
    }

    @Test public void previewMatchesRecordingAtCenterAndTracksMicroJitterOnBothAxes() {
        WarpModel m = model(WarpModel.zoomForCrop(0.15));
        for (double sign : new double[]{-1, 0, 1}) {
            double[] r = Quat.exp(0.002 * sign, -0.003 * sign, 0.01 * sign).matrix();
            float[] a = new float[16];
            m.previewTransform(r, a);
            for (double u : new double[]{0.35, 0.5, 0.65}) {
                double v = 1.0 - u;
                double[] actual = m.outputToSource(r, u * m.width, v * m.height);
                assertEquals(actual[0], (u * a[0] + v * a[4] + a[12]) * m.width, 0.6);
                assertEquals(actual[1], (u * a[1] + v * a[5] + a[13]) * m.height, 0.6);
            }
        }
    }

    private static WarpModel model(double zoom) {
        return new WarpModel(3840, 2160, F, F, 1920, 1080, zoom);
    }

    @Test
    public void gyroIntegrationRecoversConstantRotationAndInterpolates() {
        GyroIntegrator g = new GyroIntegrator();
        double rate = 1.2; // rad/s about camera y
        for (long t = 0; t <= 2_000_000_000L; t += 2_500_000L) g.add(t, 0, rate, 0);
        Quat q = g.orientationAt(1_000_000_000L + 1_234_567L);
        double[] v = q.log();
        assertEquals(rate * 1.001234567, v[1], 1e-6);
        assertEquals(0, v[0], 1e-9);
        assertNull(g.orientationAt(2_500_000_000L));
        assertNull(g.orientationAt(-1));
    }

    @Test
    public void gyroGapsAreNotIntegratedAcrossAndPruningKeepsQueries() {
        GyroIntegrator g = new GyroIntegrator();
        g.add(0, 0, 1, 0);
        g.add(1_000_000_000L, 0, 1, 0);
        assertEquals(0.0, g.latest().angle(), 1e-12);
        g.add(1_002_500_000L, 0, 1, 0);
        g.add(1_005_000_000L, 0, 1, 0);
        g.pruneBefore(1_003_000_000L);
        assertNotNull(g.orientationAt(1_003_000_000L));
    }

    @Test
    public void axisMapForPortraitBackCamera() {
        double[] c = AxisMap.toCamera(0.1, 0.2, 0.3, 90);
        assertArrayEquals(new double[]{-0.2, -0.1, -0.3}, c, 1e-12);
        double[] d = AxisMap.toDevice(c[0], c[1], c[2], 90);
        assertArrayEquals(new double[]{0.1, 0.2, 0.3}, d, 1e-12);
        double[] c270 = AxisMap.toCamera(0.1, 0.2, 0.3, 270);
        assertArrayEquals(new double[]{0.2, 0.1, -0.3}, c270, 1e-12);
    }

    @Test
    public void identityRotationOnlyZooms() {
        WarpModel m = model(1.25);
        double[] id = Quat.IDENTITY.matrix();
        double[] p = m.outputToSource(id, 1920 + 500, 1080 - 250);
        assertEquals(1920 + 400, p[0], 1e-6);
        assertEquals(1080 - 200, p[1], 1e-6);
    }

    @Test
    public void rotationShiftsContentByFocalTimesTangent() {
        WarpModel m = model(1.0);
        double a = Math.toRadians(2);
        double[] r = Quat.exp(0, a, 0).matrix();
        double[] p = m.outputToSource(r, 1920, 1080);
        assertEquals(1920 + F * Math.tan(a), p[0], 1e-6);
        assertEquals(1080, p[1], 1e-6);
        double[] back = m.sourceToOutput(r, p[0], p[1]);
        assertEquals(1920, back[0], 1e-6);
        assertEquals(1080, back[1], 1e-6);
    }

    @Test
    public void guardLimitIsTightAndRespected() {
        WarpModel m = model(WarpModel.zoomForCrop(0.15));
        CropGuard guard = new CropGuard(m);
        double[] v = {0, Math.toRadians(30), 0};
        double k = guard.maxScale(v);
        assertTrue(k > 0 && k < 1);
        assertTrue(m.coversOutput(Quat.exp(0, v[1] * k, 0).matrix(), CropGuard.MARGIN * 0.999));
        assertFalse(m.coversOutput(Quat.exp(0, v[1] * k * 1.05, 0).matrix(), CropGuard.MARGIN));
        assertEquals(4.0, guard.maxScale(new double[]{0, 0, 0}), 0);
    }
}
