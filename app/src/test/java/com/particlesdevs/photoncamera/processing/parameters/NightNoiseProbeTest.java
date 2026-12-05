package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertEquals;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import org.junit.Test;

public class NightNoiseProbeTest {
    private static short toHalf(float f) {
        int bits = Float.floatToIntBits(f), s = (bits >>> 16) & 0x8000;
        int e = ((bits >> 23) & 0xff) - 112, m = (bits >> 13) & 0x3ff;
        return (short) (e <= 0 ? s : s | (e << 10) | m);
    }

    @Test
    public void ratioTracksAveragedNoise() {
        int w = 512, h = 512, frames = 16;
        double shot = 0.002, read = 1e-5, level = 0.05;
        Random r = new Random(1);
        ByteBuffer b = ByteBuffer.allocate(w * h * 2).order(ByteOrder.nativeOrder());
        double single = Math.sqrt(shot * level + read);
        for (int i = 0; i < w * h; i++) {
            double acc = 0;
            for (int f = 0; f < frames; f++) acc += r.nextGaussian() * single;
            b.putShort(i * 2, toHalf((float) (level + acc / frames)));
        }
        NightNoiseProbe.Result res = NightNoiseProbe.measure(b, w, h, shot, read);
        assertEquals(Math.sqrt(frames), res.ratio, 0.8);
    }
}
