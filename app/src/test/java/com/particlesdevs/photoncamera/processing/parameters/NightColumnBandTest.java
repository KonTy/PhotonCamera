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
}
