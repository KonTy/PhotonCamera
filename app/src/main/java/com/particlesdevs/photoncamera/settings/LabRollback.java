package com.particlesdevs.photoncamera.settings;

import android.content.SharedPreferences;

import java.util.Map;

/**
 * Remembers the video settings that were active before the user accepted an unverified Video Lab
 * combination, so a camera fault during that Lab recording can put them back.
 */
public final class LabRollback {
    public static final String FILE = "lab_rollback_v1";
    private static final String PENDING = "pending";
    private static final String PREFIX = "v.";
    private static final String ABSENT = "~";

    private LabRollback() {}

    /** The preference keys an accepted Lab combination may change. */
    public static String[] keys() {
        PreferenceKeys.Key[] keys = {
                PreferenceKeys.Key.KEY_VIDEO_RESOLUTION, PreferenceKeys.Key.KEY_VIDEO_HEVC,
                PreferenceKeys.Key.KEY_VIDEO_APV, PreferenceKeys.Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR,
                PreferenceKeys.Key.KEY_VIDEO_SDR_SESSION_TYPE, PreferenceKeys.Key.KEY_VIDEO_HDR_SESSION_TYPE,
                PreferenceKeys.Key.KEY_EIS_PHOTO, PreferenceKeys.Key.KEY_VIDEO_OIS,
                PreferenceKeys.Key.KEY_VIDEO_BITRATE, PreferenceKeys.Key.KEY_VIDEO_LAB,
                PreferenceKeys.Key.KEY_VIDEO_LAB_FPS, PreferenceKeys.Key.KEY_VIDEO_LAB_COLOR,
                PreferenceKeys.Key.KEY_VIDEO_LAB_SLOW_MOTION,
                PreferenceKeys.Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION,
                PreferenceKeys.Key.KEY_VIDEO_HDR, PreferenceKeys.Key.KEY_FPS_PREVIEW};
        String[] out = new String[keys.length];
        for (int i = 0; i < keys.length; i++) out[i] = keys[i].mValue;
        return out;
    }

    public static void save(SharedPreferences live, SharedPreferences store, String[] keys) {
        Map<String, ?> all = live.getAll();
        SharedPreferences.Editor e = store.edit().clear();
        for (String key : keys) {
            Object v = all.get(key);
            String tag = v == null ? ABSENT : v instanceof Boolean ? "b" : v instanceof Integer ? "i" : "s";
            e.putString(PREFIX + key, v == null ? ABSENT : tag + v);
        }
        e.putBoolean(PENDING, true).apply();
    }

    public static boolean pending(SharedPreferences store) {
        return store.getBoolean(PENDING, false);
    }

    public static void clear(SharedPreferences store) {
        if (pending(store)) store.edit().clear().apply();
    }

    /** Puts the saved values back and clears the snapshot; false when none was pending. */
    public static boolean restore(SharedPreferences live, SharedPreferences store) {
        if (!pending(store)) return false;
        SharedPreferences.Editor e = live.edit();
        for (Map.Entry<String, ?> entry : store.getAll().entrySet()) {
            if (!entry.getKey().startsWith(PREFIX) || !(entry.getValue() instanceof String)) continue;
            String key = entry.getKey().substring(PREFIX.length());
            String raw = (String) entry.getValue();
            if (ABSENT.equals(raw)) e.remove(key);
            else if (raw.startsWith("b")) e.putBoolean(key, Boolean.parseBoolean(raw.substring(1)));
            else if (raw.startsWith("i")) e.putInt(key, Integer.parseInt(raw.substring(1)));
            else e.putString(key, raw.substring(1));
        }
        e.apply();
        store.edit().clear().apply();
        return true;
    }
}
