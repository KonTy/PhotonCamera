package com.particlesdevs.photoncamera.processing.parameters;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureResult;

/** Chooses the lens position held for a whole Night burst (Experimental tuning only). */
public final class NightFocusPolicy {
    public static final float FALLBACK_HYPERFOCAL_DIOPTER = 0.05f;

    public static final class Decision {
        public final float distance;
        public final String reason;
        public final boolean lock;

        Decision(float distance, String reason, boolean lock) {
            this.distance = distance;
            this.reason = reason;
            this.lock = lock;
        }
    }

    private NightFocusPolicy() {}

    public static float hyperfocal(Float hyperfocal, Integer calibration, Float minimumFocus) {
        float d = FALLBACK_HYPERFOCAL_DIOPTER;
        boolean calibrated = calibration != null
                && calibration != CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED;
        if (calibrated && hyperfocal != null && Float.isFinite(hyperfocal) && hyperfocal > 0f)
            d = hyperfocal;
        if (minimumFocus != null && Float.isFinite(minimumFocus) && minimumFocus > 0f)
            d = Math.min(d, minimumFocus);
        return d;
    }

    /**
     * @param afState latest preview CONTROL_AF_STATE, or null
     * @param previewDist latest preview LENS_FOCUS_DISTANCE
     * @param hyperfocalDist distance used when the preview position is not trustworthy
     */
    public static Decision decide(Integer afState, float previewDist, float hyperfocalDist,
                                  boolean touch, boolean manual) {
        if (manual) return new Decision(previewDist, "manual", false);
        if (touch) return new Decision(previewDist, "touch", false);
        boolean usable = Float.isFinite(previewDist) && previewDist >= 0f;
        if (afState != null && usable && (afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED
                || afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED))
            return new Decision(previewDist, "focused", true);
        String reason = afState != null && afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED
                ? "notFocusedHyperfocal" : "timeoutHyperfocal";
        return new Decision(hyperfocalDist, reason, true);
    }
}
