package com.particlesdevs.photoncamera.settings;

import android.content.SharedPreferences;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.capture.PhotoResolutionOptions;

/** Ordinary still-mode choices, separate from the active values staged by saved modes. */
final class StillResolutionMemory {
    private final SharedPreferences preferences;

    StillResolutionMemory(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    static boolean supports(CameraMode mode) {
        return mode != CameraMode.VIDEO && mode != CameraMode.RAWVIDEO;
    }

    void migrateActiveChoice(CameraMode mode, String lens, String resolution, boolean wide) {
        if (preferences.getBoolean("migrated", false)) return;
        if (resolution != null) remember(mode, lens, resolution, wide);
        preferences.edit().putBoolean("migrated", true).apply();
    }

    void remember(CameraMode mode, String lens, String resolution, boolean wide) {
        if (!supports(mode) || lens == null || lens.isEmpty()) return;
        preferences.edit().putString(key(mode, lens),
                PhotoResolutionOptions.combine(resolution, wide)).apply();
    }

    String get(CameraMode mode, String lens, String fallback) {
        return preferences.getString(key(mode, lens), fallback);
    }

    private static String key(CameraMode mode, String lens) {
        return mode.name() + ':' + lens;
    }
}
