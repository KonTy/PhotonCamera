package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ZoomGlideTest {
    private static final long FRAME = 33_000_000L;

    @Test public void aGlideMovesOneWayInSmallStepsThroughStalls() {
        for (float[] move : new float[][]{{1, 10}, {10, 0.6f}, {0.6f, 3}, {3, 1}}) {
            ZoomRamp ramp = new ZoomRamp(move[0], move[1], CaptureController.zoomRampMillis(move[0], move[1]));
            float previous = move[0];
            long ts = 0;
            for (int frame = 0; frame < 300 && !ramp.done(); frame++) {
                // Every twentieth frame is late, as when a lens starts.
                ts += frame % 20 == 19 ? 300_000_000L : FRAME - (frame % 3) * 6_000_000L;
                float zoom = ramp.advance(ts);
                float step = move[1] > move[0] ? zoom / previous : previous / zoom;
                assertTrue(move[0] + " to " + move[1] + ": step " + step, step >= 1f && step < 1.11f);
                previous = zoom;
            }
            assertTrue(ramp.done());
            assertEquals(move[1], previous, 1e-3f);
        }
    }

    @Test public void theClockIgnoresHowLongAStallLasts() {
        ZoomGate clock = new ZoomGate();
        clock.frame(FRAME);
        clock.frame(20 * FRAME);
        assertEquals(40_000_000L, clock.clockNanos());
    }
}
