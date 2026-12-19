package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.*;

import org.junit.Test;

public class LiveFrameGaugeTest {
    @Test public void sequentialFramesNeverExceedPeakOne() {
        LiveFrameGauge g = new LiveFrameGauge();
        for (int i = 0; i < 50; i++) { g.acquire(); g.release(); }
        assertEquals(1, g.peak());
        assertEquals(0, g.live());
    }

    @Test(expected = IllegalStateException.class) public void releaseWithoutAcquireFails() {
        new LiveFrameGauge().release();
    }
}
