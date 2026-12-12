package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HoldRecordGateTest {
    @Test public void earlyReleaseNeverStartsLateRecording() {
        HoldRecordGate g = new HoldRecordGate();
        int t = g.begin();
        assertEquals(0, g.release());
        assertFalse(g.mayStart(t));
    }

    @Test public void cancelOrModeSwitchDropsPendingStart() {
        HoldRecordGate g = new HoldRecordGate();
        int t = g.begin();
        g.cancel();
        assertFalse(g.mayStart(t));
        assertEquals(0, g.release());
    }

    @Test public void releaseReturnsOwnedGenerationOnce() {
        HoldRecordGate g = new HoldRecordGate();
        int t = g.begin();
        assertTrue(g.mayStart(t));
        g.bindAttempt(t, 7);
        assertFalse(g.mayStart(t));
        assertEquals(7, g.release());
        assertEquals(0, g.release());
    }

    @Test public void rejectedStartOwnsNothingSoLaterOrdinaryRecordingIsSafe() {
        HoldRecordGate g = new HoldRecordGate();
        int t = g.begin();
        g.bindAttempt(t, 0);
        assertEquals(0, g.release());
    }

    @Test public void ordinaryRecordingIsNotOwned() {
        HoldRecordGate g = new HoldRecordGate();
        assertEquals(0, g.release());
    }

    @Test public void cancelAfterBindForgetsOwnership() {
        HoldRecordGate g = new HoldRecordGate();
        int t = g.begin();
        g.bindAttempt(t, 3);
        g.cancel();
        assertEquals(0, g.release());
    }

    @Test public void staleTokenCannotStartAfterNewHold() {
        HoldRecordGate g = new HoldRecordGate();
        int old = g.begin();
        g.release();
        int fresh = g.begin();
        assertFalse(g.mayStart(old));
        assertTrue(g.mayStart(fresh));
    }
}
