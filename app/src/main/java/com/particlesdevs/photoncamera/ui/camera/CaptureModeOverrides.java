package com.particlesdevs.photoncamera.ui.camera;

import android.content.SharedPreferences;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.api.CaptureModeIds;
import com.particlesdevs.photoncamera.capture.NightSkyTimelapseCapability;
import com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.PreferenceKeys.Key;
import java.util.LinkedHashMap;
import java.util.Map;

/** Keeps temporary capture recipes out of the user's normal configuration. */
final class CaptureModeOverrides {
    static final String JOURNAL = "capture_mode_baseline_v1";
    static final String STAGED = "capture_mode_staged_v1";
    private static final Key[] KEYS = {
            Key.KEY_TIMELAPSE_MOVIE, Key.KEY_INTERVAL_CAPTURE_COUNT, Key.KEY_VIDEO_SCREEN_OFF,
            Key.KEY_ASTROPHOTOGRAPHY, Key.KEY_INTERVAL_CAPTURE_PERIOD,
            Key.KEY_HYPERLAPSE, Key.KEY_HYPERLAPSE_SPEED, Key.KEY_EIS_PHOTO,
            Key.KEY_SUPER_STEADY, Key.KEY_SUPER_STEADY_PRESET,
            Key.KEY_FPS_PREVIEW,
            Key.KEY_VIDEO_LAB, Key.KEY_VIDEO_HEVC, Key.KEY_VIDEO_RESOLUTION, Key.KEY_VIDEO_HDR,
            Key.KEY_VIDEO_BITRATE, Key.KEY_VIDEO_OIS, Key.KEY_VIDEO_APV,
            Key.KEY_VIDEO_LAB_FPS, Key.KEY_VIDEO_LAB_BITRATE, Key.KEY_VIDEO_LAB_COLOR,
            Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, Key.KEY_VIDEO_LAB_SLOW_MOTION,
            Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, Key.KEY_VIDEO_SDR_SESSION_TYPE,
            Key.KEY_VIDEO_HDR_SESSION_TYPE
    };
    private final SharedPreferences settings;
    private final SharedPreferences storage;

    record Checkpoint(Map<String, Object> values, String journal) {}

    CaptureModeOverrides(SharedPreferences settings, SharedPreferences storage) {
        this.settings = settings;
        this.storage = storage;
    }

    static boolean advanced(String id) {
        return CaptureModeIds.TIMELAPSE.equals(id) || CaptureModeIds.NIGHT_TIMELAPSE.equals(id)
                || CaptureModeIds.HYPERLAPSE.equals(id)
                || CaptureModeIds.SUPER_STEADY.equals(id)
                || CaptureModeIds.SLOW_MOTION.equals(id) || CaptureModeIds.SCREEN_OFF_RECORDING.equals(id);
    }

    boolean pending() { return storage.contains(JOURNAL); }

    Checkpoint checkpoint() {
        return new Checkpoint(snapshot(), storage.getString(JOURNAL, null));
    }

    void stage(String id) {
        stage(id, null, null);
    }

