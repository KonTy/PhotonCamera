package com.particlesdevs.photoncamera.settings;

import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.RggbChannelVector;
import com.google.gson.JsonArray;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.capture.StillFrameOptions;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.manual.ParamController;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import static com.particlesdevs.photoncamera.settings.SavedCameraMode.Setting;

public final class SavedCameraModeCapture {
    private SavedCameraModeCapture() {}

    public static SavedCameraMode capture(String name, CameraMode mode, CaptureController camera,
                                          ManualParamModel manual) {
        Objects.requireNonNull(camera);
        Objects.requireNonNull(manual);
        synchronized (camera.getPreviewRequestLock()) {
            if (!camera.canEditCaptureConfiguration()
                    || camera.getManualModeConsole() == null
                    || camera.getManualModeConsole().getManualParamModel() != manual)
                throw new IllegalStateException("Current camera controls have no idle owner");
            if (mode == null || mode.ordinal() != PreferenceKeys.getCameraModeOrdinal())
                throw new IllegalStateException("Current camera mode changed before saving");
            String cameraId = PreferenceKeys.getCameraID();
            if (cameraId == null || cameraId.trim().isEmpty())
                throw new IllegalStateException("Current camera route is unavailable");
            Map<Setting, String> settings = currentSettings();
            settings.put(Setting.GRID, Integer.toString(PreferenceKeys.getGridValue()));
            settings.put(Setting.AF_SUBJECT, PreferenceKeys.isPersonAf() ? "person" : "off");
            settings.put(Setting.SCREEN_OFF, flag(PreferenceKeys.isVideoScreenOffRecording()));
            settings.put(Setting.BRACKET, Integer.toString(PreferenceKeys.getBracketingMode()));
            settings.put(Setting.AE_METERING, Integer.toString(PreferenceKeys.getAeMeteringStd()));
            if (StillFrameOptions.supports(mode)) {
                String frames = PreferenceKeys.getStillFrames();
                String steady = PreferenceKeys.getPhotoStabilization(mode);
                if (frames != null) settings.put(Setting.STILL_FRAMES, frames);
                if (steady != null) settings.put(Setting.PHOTO_STEADY, steady);
            }
            ParamController parameters = camera.getParamController();
            if (parameters == null)
                throw new IllegalStateException("Current manual controls are unavailable");
            settings.put(Setting.SPOT_WB, flag(parameters.isSpotWb));
            if (parameters.isSpotWb) {
                settings.put(Setting.SPOT_WB_GAINS, gains(parameters.spotGains));
                settings.put(Setting.SPOT_WB_TRANSFORM, transform(parameters.spotTransform));
                if (parameters.spotTintStr == null)
                    throw new IllegalStateException("Current spot white balance tint is unavailable");
                settings.put(Setting.SPOT_WB_TINT, parameters.spotTintStr);
            }
            SavedCameraMode.Manual values = new SavedCameraMode.Manual(
                    manual.getCurrentISOValue(), manual.getCurrentExposureValue(),
                    manual.getCurrentEvValue(), manual.getCurrentFocusValue(),
                    manual.getCurrentWbValue());
            return new SavedCameraMode(UUID.randomUUID().toString(), name, mode, cameraId,
                    camera.getZoomRatio(), values, settings, false);
        }
    }

