package com.particlesdevs.photoncamera.settings;

import android.hardware.camera2.CameraCharacteristics;
import android.util.Range;
import com.particlesdevs.photoncamera.manual.FocusDistance;

public final class SavedCameraModeManualSupport {
    private SavedCameraModeManualSupport() {}

    public static void requireSupported(SavedCameraMode mode, String selectedCamera,
                                        CameraCharacteristics camera) {
        if (!mode.cameraId().equals(selectedCamera) || camera == null)
            throw new IllegalArgumentException("Saved camera route is unavailable");
        SavedCameraMode.Manual manual = mode.manual();
        requireInteger(manual.iso(), Integer.MAX_VALUE);
        requireInteger(manual.exposureNs(), Long.MAX_VALUE);
        requireInteger(manual.ev(), Integer.MAX_VALUE);
        requireInteger(manual.whiteBalanceKelvin(), Integer.MAX_VALUE);
        if (manual.iso() > 0 || manual.exposureNs() > 0) {
            requireCapability(camera, CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
                    "Manual sensor controls are unavailable");
        }
        if (manual.iso() > 0) {
            Range<Integer> range = camera.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            if (range == null || manual.iso() < range.getLower() || manual.iso() > range.getUpper())
                throw new IllegalArgumentException("Saved ISO is outside this sensor's range");
        }
        if (manual.exposureNs() > 0) {
            Range<Long> range = camera.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            if (range == null || manual.exposureNs() < range.getLower()
                    || manual.exposureNs() > range.getUpper())
                throw new IllegalArgumentException("Saved exposure is outside this sensor's range");
        }
        if (manual.focusDiopters() != -1 && !FocusDistance.isValid((float) manual.focusDiopters(),
                camera.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)))
            throw new IllegalArgumentException("Saved manual focus is unavailable on this lens");
        if (manual.ev() != 0) {
            Range<Integer> range = camera.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
            if (range == null || manual.ev() < range.getLower() || manual.ev() > range.getUpper())
                throw new IllegalArgumentException("Saved exposure compensation is unavailable");
        }
        if (manual.whiteBalanceKelvin() != 0 || "1".equals(
                mode.settings().get(SavedCameraMode.Setting.SPOT_WB)))
            requireCapability(camera, CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING,
                    "Saved manual white balance is unavailable");
    }

    private static void requireInteger(double value, double maximum) {
        if (Math.rint(value) != value || Math.abs(value) >= maximum)
            throw new IllegalArgumentException("Saved manual value cannot be represented without rounding");
    }

    private static void requireCapability(CameraCharacteristics camera, int required, String message) {
        int[] capabilities = camera.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        if (capabilities != null) {
            for (int capability : capabilities) if (capability == required) return;
        }
        throw new IllegalArgumentException(message);
    }
}
