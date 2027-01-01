package com.particlesdevs.photoncamera.settings;

import android.content.SharedPreferences;
import android.util.Size;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.capture.PhotoResolutionOptions;
import com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import static com.particlesdevs.photoncamera.settings.PreferenceKeys.Key;
import static com.particlesdevs.photoncamera.settings.SavedCameraMode.Setting;

public final class SavedCameraModePreferences {
    private static final String JOURNAL = "pending_recall_v1";
    private final SharedPreferences active;
    private final SharedPreferences storage;
    private Map<String, String> before;

    public SavedCameraModePreferences(SharedPreferences active, SharedPreferences storage) {
        this.active = Objects.requireNonNull(active);
        this.storage = Objects.requireNonNull(storage);
    }

    public static boolean needsRecovery(SharedPreferences storage) {
        return storage.contains(JOURNAL);
    }

    public static Map<String, String> prepare(SavedCameraMode mode) {
        Map<String, String> values = new LinkedHashMap<>();
        for (Setting setting : Setting.values()) {
            Key key = key(setting);
            if (key == null) continue;
            String value = mode.settings().get(setting);
            // Legacy presets only specified HEVC/AVC. Do not inherit a different
            // recorder from the last video when recalling a concert preset.
            if (setting == Setting.VIDEO_APV && mode.baseMode() != com.particlesdevs.photoncamera.api.CameraMode.VIDEO) continue;
            if (value == null && setting == Setting.VIDEO_APV) value = "0";
            if (value == null && setting == Setting.AF_SUBJECT) value = "off";
            if (value == null && setting == Setting.SCREEN_OFF) value = "0";
            if (value == null && (setting == Setting.GRID || setting == Setting.BRACKET || setting == Setting.AE_METERING)) continue;
            if (value == null && setting == Setting.TIMELAPSE_MOVIE) value = "0";
            if (value == null && setting == Setting.ASTRO) value = "0";
            if (value == null && setting == Setting.HYPERLAPSE) value = "0";
            if (value == null && setting == Setting.HYPERLAPSE_SPEED) value = "8";
            if (value == null && setting == Setting.SUPER_STEADY) value = "0";
            if (value == null && setting == Setting.SUPER_STEADY_PRESET)
                value = com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec
                        .HIKE_RUN_PRESET;
            if (value == null)
                throw new IllegalArgumentException("Saved mode is missing " + setting);
            validate(setting, value);
            values.put(key.mValue, setting == Setting.VIDEO_CODEC
                    ? ("hevc".equals(value) ? "1" : "0") : value);
        }
        values.put(Key.CAMERA_ID.mValue, mode.cameraId());
        values.put(Key.CAMERA_MODE.mValue, Integer.toString(mode.baseMode().ordinal()));
        return values;
    }

    public void preserve(Map<String, String> values) {
        if (before != null || storage.contains(JOURNAL))
            throw new IllegalStateException("An earlier saved-mode recall needs recovery");
        Map<String, ?> current = active.getAll();
        Map<String, String> original = new LinkedHashMap<>();
        for (String key : values.keySet()) original.put(key, originalString(current, key));
        original.put(Key.KEY_SAVE_PER_LENS_SETTINGS.mValue,
                originalString(current, Key.KEY_SAVE_PER_LENS_SETTINGS.mValue));
        JsonObject encoded = new JsonObject();
        original.forEach((key, value) -> encoded.add(key,
                value == null ? JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(value)));
        String journal = encoded.toString();
        if (!storage.edit().putString(JOURNAL, journal).commit()
                || !journal.equals(storage.getString(JOURNAL, null)))
            throw new IllegalStateException("Unable to preserve original camera settings");
        before = original;
    }

    public void stage(Map<String, String> values) {
        if (before == null) preserve(values);
        // The ordinary per-lens listener must not copy the recipe into another lens's settings.
        SharedPreferences.Editor edit = active.edit()
                .putString(Key.KEY_SAVE_PER_LENS_SETTINGS.mValue, "0");
        values.forEach(edit::putString);
        if (!edit.commit()) throw new IllegalStateException("Unable to stage saved camera settings");
        for (Map.Entry<String, String> value : values.entrySet())
            if (!value.getValue().equals(active.getString(value.getKey(), null)))
                throw new IllegalStateException("Saved camera settings were displaced");
    }

