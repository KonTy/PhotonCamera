package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FrameGapLogTest {
    @Test
    public void reportsMaxGapAndStallsOnlyWhileActive() {
        FrameGapLog log = new FrameGapLog(100_000_000L);
        log.onFrame(0);
        log.begin();
        log.onFrame(1_000_000_000L);
        log.onFrame(1_033_000_000L);
        log.onFrame(1_533_000_000L);
        log.onFrame(1_566_000_000L);
        assertEquals("previewFrames=4 maxGapMs=500 stalls(>100ms)=1", log.end());
        log.onFrame(9_000_000_000L);
        log.begin();
        assertEquals("previewFrames=0 maxGapMs=0 stalls(>100ms)=0", log.end());
    }
}