    void stage(String id, VideoModeSupport.SlowMotionCapability slowMotion,
               NightSkyTimelapseCapability nightSky) {
        if (!QuickModeOrder.available(id)) throw new IllegalArgumentException("Capture mode is unavailable");
        String slowPreset = null;
        if (CaptureModeIds.SLOW_MOTION.equals(id)) {
            if (slowMotion == null)
                throw new IllegalStateException("Slow-motion capability is unavailable");
            slowPreset = slowMotion.presetValue();
        }
        if (CaptureModeIds.NIGHT_TIMELAPSE.equals(id)) {
            if (nightSky == null)
                throw new IllegalStateException("Night-sky timelapse capability is unavailable");
            if (!nightSky.available()) throw new IllegalStateException(nightSky.reason());
            long interval = nightSky.recommendedIntervalMillis();
            if (interval % 1000 != 0 || interval < 1000 || interval > 300_000
                    || nightSky.recommendedFrameCount() < 2 || nightSky.recommendedFrameCount() > 300)
                throw new IllegalArgumentException("Night-sky recommendation cannot be stored as an interval");
        }
        boolean restored = pending();
        if (restored) restoreBaseline();
        else if (advanced(id)) putJournal(encode(snapshot()));
        if (restored && !advanced(id)) return;
        boolean wasSlow = PreferenceKeys.isVideoLabSlowMotion();
        SharedPreferences.Editor edit = settings.edit()
                .putString(Key.KEY_TIMELAPSE_MOVIE.mValue, "0")
                .putString(Key.KEY_VIDEO_SCREEN_OFF.mValue, "0")
                .putString(Key.KEY_HYPERLAPSE.mValue, "0")
                .putString(Key.KEY_SUPER_STEADY.mValue, "0")
                .putString(Key.KEY_VIDEO_LAB_SLOW_MOTION.mValue, "0")
                .putString(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION.mValue, "0");
        if (wasSlow) edit.putString(Key.KEY_VIDEO_LAB.mValue, "0")
                .putString(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR.mValue, "0");
        if (advanced(id) || wasSlow || PreferenceKeys.isTimelapseMovie()
                || PreferenceKeys.isHyperlapse()
                || PreferenceKeys.isSuperSteady()
                || PreferenceKeys.isVideoScreenOffRecording()) commit(edit);
        if (CaptureModeIds.TIMELAPSE.equals(id) || CaptureModeIds.NIGHT_TIMELAPSE.equals(id)) {
            int count = CaptureModeIds.NIGHT_TIMELAPSE.equals(id)
                    ? nightSky.recommendedFrameCount()
                    : com.particlesdevs.photoncamera.capture.TimelapseRules.frameCount(
                    PreferenceKeys.getIntervalCaptureCount());
            commit(settings.edit().putString(Key.KEY_INTERVAL_CAPTURE_COUNT.mValue, Integer.toString(count)));
            if (CaptureModeIds.NIGHT_TIMELAPSE.equals(id)) {
                commit(settings.edit().putString(Key.KEY_ASTROPHOTOGRAPHY.mValue, "1")
                        .putString(Key.KEY_INTERVAL_CAPTURE_PERIOD.mValue,
                                Long.toString(nightSky.recommendedIntervalMillis() / 1000)));
            }
            PreferenceKeys.setTimelapseMovie(true);
            if (!PreferenceKeys.isTimelapseMovie())
                throw new IllegalStateException("Timelapse movie setting was not retained");
        } else if (CaptureModeIds.SLOW_MOTION.equals(id)) {
            PreferenceKeys.applyVideoLabPreset(slowPreset);
            commit(settings.edit().putString(Key.KEY_VIDEO_HDR.mValue, "0"));
            if (!PreferenceKeys.isVideoLabSlowMotion())
                throw new IllegalStateException("Slow-motion preset was not retained");
        } else if (CaptureModeIds.SCREEN_OFF_RECORDING.equals(id)) {
            commit(settings.edit().putString(Key.KEY_VIDEO_SCREEN_OFF.mValue, "1"));
        } else if (CaptureModeIds.HYPERLAPSE.equals(id)) {
            PreferenceKeys.getHyperlapseSpeed();
            commit(settings.edit()
                    .putString(Key.KEY_HYPERLAPSE.mValue, "1")
                    .putString(Key.KEY_FPS_PREVIEW.mValue, "2")
                    .putString(Key.KEY_VIDEO_LAB.mValue, "0")
                    .putString(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR.mValue, "0")
                    .putString(Key.KEY_VIDEO_HDR.mValue, "0")
                    .putString(Key.KEY_EIS_PHOTO.mValue, "1"));
        } else if (CaptureModeIds.SUPER_STEADY.equals(id)) {
            commit(settings.edit()
                    .putString(Key.KEY_SUPER_STEADY.mValue, "1")
                    .putString(Key.KEY_SUPER_STEADY_PRESET.mValue,
                            PreferenceKeys.getSuperSteadyPreset())
                    .putString(Key.KEY_FPS_PREVIEW.mValue, "2")
                    .putString(Key.KEY_VIDEO_HEVC.mValue, "1")
                    .putString(Key.KEY_VIDEO_BITRATE.mValue, "50")
                    .putString(Key.KEY_VIDEO_LAB.mValue, "0")
                    .putString(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR.mValue, "0")
                    .putString(Key.KEY_VIDEO_HDR.mValue, "0")
                    .putString(Key.KEY_VIDEO_SDR_SESSION_TYPE.mValue, "0")
                    .putString(Key.KEY_VIDEO_HDR_SESSION_TYPE.mValue, "0")
                    .putString(Key.KEY_VIDEO_OIS.mValue, "0")
                    .putString(Key.KEY_EIS_PHOTO.mValue, "0"));
        }
        if (advanced(id)) putStaged(encode(snapshot()));
    }

    void finish(String id) {
        if (!advanced(id)) {
            putJournal(null);
            storage.edit().remove(STAGED).commit();
        }
    }

    void rollback(Checkpoint checkpoint) {
        write(checkpoint.values());
        putJournal(checkpoint.journal());
        if (checkpoint.journal() == null) storage.edit().remove(STAGED).commit();
    }

