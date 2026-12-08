package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertEquals;

import android.hardware.camera2.CaptureResult;
import org.junit.Test;

public class NightFocusPolicyTest {
    @Test
    public void keepsFocusedPosition() {
        NightFocusPolicy.Decision d = NightFocusPolicy.decide(
                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED, 0.03f, 0.05f, false, false);
        assertEquals("focused", d.reason);
        assertEquals(0.03f, d.distance, 0f);
    }

    @Test
    public void huntingFallsBackToHyperfocal() {
        NightFocusPolicy.Decision d = NightFocusPolicy.decide(
                CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN, 1.75f, 0.05f, false, false);
        assertEquals("timeoutHyperfocal", d.reason);
        assertEquals(0.05f, d.distance, 0f);
        d = NightFocusPolicy.decide(CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED, 1.75f, 0.05f, false, false);
        assertEquals("notFocusedHyperfocal", d.reason);
        assertEquals(0.05f, d.distance, 0f);
    }

    @Test
    public void touchAndManualAreLeftAlone() {
        assertEquals(false, NightFocusPolicy.decide(null, 1f, 0.05f, true, false).lock);
        assertEquals("manual", NightFocusPolicy.decide(null, 1f, 0.05f, true, true).reason);
    }

    @Test
    public void hyperfocalNeedsCalibrationAndIsClamped() {
        assertEquals(0.05f, NightFocusPolicy.hyperfocal(0.4f, 0, 10f), 0f);
        assertEquals(0.4f, NightFocusPolicy.hyperfocal(0.4f, 2, 10f), 0f);
        assertEquals(0.02f, NightFocusPolicy.hyperfocal(null, null, 0.02f), 0f);
    }
}
