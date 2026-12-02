package com.particlesdevs.photoncamera.control;

import android.hardware.camera2.CaptureResult;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class AutoFocusStateLabelTest {
    @Test public void passiveFocusAndActiveLockHaveDifferentLabels() {
        assertEquals("FOCUS", AutoFocusStateLabel.of(CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED));
        assertEquals("LOCK", AutoFocusStateLabel.of(CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED));
    }

    @Test public void scansAndFailuresHaveConsistentLabels() {
        assertEquals("SCAN", AutoFocusStateLabel.of(CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN));
        assertEquals("SCAN", AutoFocusStateLabel.of(CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN));
        assertEquals("FAIL", AutoFocusStateLabel.of(CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED));
        assertEquals("LOST", AutoFocusStateLabel.of(CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED));
    }

    @Test public void inactiveAndUnavailableResultsDoNotInventFocus() {
        assertEquals("", AutoFocusStateLabel.of(CaptureResult.CONTROL_AF_STATE_INACTIVE));
        assertEquals("", AutoFocusStateLabel.of(null));
        assertEquals("", AutoFocusStateLabel.of(-1));
    }
}
