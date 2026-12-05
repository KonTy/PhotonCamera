package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;

public class PanoramaExposureTest {
    @Test public void fastShutterIsKept() {
        assertArrayEquals(new long[]{10_000_000L, 400},
                PanoramaExposure.limit(10_000_000L, 400, 16_666_666L, 3200));
    }

    @Test public void slowShutterIsCappedAndIsoCompensates() {
        assertArrayEquals(new long[]{10_000_000L, 800},
                PanoramaExposure.limit(20_000_000L, 400, 10_000_000L, 3200));
        assertArrayEquals(new long[]{10_000_000L, 3200},
                PanoramaExposure.limit(100_000_000L, 800, 10_000_000L, 3200));
    }
}