    public void restoreLensPolicy() {
        if (before == null) throw new IllegalStateException("No saved-mode settings owner");
        SharedPreferences.Editor edit = active.edit();
        putOrRemove(edit, Key.KEY_SAVE_PER_LENS_SETTINGS.mValue,
                before.get(Key.KEY_SAVE_PER_LENS_SETTINGS.mValue));
        if (!edit.commit()) throw new IllegalStateException("Unable to restore per-lens policy");
    }

    public void accept() {
        if (before == null) throw new IllegalStateException("No saved-mode settings owner");
        if (!storage.edit().remove(JOURNAL).commit())
            throw new IllegalStateException("Unable to finish saved-mode recovery journal");
    }

    public void finish() {
        before = null;
    }

    public boolean recover() {
        String journal = storage.getString(JOURNAL, null);
        if (journal == null) return false;
        JsonObject encoded;
        try {
            if (journal.length() > 262_144)
                throw new IllegalArgumentException("Saved-mode recovery journal is too large");
            encoded = JsonParser.parseString(journal).getAsJsonObject();
        } catch (com.google.gson.JsonParseException error) {
            throw new IllegalArgumentException("Unreadable saved-mode recovery journal", error);
        }
        Map<String, String> original = new LinkedHashMap<>();
        java.util.Set<String> allowed = new java.util.HashSet<>();
        for (Setting setting : Setting.values()) {
            Key key = key(setting);
            if (key != null) allowed.add(key.mValue);
        }
        allowed.add(Key.CAMERA_ID.mValue);
        allowed.add(Key.CAMERA_MODE.mValue);
        allowed.add(Key.KEY_SAVE_PER_LENS_SETTINGS.mValue);
        for (Map.Entry<String, JsonElement> entry : encoded.entrySet()) {
            if (!allowed.contains(entry.getKey())
                    || (!entry.getValue().isJsonNull() && (!entry.getValue().isJsonPrimitive()
                    || !entry.getValue().getAsJsonPrimitive().isString())))
                throw new IllegalArgumentException("Invalid saved-mode recovery journal");
            original.put(entry.getKey(), entry.getValue().isJsonNull()
                    ? null : entry.getValue().getAsString());
        }
        if (!original.containsKey(Key.KEY_SAVE_PER_LENS_SETTINGS.mValue))
            throw new IllegalArgumentException("Saved-mode recovery has no per-lens policy");
        before = original;
        rollback();
        return true;
    }

    public void rollback() {
        if (before == null) return;
        if (!storage.contains(JOURNAL)) {
            JsonObject encoded = new JsonObject();
            before.forEach((key, value) -> encoded.add(key, value == null
                    ? JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(value)));
            String copy = encoded.toString();
            if (!storage.edit().putString(JOURNAL, copy).commit()
                    || !copy.equals(storage.getString(JOURNAL, null)))
                throw new IllegalStateException("Unable to preserve settings before rollback");
        }
        // Restore the ordinary source-lens settings before recovering exact affected values.
        restoreLensPolicy();
        String camera = before.get(Key.CAMERA_ID.mValue);
        if (camera != null && !camera.equals(active.getString(Key.CAMERA_ID.mValue, null))) {
            if (!active.edit().putString(Key.CAMERA_ID.mValue, camera).commit())
                throw new IllegalStateException("Unable to restore original camera route");
        }
        if (!active.edit().putString(Key.KEY_SAVE_PER_LENS_SETTINGS.mValue, "0").commit())
            throw new IllegalStateException("Unable to protect per-lens settings during recovery");
        SharedPreferences.Editor edit = active.edit();
        before.forEach((key, value) -> {
            if (!key.equals(Key.KEY_SAVE_PER_LENS_SETTINGS.mValue)) putOrRemove(edit, key, value);
        });
        if (!edit.commit()) throw new IllegalStateException("Unable to recover original camera settings");
        restoreLensPolicy();
        accept();
        finish();
    }

    private static String originalString(Map<String, ?> current, String key) {
        Object value = current.get(key);
        if (value != null && !(value instanceof String))
            throw new IllegalArgumentException("Camera setting has an unsupported stored type: " + key);
        return (String) value;
    }

    private static void putOrRemove(SharedPreferences.Editor edit, String key, String value) {
        if (value == null) edit.remove(key);
        else edit.putString(key, value);
    }

