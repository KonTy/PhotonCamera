package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HoldRecordGateTest {
    @Test public void earlyReleaseNeverStartsLateRecording() {
        HoldRecordGate g = new HoldRecordGate();
        int t = g.begin();
        assertFalse(g.release());
        assertFalse(g.mayStart(t));
    }

    @Test public void cancelOrModeSwitchDropsPendingStart() {
        HoldRecordGate g = new HoldRecordGate();
        int t = g.begin();
        g.cancel();
        assertFalse(g.mayStart(t));
        assertFalse(g.release());
    }

    @Test public void releaseStopsOnlyOwnedRecordingOnce() {
        HoldRecordGate g = new HoldRecordGate();
        int t = g.begin();
        assertTrue(g.mayStart(t));
        g.markStarted(t);
        assertFalse(g.mayStart(t));
        assertTrue(g.release());
        assertFalse(g.release());
    }

    @Test public void ordinaryRecordingIsNotOwned() {
        HoldRecordGate g = new HoldRecordGate();
        assertFalse(g.release());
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
