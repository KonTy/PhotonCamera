package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DngSizeCheckTest {
    @Test public void headerOnlyDngIsRejectedAt200Mp() {
        long minimum = DngSize.minimumBytes(16320, 12256, false);
        assertEquals(100_008_960L, minimum);
        assertTrue(5378 < minimum);
        assertTrue(16320L * 12256 * 2 + 5378 > minimum);
        assertTrue(DngSize.minimumBytes(16320, 12256, true) > 5378);
    }

    @Test public void sixteenBitByteCountNeedsLongMath() {
        // The native writer computed this in int and overflowed.
        long bytes = 16320L * 12256 * 16 / 8;
        assertEquals(400_035_840L, bytes);
        assertTrue(16320 * 12256 * 16 < 0);
    }
}
