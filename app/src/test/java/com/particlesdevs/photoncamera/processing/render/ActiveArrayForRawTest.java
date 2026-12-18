package com.particlesdevs.photoncamera.processing.render;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;

public class ActiveArrayForRawTest {
    @Test public void binnedStreamKeepsReportedArray() {
        assertArrayEquals(new int[]{0, 0, 4080, 3064},
                Parameters.activeArrayForRaw(new int[]{0, 0, 4080, 3064}, 4080, 3064));
        assertArrayEquals(new int[]{8, 8, 4072, 3056},
                Parameters.activeArrayForRaw(new int[]{8, 8, 4072, 3056}, 4096, 3072));
    }

    @Test public void fiftyMegapixelFrameScalesTheArray() {
        assertArrayEquals(new int[]{0, 0, 8160, 6128},
                Parameters.activeArrayForRaw(new int[]{0, 0, 4080, 3064}, 8160, 6128));
        assertArrayEquals(new int[]{16, 8, 8144, 6120},
                Parameters.activeArrayForRaw(new int[]{8, 4, 4072, 3060}, 8160, 6128));
        assertArrayEquals(new int[]{0, 0, 16320, 12256},
                Parameters.activeArrayForRaw(new int[]{0, 0, 4080, 3064}, 16320, 12256));
    }

    @Test public void smallerFrameScalesDownAndEmptyArrayFallsBack() {
        assertArrayEquals(new int[]{0, 0, 2040, 1532},
                Parameters.activeArrayForRaw(new int[]{0, 0, 4080, 3064}, 2040, 1532));
        assertArrayEquals(new int[]{0, 0, 100, 50},
                Parameters.activeArrayForRaw(new int[]{0, 0, 0, 0}, 100, 50));
    }
}
