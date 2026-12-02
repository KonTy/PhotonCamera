package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;

import androidx.annotation.Nullable;

import com.particlesdevs.photoncamera.BuildConfig;
import com.particlesdevs.photoncamera.util.Log;

import java.util.Locale;

/**
 * One-shot, build-gated request probe for the OPPO main camera provider crash.
 * Production builds never arm it.
 */
final class CameraProviderProbe {
    static final String INTENT_EXTRA = "photon_provider_probe";
    private static final String TAG = "CameraProviderProbe";

    enum Variant {
        BARE_PREVIEW,
        AF_OFF_PREVIEW,
        CONTROL_OFF_PREVIEW,
        AF_OFF_RECORD,
        SIMULATED_BLACK_RECOVERY
    }

    private final Variant variant;
    private boolean openAdmitted;
    private boolean failed;
    private boolean blackSimulationConsumed;

    private CameraProviderProbe(Variant variant) {
        this.variant = variant;
    }

    @Nullable
    static CameraProviderProbe from(Activity activity) {
        if (!BuildConfig.CAMERA_PROVIDER_PROBE || activity == null
                || activity.getIntent() == null) return null;
        return fromValue(activity.getIntent().getStringExtra(INTENT_EXTRA));
    }

    @Nullable
    static CameraProviderProbe fromValue(@Nullable String value) {
        if (value == null) return null;
        try {
            return new CameraProviderProbe(
                    Variant.valueOf(value.trim()
                            .replace('-', '_')
                            .toUpperCase(Locale.US)));
        } catch (IllegalArgumentException error) {
            Log.w(TAG, "Unknown provider probe variant: " + value);
            return null;
        }
    }

    String cameraId() {
        return variant == Variant.SIMULATED_BLACK_RECOVERY ? "3" : "2";
    }

    Variant variant() {
        return variant;
    }

    boolean admitsKnownRoute(String cameraId) {
        if (failed || openAdmitted || !"2".equals(cameraId) && !"0".equals(cameraId))
            return false;
        openAdmitted = true;
        Log.w(TAG, "Armed one-shot main provider probe variant=" + variant);
        return true;
    }

    boolean active() {
        return openAdmitted && !failed;
    }

    boolean physicalTwoRequestProbe() {
        return variant != Variant.SIMULATED_BLACK_RECOVERY;
    }

    boolean consumeBlackSimulation() {
        if (variant != Variant.SIMULATED_BLACK_RECOVERY
                || blackSimulationConsumed) return false;
        blackSimulationConsumed = true;
        return true;
    }

    void fail() {
        failed = true;
    }

    int requestTemplate() {
        return variant == Variant.AF_OFF_RECORD
                ? CameraDevice.TEMPLATE_RECORD
                : CameraDevice.TEMPLATE_PREVIEW;
    }

    @Nullable
    CaptureRequest buildSessionParameters(CameraDevice device)
            throws CameraAccessException {
        if (variant == Variant.BARE_PREVIEW) return null;
        CaptureRequest.Builder builder = device.createCaptureRequest(requestTemplate());
        apply(builder);
        return builder.build();
    }

    void apply(CaptureRequest.Builder builder) {
        if (builder == null || variant == Variant.BARE_PREVIEW
                || variant == Variant.SIMULATED_BLACK_RECOVERY) return;
        builder.set(CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
        builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
        builder.set(CaptureRequest.CONTROL_AF_REGIONS, null);
        builder.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE,
                CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF);
        builder.set(CaptureRequest.CONTROL_MODE,
                variant == Variant.CONTROL_OFF_PREVIEW
                        ? CameraMetadata.CONTROL_MODE_OFF
                        : CameraMetadata.CONTROL_MODE_AUTO);
    }
}
