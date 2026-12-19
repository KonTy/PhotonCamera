package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class NightDarkFramesTest {
    private static ByteBuffer frame(int w, int h, int base, int hotIdx, int hotVal) {
        ByteBuffer b = ByteBuffer.allocateDirect(w * h * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < w * h; i++) b.putShort(i * 2, (short) (i == hotIdx ? hotVal : base));
        return b;
    }

    @Test
    public void patternKeepsHotPixelNotBlackLevel() {
        List<ByteBuffer> f = new ArrayList<>();
        for (int i = 0; i < 4; i++) f.add(frame(8, 8, 64, 9, 164));
        short[] p = NightDarkFrames.buildPattern(f, 8, 8);
        assertEquals(100, p[9], 10);
        assertEquals(0, p[10], 10);
        ByteBuffer shot = frame(8, 8, 70, 9, 400);
        NightDarkFrames.apply(shot, p, 8, 8);
        assertEquals(70, shot.getShort(10 * 2), 10);
        assertEquals(300, shot.getShort(9 * 2), 10);
    }

    @Test
    public void applyClampsAtZero() {
        short[] p = new short[16];
        p[0] = 500;
        ByteBuffer shot = frame(4, 4, 10, -1, 0);
        NightDarkFrames.apply(shot, p, 4, 4);
        assertEquals(0, shot.getShort(0));
    }

    @Test
    public void pickRespectsToleranceAndSize() {
        List<NightDarkFrames.Master> l = new ArrayList<>();
        l.add(new NightDarkFrames.Master(8, 8, 800, 500_000_000L, new short[64]));
        assertNotNull(NightDarkFrames.pick(l, 8, 8, 900, 400_000_000L));
        assertNull(NightDarkFrames.pick(l, 8, 8, 3200, 500_000_000L));
        assertNull(NightDarkFrames.pick(l, 8, 8, 800, 50_000_000L));
        assertNull(NightDarkFrames.pick(l, 16, 8, 800, 500_000_000L));
    }

    @Test
    public void packedFramesRoundTrip() {
        int w = 64, h = 64, bits = 10;
        List<ByteBuffer> f = new ArrayList<>();
        for (int k = 0; k < 4; k++) {
            ByteBuffer b = ByteBuffer.allocate((w * h * bits + 7) / 8 + 4);
            RawHotPixelScrub.Px px = RawHotPixelScrub.packed(b, bits);
            for (int i = 0; i < w * h; i++) px.put(i, i == 9 ? 164 : 64);
            f.add(b);
        }
        short[] p = NightDarkFrames.buildPattern(f, bits, w, h);
        assertEquals(94, p[9], 10);
        ByteBuffer shot = f.get(0);
        assertEquals(1, NightDarkFrames.apply(shot, bits, p, w, h));
        assertEquals(64, RawHotPixelScrub.packed(shot, bits).get(9), 10);
        assertEquals(64, RawHotPixelScrub.packed(shot, bits).get(10));
    }
}
