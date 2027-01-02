package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.*;

import org.junit.Test;

public class StillMemoryTest {
    @Test public void aShotFitsOnlyAboveTheReserve() {
        long next = StillMemory.frameBytes(8160, 6120, 5);
        long floor = (1L << 28) + StillMemory.HEADROOM_BYTES;
        assertTrue(StillMemory.admits(floor + next, 1L << 28, next));
        assertFalse(StillMemory.admits(floor + next - 1, 1L << 28, next));
    }
}
