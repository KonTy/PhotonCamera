package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class EvBracketTest {
    @Test public void laddersAreCentredOnMeteredExposure() {
        assertArrayEquals(new double[]{0}, EvBracket.ladder(1), 0);
        assertArrayEquals(new double[]{-2, 0, 2}, EvBracket.ladder(3), 0);
        assertArrayEquals(new double[]{-2, -1, 0, 1, 2}, EvBracket.ladder(5), 0);
        assertArrayEquals(new double[]{-3, -2, -1, 0, 1, 2}, EvBracket.ladder(6), 0);
        assertEquals(12, EvBracket.ladder(12).length);
        assertEquals(0, EvBracket.ev(7, 6), 0);
        assertEquals(-3, EvBracket.ev(0, 6), 0);
    }

    @Test public void exposureTimeFirstThenIso() {
        long ms = 1_000_000L;
        // -2 EV within range: time only.
        assertArrayEquals(new long[]{5 * ms, 400}, EvBracket.apply(20 * ms, 400, -2, ms, 100 * ms, 100, 6400));
        // +2 EV capped at 40 ms: ISO doubles for the rest.
        assertArrayEquals(new long[]{40 * ms, 800}, EvBracket.apply(20 * ms, 400, 2, ms, 40 * ms, 100, 6400));
        // -3 EV below the minimum time: ISO drops, clamped at its floor.
        assertArrayEquals(new long[]{ms, 100}, EvBracket.apply(2 * ms, 200, -3, ms, 40 * ms, 100, 6400));
        // +2 EV with both at their limits stays clamped.
        assertArrayEquals(new long[]{40 * ms, 6400}, EvBracket.apply(40 * ms, 6400, 2, ms, 40 * ms, 100, 6400));
    }
}
