package com.particlesdevs.photoncamera.app;

import org.junit.Test;

import static org.junit.Assert.*;

public class LapseDrainGateTest {
    @Test public void aRequestWhileFinishingRunsAnotherRound() {
        LapseDrainGate gate = new LapseDrainGate();
        assertTrue(gate.request());
        assertTrue(gate.begin());
        assertFalse(gate.request());
        assertTrue(gate.again());
        assertFalse(gate.again());
        assertTrue(gate.request());
    }

    @Test public void onlyOneWorkerAtATime() {
        LapseDrainGate gate = new LapseDrainGate();
        assertTrue(gate.begin());
        assertFalse(gate.begin());
        assertTrue(gate.again());
    }
}