    static void validate(Setting setting, String value) {
        switch (setting) {
            case GRID: case BRACKET: case AE_METERING:
                Integer.parseInt(value); break;
            case AF_SUBJECT: oneOf(value, "off", "person"); break;
            case VIDEO_CODEC:
                oneOf(value, "avc", "hevc"); break;
            case VIDEO_COLOR:
                oneOf(value, "limited", "full"); break;
            case VIDEO_LAB_COLOR:
                oneOf(value, "sdr8", "sdr10", "hlg10", "hdr10"); break;
            case VIDEO_HDR_TRANSFER:
                oneOf(value, "hlg", "pq"); break;
            case AF_AREA:
                oneOf(value, "legacy", "auto", "center", "spot", "small", "spot_m", "spot_l", "zone", "wide", "regions"); break;
            case RAW_CONTAINER:
                oneOf(value, PreferenceKeys.CONTAINER_ZIP, PreferenceKeys.CONTAINER_DNG,
                        PreferenceKeys.CONTAINER_MCRAW, PreferenceKeys.CONTAINER_APV); break;
            case PHOTO_RESOLUTION:
                if (PhotoResolutionOptions.NATIVE.equals(value)
                        || (PhotoResolutionOptions.NATIVE + PhotoResolutionOptions.WIDE_SUFFIX).equals(value)) break;
                PhotoResolutionOptions.Parsed photo = PhotoResolutionOptions.parse(value);
                if (photo.width <= 0 || photo.height <= 0 || (photo.maxRes && photo.wide169))
                    throw new IllegalArgumentException("Invalid saved photo resolution: " + value);
                break;
            case EIS:
                oneOf(value, "0", "1", "2", "3", "4", "5"); break;
            case VIDEO_RESOLUTION:
                if (!com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport
                        .FORCED_EIGHT_K_OUTPUT.equals(value)) requireSize(value);
                break;
            case VIDEO_FPS:
                VideoModeSupport.fpsForMode(Integer.parseInt(value)); break;
            case HYPERLAPSE_SPEED:
                if (!com.particlesdevs.photoncamera.capture.HyperlapseCaptureSpec.supportsSpeed(Integer.parseInt(value)))
                    throw new IllegalArgumentException("Unsupported Hyperlapse speed: " + value);
                break;
            case SUPER_STEADY_PRESET:
                if (!com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec
                        .supportsPreset(value))
                    throw new IllegalArgumentException("Unsupported Super Steady preset: " + value);
                break;
            case VIDEO_BITRATE:
                // 0 is Auto.
                if (Integer.parseInt(value) < 0) throw new IllegalArgumentException("Invalid rate");
                break;
            case VIDEO_LAB_FPS: case VIDEO_LAB_BITRATE:
                if (Integer.parseInt(value) <= 0) throw new IllegalArgumentException("Invalid rate");
                break;
            case INTERVAL_COUNT: case INTERVAL_SECONDS:
                int interval = Integer.parseInt(value);
                if (interval < 1 || interval > 300) throw new IllegalArgumentException("Invalid interval");
                break;
            case PHOTO_AF: case VIDEO_AF:
                int af = Integer.parseInt(value);
                if (af < 0 || af > 5) throw new IllegalArgumentException("Invalid autofocus mode");
                break;
            case PHOTO_COLOR: case SAVE_RAW:
                int choice = Integer.parseInt(value);
                if (choice < 0 || choice > 2) throw new IllegalArgumentException("Invalid still setting");
                break;
            case VIDEO_HDR_SESSION: case VIDEO_SDR_SESSION:
                if (!value.isEmpty() && Integer.parseInt(value) < 0)
                    throw new IllegalArgumentException("Invalid video session");
                break;
            case VIDEO_LOGICAL_ID: case VIDEO_LOGICAL_LENSES:
                if (!value.isEmpty() && !value.matches("[0-9]+(?:,[0-9]+)*"))
                    throw new IllegalArgumentException("Invalid logical route");
                break;
            default:
                oneOf(value, "0", "1");
        }
    }

    private static void requireSize(String value) {
        Size size = Size.parseSize(value);
        if (size.getWidth() <= 0 || size.getHeight() <= 0)
            throw new IllegalArgumentException("Invalid saved resolution");
    }

    private static void oneOf(String value, String... allowed) {
        for (String candidate : allowed) if (candidate.equals(value)) return;
        throw new IllegalArgumentException("Unsupported saved setting: " + value);
    }

