package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import org.junit.Test;

public class NightColumnBandTest {
    @Test
    public void removesColumnOffsetsKeepsEdge() {
        int w = 256, h = 256;
        float sig = 1e-4f;
        Random r = new Random(3);
        float[] off = new float[w];
        for (int x = 0; x < w; x++) off[x] = (x % 7 == 0 ? 0.8f : (x % 5 == 0 ? -0.6f : 0f)) * sig;
        float[] img = new float[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                float base = x >= 128 ? 5e-3f : 3e-4f; // bright step edge on the right
                img[y * w + x] = base + off[x] + sig * (float) r.nextGaussian();
            }
        ByteBuffer b = ByteBuffer.allocate(w * h * 2).order(ByteOrder.nativeOrder());
        for (int i = 0; i < img.length; i++) b.putShort(i * 2, NightColumnBand.toHalf(img[i]));
        double[] dsig = new double[1];
        double rms = NightColumnBand.fix(b, w, h, dsig);
        assertTrue("rms=" + rms, rms > 0.2 * sig);
        double before = 0, after = 0;
        int n = 0;
        for (int x = 20; x < 110; x++) {
            double mb = 0, ma = 0;
            for (int y = 0; y < h; y++) {
                mb += img[y * w + x];
                ma += NightNoiseProbe.half(b.getShort((y * w + x) * 2));
            }
            mb /= h; ma /= h;
            before += (mb - 3e-4) * (mb - 3e-4);
            after += (ma - 3e-4) * (ma - 3e-4);
            n++;
        }
        assertTrue("before=" + before + " after=" + after, after < 0.5 * before);
        // edge profile on the bright side is not destroyed
        double right = 0;
        for (int y = 0; y < h; y++) right += NightNoiseProbe.half(b.getShort((y * w + 200) * 2));
        assertTrue(Math.abs(right / h - 5e-3) < 5e-4);
    }

    @Test
    public void shadowDitherIsBoundedAndShadowOnly() {
        int n = 20000;
        int[] px = new int[n];
        for (int i = 0; i < n; i++) px[i] = 0xFF000000 | (i < n / 2 ? 0x0A0B0C : 0x808080);
        NightOutputCleanup.shadowDither(px, 12345);
        long sum = 0;
        int changed = 0;
        for (int i = 0; i < n / 2; i++) {
            int d = ((px[i] >> 16) & 0xFF) - 10;
            assertTrue(Math.abs(d) <= 1);
            assertTrue(((px[i] >> 8) & 0xFF) - 11 == d && (px[i] & 0xFF) - 12 == d);
            sum += d;
            if (d != 0) changed++;
        }
        assertTrue(Math.abs(sum) < n / 2 * 0.03);
        assertTrue(changed > n / 2 * 0.4);
        for (int i = n / 2; i < n; i++) assertTrue(px[i] == 0xFF808080);
    }

    @Test
    public void aiReinjectRecoversLineNotNoise() {
        int w = 128, h = 128;
        java.util.Random rnd = new java.util.Random(3);
        int[] in = new int[w * h], ai = new int[w * h];
        float[] flat = new float[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int base = x >= 62 && x <= 64 ? 140 : 60;
                int v = Math.max(0, Math.min(255, base + (int) Math.round(rnd.nextGaussian() * 2)));
                in[y * w + x] = 0xFF000000 | v << 16 | v << 8 | v;
            }
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                double s = 0, k = 0;
                for (int dx = -3; dx <= 3; dx++) {
                    int xx = Math.min(w - 1, Math.max(0, x + dx));
                    s += (in[y * w + xx] & 0xFF); k++;
                }
                int v = (int) Math.round(s / k);
                ai[y * w + x] = 0xFF000000 | v << 16 | v << 8 | v;
            }
        int[] before = ai.clone();
        NightAiReinject.apply(in, ai, w, h);
        double lineB = 0, lineA = 0, noiseB = 0, noiseA = 0;
        int n = 0;
        double[] colB = new double[7], colA = new double[7];
        for (int y = 8; y < h - 8; y++) {
            for (int x = 60; x <= 66; x++) {
                colB[x - 60] += (before[y * w + x] & 0xFF) - 60;
                colA[x - 60] += (ai[y * w + x] & 0xFF) - 60;
            }
            for (int x = 8; x < 40; x++) {
                int i = y * w + x;
                noiseB += Math.pow((before[i] & 0xFF) - 60, 2);
                noiseA += Math.pow((ai[i] & 0xFF) - 60, 2);
                n++;
            }
        }
        for (int k = 0; k < 7; k++) { lineB = Math.max(lineB, colB[k]); lineA = Math.max(lineA, colA[k]); }
        double target = 80.0 * (h - 16);
        assertTrue("line before=" + lineB / target + " after=" + lineA / target, lineA / target >= 0.7);
        assertTrue(Math.sqrt(noiseA / n) <= Math.sqrt(noiseB / n) * 1.1 + 0.01);
    }
}
