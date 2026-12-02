package com.particlesdevs.photoncamera.control;

import android.hardware.camera2.CaptureResult;

public final class AutoFocusStateLabel {
    private AutoFocusStateLabel() {}

    public static String of(Integer state) {
        if (state == null) return "";
        switch (state) {
            case CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN:
            case CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN:
                return "SCAN";
            case CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED:
                return "FOCUS";
            case CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED:
                return "LOCK";
            case CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED:
                return "FAIL";
            case CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED:
                return "LOST";
            default:
                return "";
        }
    }
}