    /** Restores only what the mode itself changed; values the user edited inside the mode are kept. */
    void recover() {
        if (!pending()) return;
        restoreBaseline();
        putJournal(null);
        storage.edit().remove(STAGED).commit();
    }

    private void restoreBaseline() {
        Map<String, Object> baseline = decode(storage.getString(JOURNAL, null));
        String stagedText = storage.getString(STAGED, null);
        if (stagedText != null) {
            Map<String, Object> staged = decode(stagedText);
            Map<String, ?> current = settings.getAll();
            baseline.keySet().removeIf(key -> !java.util.Objects.equals(current.get(key), staged.get(key)));
        }
        write(baseline);
    }

    private void putStaged(String value) {
        if (!storage.edit().putString(STAGED, value).commit())
            throw new IllegalStateException("Capture-mode staged values were not retained");
    }

    private Map<String, Object> snapshot() {
        Map<String, ?> all = settings.getAll();
        Map<String, Object> values = new LinkedHashMap<>();
        for (Key key : KEYS) {
            Object value = all.get(key.mValue);
            if (value != null && !(value instanceof String) && !(value instanceof Boolean))
                throw new IllegalStateException("Unsupported capture preference: " + key.name());
            values.put(key.mValue, value);
        }
        return values;
    }

    private String encode(Map<String, Object> values) {
        JsonObject json = new JsonObject();
        values.forEach((key, value) -> {
            if (value == null) json.add(key, JsonNull.INSTANCE);
            else if (value instanceof String) json.addProperty(key, (String) value);
            else json.addProperty(key, (Boolean) value);
        });
        return json.toString();
    }

    private Map<String, Object> decode(String value) {
        if (value == null || value.length() > 16384)
            throw new IllegalStateException("Invalid capture-mode recovery journal");
        com.google.gson.JsonElement parsed;
        try {
            parsed = JsonParser.parseString(value);
        } catch (com.google.gson.JsonParseException error) {
            throw new IllegalStateException("Invalid capture-mode recovery journal", error);
        }
        if (!parsed.isJsonObject()) throw new IllegalStateException("Invalid capture-mode recovery journal");
        JsonObject json = parsed.getAsJsonObject();
        for (Map.Entry<String, com.google.gson.JsonElement> entry : json.entrySet()) {
            if (!knownKey(entry.getKey()))
                throw new IllegalStateException("Unknown capture-mode recovery value");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Key key : KEYS) {
            var entry = json.get(key.mValue);
            if (entry == null) {
                if (migrationOptional(key)) continue;
                throw new IllegalStateException("Missing capture-mode recovery value");
            }
            if (entry.isJsonNull()) result.put(key.mValue, null);
            else if (entry.isJsonPrimitive() && entry.getAsJsonPrimitive().isBoolean())
                result.put(key.mValue, entry.getAsBoolean());
            else if (entry.isJsonPrimitive() && entry.getAsJsonPrimitive().isString())
                result.put(key.mValue, entry.getAsString());
            else throw new IllegalStateException("Invalid capture-mode recovery value");
        }
        return result;
    }

    private static boolean knownKey(String name) {
        for (Key key : KEYS) if (key.mValue.equals(name)) return true;
        return false;
    }

    private static boolean migrationOptional(Key key) {
        return key == Key.KEY_SUPER_STEADY || key == Key.KEY_SUPER_STEADY_PRESET
                || key == Key.KEY_VIDEO_BITRATE || key == Key.KEY_VIDEO_OIS || key == Key.KEY_VIDEO_APV
                || key == Key.KEY_ASTROPHOTOGRAPHY || key == Key.KEY_INTERVAL_CAPTURE_PERIOD;
    }

    private void write(Map<String, Object> values) {
        SharedPreferences.Editor edit = settings.edit();
        values.forEach((key, value) -> {
            if (value == null) edit.remove(key);
            else if (value instanceof String) edit.putString(key, (String) value);
            else edit.putBoolean(key, (Boolean) value);
        });
        commit(edit);
    }

    private void putJournal(String value) {
        if (value != null && value.length() > 16384)
            throw new IllegalStateException("Capture-mode recovery journal is too large");
        SharedPreferences.Editor edit = storage.edit();
        if (value == null) edit.remove(JOURNAL);
        else edit.putString(JOURNAL, value);
        if (!edit.commit() || !java.util.Objects.equals(value, storage.getString(JOURNAL, null)))
            throw new IllegalStateException("Capture-mode recovery journal was not retained");
    }

    private static void commit(SharedPreferences.Editor edit) {
        if (!edit.commit()) throw new IllegalStateException("Capture-mode settings were not retained");
    }
}
