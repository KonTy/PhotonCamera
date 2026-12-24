package com.particlesdevs.photoncamera.settings;

import com.particlesdevs.photoncamera.api.CameraMode;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record SavedCameraMode(String id, String name, CameraMode baseMode, String cameraId,
                              double zoom, Manual manual, Map<Setting, String> settings,
                              boolean pinned) {
    public enum Setting {
        PHOTO_RESOLUTION, VIDEO_RESOLUTION, VIDEO_CODEC, VIDEO_APV, VIDEO_COLOR, VIDEO_FPS,
        VIDEO_BITRATE, VIDEO_LAB, VIDEO_HDR, VIDEO_HDR_TRANSFER, VIDEO_OIS, EIS,
        PHOTO_AF, VIDEO_AF, AF_AREA, PHOTO_COLOR, SAVE_RAW, SAVE_HEIC, ASPECT, ASTRO,
        INTERVAL_COUNT, INTERVAL_SECONDS, TIMELAPSE_MOVIE, RAW_CONTAINER,
        HYPERLAPSE, HYPERLAPSE_SPEED, SUPER_STEADY, SUPER_STEADY_PRESET,
        VIDEO_LAB_FPS, VIDEO_LAB_BITRATE, VIDEO_LAB_COLOR, VIDEO_RECORD_ONLY_HDR,
        VIDEO_SLOW_MOTION, VIDEO_REGULAR_SLOW_MOTION, VIDEO_HDR_SESSION, VIDEO_SDR_SESSION,
        VIDEO_USE_LOGICAL_ID, VIDEO_LOGICAL_ID, VIDEO_LOGICAL_LENSES,
        RAW_DOWNSCALE, RAW_CROP, RAW_APV_P210,
        SPOT_WB, SPOT_WB_GAINS, SPOT_WB_TRANSFORM, SPOT_WB_TINT,
        GRID, AF_SUBJECT, SCREEN_OFF, BRACKET, STILL_FRAMES, PHOTO_STEADY, AE_METERING
    }

    public record Manual(double iso, double exposureNs, double ev, double focusDiopters,
                         double whiteBalanceKelvin) {
        public Manual {
            if (!Double.isFinite(iso) || iso < 0 || !Double.isFinite(exposureNs)
                    || exposureNs < 0 || !Double.isFinite(ev)
                    || !Double.isFinite(focusDiopters)
                    || (focusDiopters < 0 && focusDiopters != -1)
                    || !Double.isFinite(whiteBalanceKelvin) || whiteBalanceKelvin < 0) {
                throw new IllegalArgumentException("Invalid saved manual controls");
            }
        }
    }

    /** A video recipe can travel between compatible lenses, but native zoom, focus and
     * spot-WB calibration belong to the original sensor. Never modify the stored preset. */
    public SavedCameraMode videoOnLens(String lens, double nativeZoom) {
        if (baseMode != CameraMode.VIDEO || cameraId.equals(lens)) return this;
        EnumMap<Setting, String> values = new EnumMap<>(Setting.class);
        values.putAll(settings);
        boolean spot = "1".equals(values.get(Setting.SPOT_WB));
        if (spot) values.put(Setting.SPOT_WB, "0");
        Manual adapted = new Manual(manual.iso, manual.exposureNs, manual.ev, -1,
                spot ? 0 : manual.whiteBalanceKelvin);
        return new SavedCameraMode(id, name, baseMode, lens, nativeZoom, adapted, values, pinned);
    }

    /** The same settings with every manual control back on automatic. */
    public SavedCameraMode withoutManual() {
        return new SavedCameraMode(id, name, baseMode, cameraId, zoom,
                new Manual(0, 0, 0, -1, 0), settings, pinned);
    }

    public SavedCameraMode {
        Objects.requireNonNull(id, "id");
        if (!UUID.fromString(id).toString().equals(id))
            throw new IllegalArgumentException("Invalid saved mode identity");
        Objects.requireNonNull(name, "name");
        name = normalizedName(name);
        if (name.isEmpty() || name.length() > 64 || name.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("A mode needs a readable name of at most 64 characters");
        Objects.requireNonNull(baseMode, "baseMode");
        Objects.requireNonNull(cameraId, "cameraId");
        if (cameraId.trim().isEmpty() || cameraId.length() > 128 || !Double.isFinite(zoom) || zoom <= 0)
            throw new IllegalArgumentException("Invalid saved camera route or zoom");
        Objects.requireNonNull(manual, "manual");
        Objects.requireNonNull(settings, "settings");
        EnumMap<Setting, String> copy = new EnumMap<>(Setting.class);
        for (Map.Entry<Setting, String> entry : settings.entrySet()) {
            String value = Objects.requireNonNull(entry.getValue(), "setting value");
            int limit = entry.getKey() == Setting.SPOT_WB_TRANSFORM ? 512 : 128;
            if (value.length() > limit)
                throw new IllegalArgumentException("Saved setting value is too long");
            copy.put(Objects.requireNonNull(entry.getKey(), "setting"), value);
        }
        settings = Collections.unmodifiableMap(copy);
    }

    private static String normalizedName(String name) {
        int start = 0;
        int end = name.length();
        while (start < end) {
            int point = name.codePointAt(start);
            if (!Character.isWhitespace(point) && !Character.isSpaceChar(point)) break;
            start += Character.charCount(point);
        }
        while (end > start) {
            int point = name.codePointBefore(end);
            if (!Character.isWhitespace(point) && !Character.isSpaceChar(point)) break;
            end -= Character.charCount(point);
        }
        return name.substring(start, end);
    }
}
