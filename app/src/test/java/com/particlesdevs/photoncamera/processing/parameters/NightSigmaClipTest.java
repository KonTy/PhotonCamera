package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.*;
import org.junit.Test;

public class NightSigmaClipTest {
    @Test public void rejectsOnlyBeyondKappaSigma() {
        assertFalse(NightSigmaClip.rejects(10.2f, 10f, 0.1f, 3f));
        assertTrue(NightSigmaClip.rejects(10.4f, 10f, 0.1f, 3f));
        assertTrue(NightSigmaClip.rejects(9.6f, 10f, 0.1f, 3f));
    }
    @Test public void kappaZeroDisables() {
        assertFalse(NightSigmaClip.rejects(100f, 0f, 0.1f, 0f));
    }
    @Test public void reportsPercent() {
        NightSigmaClip.reset();
        NightSigmaClip.add(1, 1000);
        assertTrue(NightSigmaClip.report(true).contains("rejectedPct=0.1000"));
    }
}
