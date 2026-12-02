package com.particlesdevs.photoncamera.processing.hyperlapse;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseFramePlannerTest {
    @Test public void equalCostsPreferTargetStrideAndKeepEndpoints() {
        double[][] costs = zeroCosts(7, 3);
        HyperlapseFramePlanner planner = new HyperlapseFramePlanner(200, 80);
        HyperlapseFramePlanner.Plan plan = planner.select(costs, 2, 3);
        assertArrayEquals(new int[]{0, 2, 4, 6}, plan.selectedFrames());
    }

    @Test public void visualCostCanMoveAwayFromTargetWithinStrideBand() {
        double[][] costs = zeroCosts(7, 3);
        costs[0][1] = 10_000;
        costs[1][1] = 10_000;
        costs[2][1] = 10_000;
        costs[3][1] = 10_000;
        HyperlapseFramePlanner planner = new HyperlapseFramePlanner(1, 1);
        HyperlapseFramePlanner.Plan plan = planner.select(costs, 2, 3);
        assertEquals(0, plan.selectedFrames()[0]);
        assertEquals(6, plan.selectedFrames()[plan.selectedFrames().length - 1]);
        assertTrue(plan.selectedFrames().length >= 3);
        assertFalse(plan.cost() == Double.POSITIVE_INFINITY);
    }

    @Test public void unreachablePairGraphsAreRejected() {
        double[][] costs = new double[4][2];
        for (double[] row : costs) java.util.Arrays.fill(row, Double.POSITIVE_INFINITY);
        costs[0][0] = 0;
        HyperlapseFramePlanner planner = new HyperlapseFramePlanner(1, 1);
        assertThrows(IllegalArgumentException.class, () -> planner.select(costs, 1, 2));
    }

    @Test public void parametersAndReturnedFrameArraysAreDefensivelyOwned() {
        assertThrows(IllegalArgumentException.class,
                () -> new HyperlapseFramePlanner(-1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new HyperlapseFramePlanner(1, -1));
        HyperlapseFramePlanner.Plan plan =
                new HyperlapseFramePlanner(1, 1).select(zeroCosts(5, 2), 2, 2);
        int[] selected = plan.selectedFrames();
        selected[0] = 99;
        assertEquals(0, plan.selectedFrames()[0]);
    }

    private static double[][] zeroCosts(int frames, int maxStride) {
        double[][] costs = new double[frames][maxStride];
        for (double[] row : costs) java.util.Arrays.fill(row, 0);
        return costs;
    }
}
