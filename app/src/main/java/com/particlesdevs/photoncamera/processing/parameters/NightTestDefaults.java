package com.particlesdevs.photoncamera.processing.parameters;

import android.content.SharedPreferences;

/** One-time migration that turns the Night test options on; later user changes are respected. */
public final class NightTestDefaults {
    public static final String MARKER = "night_test_defaults_v1";
    public static final String MARKER_V2 = "night_test_defaults_v2";
    public static final String MARKER_V3 = "night_test_defaults_v3";
    private static final String STRENGTH_KEY = "night_ai_denoise_strength";
    private static final String[] KEYS = {
            "night_ai_denoise", "pref_night_linear_denoise", "pref_night_long_stack", "pref_night_3mp"};

    private NightTestDefaults() {}

    /** Returns true if any migration step ran now. v2 raises the AI denoise strength to 100 once. */
    public static boolean migrate(SharedPreferences p) {
        boolean ran = false;
        if (!p.getBoolean(MARKER, false)) {
            SharedPreferences.Editor e = p.edit();
            for (String k : KEYS) e.putBoolean(k, true);
            e.putBoolean(MARKER, true).apply();
            ran = true;
        }
        if (!p.getBoolean(MARKER_V2, false)) {
            SharedPreferences.Editor e = p.edit();
            e.putString(STRENGTH_KEY, "100");
            e.putBoolean(MARKER_V2, true).apply();
            ran = true;
        }
        if (!p.getBoolean(MARKER_V3, false)) {
            p.edit().putBoolean(NightSigmaClip.PREF_KEY, true).putBoolean(MARKER_V3, true).apply();
            ran = true;
        }
        return ran;
    }
}
