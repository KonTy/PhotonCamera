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
}