    private static Key key(Setting setting) {
        switch (setting) {
            case GRID: return Key.KEY_SHOW_GRID;
            case BRACKET: return Key.KEY_BRACKETING_MODE;
            case AE_METERING: return Key.KEY_AE_METERING_STD;
            case AF_SUBJECT: return Key.KEY_AF_SUBJECT;
            case SCREEN_OFF: return Key.KEY_VIDEO_SCREEN_OFF;
            case PHOTO_RESOLUTION: return Key.KEY_PHOTO_RESOLUTION;
            case VIDEO_RESOLUTION: return Key.KEY_VIDEO_RESOLUTION;
            case VIDEO_CODEC: return Key.KEY_VIDEO_HEVC;
            case VIDEO_APV: return Key.KEY_VIDEO_APV;
            case VIDEO_COLOR: return Key.KEY_VIDEO_COLOR_RANGE;
            case VIDEO_FPS: return Key.KEY_FPS_PREVIEW;
            case VIDEO_BITRATE: return Key.KEY_VIDEO_BITRATE;
            case VIDEO_LAB: return Key.KEY_VIDEO_LAB;
            case VIDEO_HDR: return Key.KEY_VIDEO_HDR;
            case VIDEO_HDR_TRANSFER: return Key.KEY_VIDEO_HDR_TRANSFER;
            case VIDEO_OIS: return Key.KEY_VIDEO_OIS;
            case EIS: return Key.KEY_EIS_PHOTO;
            case PHOTO_AF: return Key.KEY_AF_MODE;
            case VIDEO_AF: return Key.KEY_VIDEO_AF_MODE;
            case AF_AREA: return Key.KEY_AF_REGION_POLICY;
            case PHOTO_COLOR: return Key.KEY_COLOR_METHOD;
            case SAVE_RAW: return Key.KEY_SAVE_RAW;
            case SAVE_HEIC: return Key.KEY_SAVE_HEIC;
            case ASPECT: return Key.KEY_WIDE169;
            case ASTRO: return Key.KEY_ASTROPHOTOGRAPHY;
            case INTERVAL_COUNT: return Key.KEY_INTERVAL_CAPTURE_COUNT;
            case INTERVAL_SECONDS: return Key.KEY_INTERVAL_CAPTURE_PERIOD;
            case TIMELAPSE_MOVIE: return Key.KEY_TIMELAPSE_MOVIE;
            case HYPERLAPSE: return Key.KEY_HYPERLAPSE;
            case HYPERLAPSE_SPEED: return Key.KEY_HYPERLAPSE_SPEED;
            case SUPER_STEADY: return Key.KEY_SUPER_STEADY;
            case SUPER_STEADY_PRESET: return Key.KEY_SUPER_STEADY_PRESET;
            case RAW_CONTAINER: return Key.KEY_RAWVIDEO_CONTAINER;
            case VIDEO_LAB_FPS: return Key.KEY_VIDEO_LAB_FPS;
            case VIDEO_LAB_BITRATE: return Key.KEY_VIDEO_LAB_BITRATE;
            case VIDEO_LAB_COLOR: return Key.KEY_VIDEO_LAB_COLOR;
            case VIDEO_RECORD_ONLY_HDR: return Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR;
            case VIDEO_SLOW_MOTION: return Key.KEY_VIDEO_LAB_SLOW_MOTION;
            case VIDEO_REGULAR_SLOW_MOTION: return Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION;
            case VIDEO_HDR_SESSION: return Key.KEY_VIDEO_HDR_SESSION_TYPE;
            case VIDEO_SDR_SESSION: return Key.KEY_VIDEO_SDR_SESSION_TYPE;
            case VIDEO_USE_LOGICAL_ID: return Key.KEY_VIDEO_USE_LOGICAL_ID;
            case VIDEO_LOGICAL_ID: return Key.KEY_VIDEO_LOGICAL_ID;
            case VIDEO_LOGICAL_LENSES: return Key.KEY_VIDEO_LOGICAL_LENSES;
            case RAW_DOWNSCALE: return Key.KEY_RAWVIDEO_DOWNSCALE_4X;
            case RAW_CROP: return Key.KEY_RAWVIDEO_CROP_169;
            case RAW_APV_P210: return Key.KEY_RAWVIDEO_APV_P210_INPUT;
            case STILL_FRAMES: case PHOTO_STEADY:
            case SPOT_WB: case SPOT_WB_GAINS: case SPOT_WB_TRANSFORM: case SPOT_WB_TINT:
                return null;
            default: throw new IllegalArgumentException("Unknown saved setting");
        }
    }
}
