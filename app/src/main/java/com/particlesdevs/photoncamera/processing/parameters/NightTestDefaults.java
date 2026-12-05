package com.particlesdevs.photoncamera.processing.parameters;

import android.content.SharedPreferences;

/** One-time migration that turns the Night test options on; later user changes are respected. */
public final class NightTestDefaults {
    public static final String MARKER = "night_test_defaults_v1";
    private static final String[] KEYS = {
            "night_ai_denoise", "pref_night_linear_denoise", "pref_night_long_stack", "pref_night_3mp"};

    private NightTestDefaults() {}

    /** Returns true if the migration ran now. */
    public static boolean migrate(SharedPreferences p) {
        if (p.getBoolean(MARKER, false)) return false;
        SharedPreferences.Editor e = p.edit();
        for (String k : KEYS) e.putBoolean(k, true);
        e.putBoolean(MARKER, true).apply();
        return true;
    }
}
