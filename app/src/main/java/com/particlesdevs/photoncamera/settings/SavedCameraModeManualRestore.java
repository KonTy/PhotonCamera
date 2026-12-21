package com.particlesdevs.photoncamera.settings;

import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.RggbChannelVector;
import android.util.Rational;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.circularbarlib.control.ShutterStops;
import com.particlesdevs.photoncamera.api.CameraMode;
import static com.particlesdevs.photoncamera.settings.SavedCameraMode.Setting;

public final class SavedCameraModeManualRestore {
    private final SavedCameraMode mode;
    private final RggbChannelVector gains;
    private final ColorSpaceTransform transform;
    private final String tint;

    public SavedCameraModeManualRestore(SavedCameraMode mode) {
        this.mode = java.util.Objects.requireNonNull(mode);
        String spot = mode.settings().get(Setting.SPOT_WB);
        if (!"0".equals(spot) && !"1".equals(spot))
            throw new IllegalArgumentException("Saved white-balance policy is unavailable");
        if ("1".equals(spot)) {
            JsonArray encoded = array(mode.settings().get(Setting.SPOT_WB_GAINS), 4);
            float[] values = new float[4];
            for (int index = 0; index < 4; index++) {
                if (!encoded.get(index).isJsonPrimitive()
                        || !encoded.get(index).getAsJsonPrimitive().isNumber())
                    throw new IllegalArgumentException("Invalid saved white-balance gain");
                values[index] = encoded.get(index).getAsFloat();
                if (!Float.isFinite(values[index]) || values[index] <= 0)
                    throw new IllegalArgumentException("Invalid saved white-balance gain");
            }
            gains = new RggbChannelVector(values[0], values[1], values[2], values[3]);
            String matrix = mode.settings().get(Setting.SPOT_WB_TRANSFORM);
            if ("null".equals(matrix)) transform = null;
            else {
                JsonArray entries = array(matrix, 9);
                Rational[] valuesMatrix = new Rational[9];
                for (int index = 0; index < 9; index++) {
                    if (!entries.get(index).isJsonPrimitive()
                            || !entries.get(index).getAsJsonPrimitive().isString())
                        throw new IllegalArgumentException("Invalid saved white-balance transform");
                    valuesMatrix[index] = Rational.parseRational(entries.get(index).getAsString());
                    if (!valuesMatrix[index].isFinite())
                        throw new IllegalArgumentException("Invalid saved white-balance transform");
                }
                transform = new ColorSpaceTransform(valuesMatrix);
            }
            tint = mode.settings().get(Setting.SPOT_WB_TINT);
            if (tint == null) throw new IllegalArgumentException("Saved white-balance tint is unavailable");
        } else {
            gains = null;
            transform = null;
            tint = null;
        }
    }

    public void apply(CaptureController camera, ManualParamModel manual) {
        if (!camera.canEditCaptureConfiguration() || camera.getManualModeConsole() == null
                || camera.getManualModeConsole().getManualParamModel() != manual)
            throw new IllegalStateException("Saved manual controls do not own this console");
        var parameters = camera.getParamController();
        if (parameters == null) throw new IllegalStateException("Rebound white balance is unavailable");
        SavedCameraMode.Manual values = mode.manual();
        camera.applyFocusConfiguration(false);
        manual.setCurrentISOValue(values.iso());
        manual.setCurrentExposureValue(mode.baseMode() == CameraMode.VIDEO
                ? videoExposure((long) values.exposureNs(), ShutterStops.videoFps()) : values.exposureNs());
        manual.setCurrentEvValue(values.ev());
        manual.setCurrentFocusValue(values.focusDiopters());
        // An identical Kelvin recall must not be mistaken for a previous spot's slider echo.
        parameters.setWB((int) ManualParamModel.WB_AUTO);
        manual.setCurrentWbValue(values.whiteBalanceKelvin());
        if (gains != null) {
            parameters.setSpotWB((int) values.whiteBalanceKelvin(), tint, gains, transform);
        }
        camera.applyVideoStabilization();
    }

    /** Older continuous dials stored near-misses (e.g. 1/119). Preserve distinct anti-flicker stops. */
    static long videoExposure(long ns, int fps) {
        if (ns <= 0 || fps <= 0) return ns;
        long halfFrame = ShutterStops.shutter180(fps);
        return Math.abs(ns - halfFrame) <= halfFrame / 80 ? halfFrame : ns;
    }

    private static JsonArray array(String value, int length) {
        if (value == null) throw new IllegalArgumentException("Saved white balance is incomplete");
        JsonArray array;
        try {
            var parsed = JsonParser.parseString(value);
            if (!parsed.isJsonArray())
                throw new IllegalArgumentException("Saved white balance is malformed");
            array = parsed.getAsJsonArray();
        } catch (com.google.gson.JsonParseException error) {
            throw new IllegalArgumentException("Saved white balance is malformed", error);
        }
        if (array.size() != length) throw new IllegalArgumentException("Saved white balance is malformed");
        return array;
    }
}
