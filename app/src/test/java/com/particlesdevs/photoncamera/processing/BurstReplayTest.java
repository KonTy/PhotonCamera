package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;

public class BurstReplayTest {
    @Test public void roundTripKeepsEveryField() throws Exception {
        List<BurstReplay.Frame> in = Arrays.asList(
                new BurstReplay.Frame(11L, 4, 2, 0, 800, 1000000L, 1f, new byte[]{1, 2, 3, 4}),
                new BurstReplay.Frame(22L, 4, 2, 10, 400, 2000000L, 0.5f, new byte[]{9, 8}));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        BurstReplay.write(o, in);
        List<BurstReplay.Frame> out = BurstReplay.read(new ByteArrayInputStream(o.toByteArray()));
        assertEquals(2, out.size());
        for (int i = 0; i < 2; i++) {
            BurstReplay.Frame a = in.get(i), b = out.get(i);
            assertEquals(a.timestamp, b.timestamp);
            assertEquals(a.width, b.width);
            assertEquals(a.packedBits, b.packedBits);
            assertEquals(a.iso, b.iso);
            assertEquals(a.exposure, b.exposure);
            assertEquals(a.layerMpy, b.layerMpy, 0f);
            assertArrayEquals(a.raw, b.raw);
        }
    }

    @Test(expected = java.io.IOException.class)
    public void rejectsForeignFile() throws Exception {
        BurstReplay.read(new ByteArrayInputStream(new byte[16]));
    }

    @Test public void digestIsStableAndSensitive() {
        byte[] data = new byte[37];
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i * 7);
        ByteBuffer a = ByteBuffer.wrap(data.clone()), b = ByteBuffer.wrap(data.clone());
        assertEquals(BurstReplay.digest(a), BurstReplay.digest(b));
        assertEquals("position untouched", 0, a.position());
        b.put(36, (byte) (data[36] + 1));
        assertNotEquals(BurstReplay.digest(a), BurstReplay.digest(b));
        a.position(8);
        assertEquals("digest covers remaining bytes", BurstReplay.digest(ByteBuffer.wrap(data, 8, 29).slice()),
                BurstReplay.digest(a));
    }

    @Test public void paramsRoundTripAndReplayInputIsStable() throws Exception {
        BurstReplay.MergeParams m = new BurstReplay.MergeParams();
        m.rawW = 4000; m.rawH = 3000; m.iso = 1600; m.whiteLevel = 1023; m.physicalID = 2; m.tile = 16;
        m.tilesX = 250; m.alignW = 125; m.alignH = 94; m.analogIso = 800; m.sensitivityIso = 1600;
        m.frameCount = 9; m.cfaPattern = 2; m.exposureTime = 0.04;
        m.blackLevel = new float[]{64f, 64.5f, 64.5f, 65f};
        m.whitePoint = new float[]{1.9f, 1f, 1.6f};
        m.noise = new double[]{1e-5, 2e-7, 1.1e-5, 2.1e-7, 1.2e-5, 2.2e-7};
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        BurstReplay.writeParams(o, m);
        assertEquals(m, BurstReplay.readParams(new ByteArrayInputStream(o.toByteArray())));

        List<BurstReplay.Frame> in = Arrays.asList(
                new BurstReplay.Frame(1L, 4, 2, 0, 800, 5L, 1f, new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9}),
                new BurstReplay.Frame(2L, 4, 2, 0, 800, 5L, 1f, new byte[]{9, 8, 7}));
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        BurstReplay.write(f, in);
        long first = BurstReplay.inputDigest(BurstReplay.read(new ByteArrayInputStream(f.toByteArray())));
        long second = BurstReplay.inputDigest(BurstReplay.read(new ByteArrayInputStream(f.toByteArray())));
        assertEquals(first, second);
        assertEquals(BurstReplay.inputDigest(in), first);
    }

    @Test public void verdictAndRunCount() {
        org.junit.Assert.assertTrue(BurstReplay.allEqual(new long[]{7, 7, 7}));
        org.junit.Assert.assertFalse(BurstReplay.allEqual(new long[]{7, 7, 8}));
        org.junit.Assert.assertFalse(BurstReplay.allEqual(new long[0]));
        assertEquals(1, BurstReplay.runCount(""));
        assertEquals(1, BurstReplay.runCount("junk"));
        assertEquals(3, BurstReplay.runCount(" 3\n"));
        assertEquals(5, BurstReplay.runCount("99"));
        assertEquals(1, BurstReplay.runCount("0"));
    }
}
