package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertEquals;

import java.util.Random;
import org.junit.Test;

public class NightDownscaleTest {
    @Test
    public void flatStaysFlatAndNoiseHalves() {
        int w = 256, h = 256;
        Random r = new Random(5);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            int v = Math.max(0, Math.min(255, (int) Math.round(60 + r.nextGaussian() * 8)));
            px[i] = 0xFF000000 | (v << 16) | (v << 8) | v;
        }
        int[] o = NightDownscale.box2x(px, w, h);
        assertEquals(w * h / 4, o.length);
        assertEquals(60, std(px)[0], 1.5);
        assertEquals(4.0, std(o)[1], 0.6);
        assertEquals(8.0, std(px)[1], 0.6);
    }

    private static double[] std(int[] a) {
        double m = 0, s = 0;
        for (int p : a) m += p & 255;
        m /= a.length;
        for (int p : a) s += ((p & 255) - m) * ((p & 255) - m);
        return new double[]{m, Math.sqrt(s / a.length)};
    }
}
