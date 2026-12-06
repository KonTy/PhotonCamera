package com.particlesdevs.photoncamera.processing.parameters;

/** Night per-sample kappa-sigma clip inside the GPU merge: a contribution farther than kappa*sigma from the running estimate is dropped. */
public final class NightSigmaClip {
    public static final String PREF_KEY = "pref_night_sigma_clip";
    public static final float KAPPA = 3f;
    public static volatile boolean fallback;
    private static long clipped, total;

    private NightSigmaClip() {}

    public static boolean enabled() {
        try {
            android.content.Context c =
                    com.particlesdevs.photoncamera.app.PhotonCamera.getSettingsManagerStatic().getContext();
            return androidx.preference.PreferenceManager.getDefaultSharedPreferences(c).getBoolean(PREF_KEY, true);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Mirrors the merge shader test. */
    public static boolean rejects(float diff, float base, float sigma, float kappa) {
        return kappa > 0 && Math.abs(diff - base) > kappa * sigma;
    }

    public static synchronized void reset() { clipped = 0; total = 0; fallback = false; }

    public static synchronized void add(long c, long t) { clipped += c; total += t; }

    public static synchronized String report(boolean on) {
        if (!on) return "sigmaClip=off";
        return String.format(java.util.Locale.US, "sigmaClip=on kappa=%.1f rejectedPct=%.4f", KAPPA,
                total == 0 ? 0.0 : 100.0 * clipped / total);
    }

    public static synchronized String log() { return fallback ? "sigmaClip=fallback" : report(enabled()); }
}
