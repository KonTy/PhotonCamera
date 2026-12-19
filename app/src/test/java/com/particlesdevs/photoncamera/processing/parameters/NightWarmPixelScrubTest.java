package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import org.junit.Test;

public class NightWarmPixelScrubTest {
    static short toHalf(float f) {
        int bits = Float.floatToIntBits(f), s = (bits >>> 16) & 0x8000;
        int a = bits & 0x7fffffff;
        if (a == 0) return (short) s;
        int e = ((a >> 23) & 0xff) - 127 + 15, m = a & 0x7fffff;
        if (e <= 0) {
            if (e < -10) return (short) s;
            m |= 0x800000;
            return (short) (s | ((m >> (14 - e)) ));
        }
        return (short) (s | (e << 10) | (m >> 13));
    }

    @Test
    public void removesWarmPixelsKeepsStarAndLine() {
        int w = 256, h = 256;
        float mean = 3e-4f, sig = 1e-4f;
        Random r = new Random(7);
        float[] img = new float[w * h];
        for (int i = 0; i < img.length; i++) img[i] = mean + sig * (float) r.nextGaussian();
        boolean[] warm = new boolean[w * h];
        int nWarm = 0;
        for (int i = 0; i < img.length; i++) {
            int x = i % w, y = i / w;
            boolean inStar = x >= 100 && x <= 102 && y >= 100 && y <= 102;
            boolean onLine = x == 200 && y >= 20 && y <= 200;
            if (!inStar && !onLine && x > 3 && y > 3 && x < w - 4 && y < h - 4 && r.nextFloat() < 0.005f) {
                img[i] += 10 * sig;
                warm[i] = true;
                nWarm++;
            }
        }
        for (int y = 100; y <= 102; y++) for (int x = 100; x <= 102; x++) img[y * w + x] += 40 * sig;
        for (int y = 20; y <= 200; y++) img[y * w + 200] += 30 * sig;

        ByteBuffer b = ByteBuffer.allocate(w * h * 2).order(ByteOrder.nativeOrder());
        for (int i = 0; i < img.length; i++) b.putShort(i * 2, toHalf(img[i]));
        int fixed = NightWarmPixelScrub.scrub(b, w, h, 0, 0);

        int remaining = 0;
        for (int i = 0; i < img.length; i++) {
            if (warm[i] && NightNoiseProbe.half(b.getShort(i * 2)) - mean > 5 * sig) remaining++;
        }
        assertTrue("fixed=" + fixed, fixed >= 0.8 * nWarm);
        assertTrue("remaining=" + remaining + " of " + nWarm, remaining <= 0.15 * nWarm);
        assertTrue("false positives: " + fixed + " vs " + nWarm, fixed <= nWarm * 1.15);
        assertEquals(img[101 * w + 101], NightNoiseProbe.half(b.getShort((101 * w + 101) * 2)), 2e-5f);
        for (int y = 30; y < 190; y++) {
            assertEquals(img[y * w + 200], NightNoiseProbe.half(b.getShort((y * w + 200) * 2)), 2e-5f);
        }
    }
}
