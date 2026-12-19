package com.particlesdevs.photoncamera.processing.panorama;

import org.junit.Test;

import static org.junit.Assert.*;

public class PanoramaMemoryBudgetTest {
    @Test public void peakGrowsWithFrameCountAndResolution() {
        long small = PanoramaMemoryBudget.estimatePeakBytes(4, 4000, 3000, 30);
        long more = PanoramaMemoryBudget.estimatePeakBytes(8, 4000, 3000, 30);
        long bigger = PanoramaMemoryBudget.estimatePeakBytes(4, 8000, 6000, 30);
        assertTrue(more > small);
        assertEquals(4d, bigger / (double) small, 0.3d);
    }

    @Test public void sixteenTwelveMegapixelFramesStayWithinTheDefaultLimit() {
        long peak = PanoramaMemoryBudget.estimatePeakBytes(16, 4080, 3072, 30);
        assertTrue("peak " + peak, peak > 1_500L * 1024 * 1024);
        assertTrue(peak <= PanoramaMemoryBudget.DEFAULT_LIMIT_BYTES);
    }

    @Test public void fiftyMegapixelSweepIsRefusedAndCappedToAFittingFrameCount() {
        long limit = PanoramaMemoryBudget.DEFAULT_LIMIT_BYTES;
        assertFalse(PanoramaMemoryBudget.fits(16, 8160, 6120, 30, limit));
        int cap = PanoramaMemoryBudget.maxFrames(8160, 6120, 30, 16, limit);
        assertTrue(cap >= 1 && cap < 16);
        assertTrue(PanoramaMemoryBudget.fits(cap, 8160, 6120, 30, limit));
        assertFalse(PanoramaMemoryBudget.fits(cap + 1, 8160, 6120, 30, limit));
    }

    @Test public void lessOverlapShrinksNothingWhileMoreOverlapShrinksTheCanvas() {
        assertTrue(PanoramaMemoryBudget.canvasPixels(8, 4000, 3000, 60)
                < PanoramaMemoryBudget.canvasPixels(8, 4000, 3000, 25));
        assertEquals(0, PanoramaMemoryBudget.maxFrames(20000, 20000, 30, 16, 1L << 30));
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsEmptyInput() {
        PanoramaMemoryBudget.estimatePeakBytes(0, 4000, 3000, 30);
    }
}
