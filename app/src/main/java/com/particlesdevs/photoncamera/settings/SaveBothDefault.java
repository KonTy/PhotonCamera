package com.particlesdevs.photoncamera.settings;

import android.content.SharedPreferences;

import com.particlesdevs.photoncamera.capture.PhotoResolutionOptions;

import java.util.Map;

/**
 * One-time move of still modes to RAW + JPEG. A size that only exists as RAW, or a large size that
 * only exists as JPEG, keeps its format. Later user choices are respected.
 */
public final class SaveBothDefault {
    public static final String MARKER = "save_both_default_v1";
    private static final String KEY = "pref_save_raw_key";

    private SaveBothDefault() {}

    public static void migrate(SharedPreferences settings, SharedPreferences remembered) {
        if (settings.getBoolean(MARKER, false)) return;
        SharedPreferences.Editor editor = remembered.edit();
        for (Map.Entry<String, ?> entry : remembered.getAll().entrySet()) {
            String key = entry.getKey();
            if (!(entry.getValue() instanceof String)
                    || !(key.startsWith("last_capture_v1:built-in:photo:")
                    || key.startsWith("last_capture_v1:built-in:night:"))) continue;
            editor.putString(key, upgrade((String) entry.getValue()));
        }
        editor.apply();
        SharedPreferences.Editor marked = settings.edit().putBoolean(MARKER, true);
        // A size that only exists as RAW keeps its format.
        if (settings.contains(KEY)
                && !settings.getString("pref_photo_resolution_key", "").startsWith("max"))
            marked.putString(KEY, "1");
        marked.apply();
    }

    static String upgrade(String record) {
        if (record.contains("\"PHOTO_RESOLUTION\":\"max")) return record;
        return record.replace("\"SAVE_RAW\":\"0\"", "\"SAVE_RAW\":\"1\"")
                .replace("\"SAVE_RAW\":\"2\"", "\"SAVE_RAW\":\"1\"");
    }
}