    private static Map<Setting, String> currentSettings() {
        Map<Setting, String> values = new EnumMap<>(Setting.class);
        values.put(Setting.PHOTO_RESOLUTION, PreferenceKeys.getPhotoResolution());
        values.put(Setting.VIDEO_RESOLUTION, PreferenceKeys.getVideoResolution());
        values.put(Setting.VIDEO_CODEC, PreferenceKeys.isVideoHevc() ? "hevc" : "avc");
        values.put(Setting.VIDEO_APV, flag(PreferenceKeys.isVideoApv()));
        values.put(Setting.VIDEO_COLOR, PreferenceKeys.getVideoColorRange());
        values.put(Setting.VIDEO_FPS, Integer.toString(PreferenceKeys.getFpsMode()));
        values.put(Setting.VIDEO_BITRATE, Integer.toString(PreferenceKeys.getVideoBitrateMbps()));
        values.put(Setting.VIDEO_LAB, flag(PreferenceKeys.isVideoLab()));
        values.put(Setting.VIDEO_HDR, flag(PreferenceKeys.isVideoHdr()));
        values.put(Setting.VIDEO_HDR_TRANSFER, PreferenceKeys.getVideoHdrTransfer());
        values.put(Setting.VIDEO_OIS, flag(PreferenceKeys.isVideoOisOn()));
        values.put(Setting.EIS, Integer.toString(PreferenceKeys.getVideoStabilization()));
        values.put(Setting.PHOTO_AF, Integer.toString(PreferenceKeys.getAfMode()));
        values.put(Setting.VIDEO_AF, Integer.toString(PreferenceKeys.getVideoAfMode()));
        values.put(Setting.AF_AREA, PreferenceKeys.getAfRegionPolicy());
        values.put(Setting.PHOTO_COLOR, Integer.toString(PreferenceKeys.getColorMethodValue()));
        values.put(Setting.SAVE_RAW, Integer.toString(PreferenceKeys.isSaveRaw()));
        values.put(Setting.SAVE_HEIC, flag(PreferenceKeys.isHeicSave()));
        values.put(Setting.ASPECT, flag(PreferenceKeys.isAspect169On()));
        values.put(Setting.ASTRO, flag(PreferenceKeys.isAstrophotographyEnabled()));
        values.put(Setting.INTERVAL_COUNT, Integer.toString(PreferenceKeys.getIntervalCaptureCount()));
        values.put(Setting.INTERVAL_SECONDS,
                Long.toString(PreferenceKeys.getIntervalCapturePeriodMillis() / 1000));
        values.put(Setting.TIMELAPSE_MOVIE, flag(PreferenceKeys.isTimelapseMovie()));
        values.put(Setting.HYPERLAPSE, flag(PreferenceKeys.isHyperlapse()));
        values.put(Setting.HYPERLAPSE_SPEED,
                Integer.toString(PreferenceKeys.getHyperlapseSpeed()));
        values.put(Setting.SUPER_STEADY, flag(PreferenceKeys.isSuperSteady()));
        values.put(Setting.SUPER_STEADY_PRESET, PreferenceKeys.getSuperSteadyPreset());
        values.put(Setting.RAW_CONTAINER, PreferenceKeys.getRawVideoContainer());
        values.put(Setting.VIDEO_LAB_FPS, PreferenceKeys.getVideoLabFps());
        values.put(Setting.VIDEO_LAB_BITRATE, PreferenceKeys.getVideoLabBitrate());
        values.put(Setting.VIDEO_LAB_COLOR, PreferenceKeys.getVideoLabColor());
        values.put(Setting.VIDEO_RECORD_ONLY_HDR, flag(PreferenceKeys.isVideoLabRecordOnlyHdr()));
        values.put(Setting.VIDEO_SLOW_MOTION, flag(PreferenceKeys.isVideoLabSlowMotion()));
        values.put(Setting.VIDEO_REGULAR_SLOW_MOTION, flag(PreferenceKeys.isVideoLabRegularSlowMotion()));
        values.put(Setting.VIDEO_HDR_SESSION, PreferenceKeys.getVideoHdrSessionType());
        values.put(Setting.VIDEO_SDR_SESSION, PreferenceKeys.getVideoSdrSessionType());
        values.put(Setting.VIDEO_USE_LOGICAL_ID, flag(PreferenceKeys.isVideoUseLogicalId()));
        values.put(Setting.VIDEO_LOGICAL_ID, PreferenceKeys.getVideoLogicalId());
        values.put(Setting.VIDEO_LOGICAL_LENSES, PreferenceKeys.getVideoLogicalLenses());
        values.put(Setting.RAW_DOWNSCALE, flag(PreferenceKeys.isRawVideoDownscale4x()));
        values.put(Setting.RAW_CROP, flag(PreferenceKeys.isRawVideoCrop169()));
        values.put(Setting.RAW_APV_P210, flag(PreferenceKeys.isRawVideoApvP210Input()));
        for (Map.Entry<Setting, String> value : values.entrySet())
            if (value.getValue() == null)
                throw new IllegalStateException("Current setting is unavailable: " + value.getKey());
        return values;
    }

    private static String flag(boolean value) {
        return value ? "1" : "0";
    }

    private static String gains(RggbChannelVector gains) {
        if (gains == null)
            throw new IllegalStateException("Current spot white balance has no gains");
        JsonArray values = new JsonArray();
        for (float gain : new float[]{gains.getRed(), gains.getGreenEven(),
                gains.getGreenOdd(), gains.getBlue()}) {
            if (!Float.isFinite(gain) || gain <= 0)
                throw new IllegalStateException("Current spot white balance gains are invalid");
            values.add(gain);
        }
        return values.toString();
    }

    private static String transform(ColorSpaceTransform transform) {
        if (transform == null) return "null";
        JsonArray values = new JsonArray();
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                android.util.Rational value = transform.getElement(column, row);
                if (!value.isFinite())
                    throw new IllegalStateException("Current spot white balance transform is invalid");
                values.add(value.toString());
            }
        }
        return values.toString();
    }
}
