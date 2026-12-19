package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class EvBracketTest {
    @Test public void laddersAreCentredOnMeteredExposure() {
        assertArrayEquals(new double[]{0}, EvBracket.ladder(1), 0);
        assertArrayEquals(new double[]{0, -2, 2}, EvBracket.ladder(3), 0);
        assertArrayEquals(new double[]{0, -1, 1, -2, 2}, EvBracket.ladder(5), 0);
        assertArrayEquals(new double[]{0, -1, 1, -2, 2, -3}, EvBracket.ladder(6), 0);
        assertArrayEquals(new double[]{0, -2}, EvBracket.ladder(2), 0);
        double[] twelve = EvBracket.ladder(12);
        java.util.Arrays.sort(twelve);
        assertArrayEquals(new double[]{-6, -5, -4, -3, -2, -1, 0, 1, 2, 3, 4, 5}, twelve, 0);
        assertEquals(0, EvBracket.ev(7, 6), 0);
        assertEquals(0, EvBracket.ev(0, 6), 0);
        assertEquals(-3, EvBracket.ev(5, 6), 0);
    }

    @Test public void bracketMergeKeepsTheMeteredExposure() {
        // Exposure products of a 6-frame ladder captured in ladder order around metered E.
        double metered = 0.02 * 400;
        double[] ladder = EvBracket.ladder(6);
        double[] products = new double[ladder.length];
        for (int i = 0; i < ladder.length; i++) products[i] = metered * Math.pow(2, ladder[i]);
        double[] mpy = EvBracket.layerMultipliers(products, true);
        // Reference (multiplier 1) is the metered frame, so the merged output exposure is metered.
        assertEquals(1, mpy[0], 1e-9);
        assertEquals(metered, products[0] / mpy[0], 1e-9);
        for (int i = 0; i < mpy.length; i++) assertEquals(Math.pow(2, ladder[i]), mpy[i], 1e-9);
        // A plain burst still normalises to its darkest frame.
        double[] plain = EvBracket.layerMultipliers(new double[]{8, 4, 16}, false);
        assertArrayEquals(new double[]{2, 1, 4}, plain, 1e-9);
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
