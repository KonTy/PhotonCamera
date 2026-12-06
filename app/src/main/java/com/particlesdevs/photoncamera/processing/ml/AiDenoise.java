package com.particlesdevs.photoncamera.processing.ml;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.util.Log;

import java.util.Locale;

/**
 * Optional on-device AI denoise for Night output. Never throws: any failure leaves the pixels
 * untouched and the caller falls back to the standard denoise.
 */
public final class AiDenoise {
    public static final String PREF_ENABLED = "night_ai_denoise";
    public static final String PREF_STRENGTH = "night_ai_denoise_strength";
    public static final String PREF_PASSES = "night_ai_denoise_passes";
    private static final int TILE = 384;
    private static final int OVERLAP = 32;
    private static final long BUDGET_MS = 45_000;

    /** Last run summary for the NightStream log. */
    /** 8-bit luma noise sigma measured by NightOutputCleanup just before the hook runs. */
    public static volatile double sigmaHint = 0;

    /** Very noisy input gets extra passes: the model is trained for milder noise, so one pass leaves residue. */
    public static int adaptivePasses(int requested, double sigma) {
        int n = sigma >= 24 ? 3 : sigma >= 14 ? 2 : 1;
        return Math.max(requested, n);
    }

    private static volatile String lastLog = "aiDenoise=off";

    private AiDenoise() {
    }

    private static SharedPreferences prefs() {
        try {
            Context c = PhotonCamera.getSettingsManagerStatic().getContext();
            return PreferenceManager.getDefaultSharedPreferences(c);
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean isEnabled() {
        SharedPreferences p = prefs();
        return p != null && p.getBoolean(PREF_ENABLED, true);
    }

    public static String lastLog() {
        return lastLog;
    }

    /** Parses a strength preference (stored as a string 0-100) to [0,1]. */
    static float parseStrength(String s) {
        try {
            return Math.max(0f, Math.min(100f, Float.parseFloat(s))) / 100f;
        } catch (Exception e) {
            return 0.7f;
        }
    }

    /** @return true if the AI pass completed, so the standard denoise can be skipped. */
    public static boolean denoise(int[] px, int w, int h) {
        lastLog = "aiDenoise=off";
        SharedPreferences p = prefs();
        if (p == null || !p.getBoolean(PREF_ENABLED, true)) return false;
        float strength = 1.0f;
        int passes = 1;
        try {
            strength = parseStrength(p.getString(PREF_STRENGTH, "100"));
            passes = "2".equals(p.getString(PREF_PASSES, "1")) ? 2 : 1;
        } catch (Throwable ignored) {
        }
        String model = AiDenoiseNcnn.MODEL_NAME;
        if (strength <= 0f) {
            lastLog = "aiDenoise=on model=" + model + " strength=0 skipped";
            return false;
        }
        passes = adaptivePasses(passes, sigmaHint);
        long t0 = System.currentTimeMillis();
        AiDenoiseNcnn net = null;
        try {
            Context c = PhotonCamera.getSettingsManagerStatic().getContext();
            net = AiDenoiseNcnn.load(c.getAssets(), true);
            long loadMs = System.currentTimeMillis() - t0;
            if (net == null) return fail(model, "load failed", 0, 0);
            boolean gpu = net.isGpu();
            if (!gpu) return fail(model, "no vulkan gpu, cpu too slow", 0, 0, "cpu");
            String backend = "gpu";
            long warmT = System.currentTimeMillis();
            java.nio.FloatBuffer wi = AiDenoiseTiler.newTileBuffer(TILE), wo = AiDenoiseTiler.newTileBuffer(TILE);
            for (int i = 0; i < 3 * TILE * TILE; i++) wi.put(i, 0.5f);
            if (!net.run(wi, wo, TILE)) return fail(model, "gpu warm-up failed", 0, 0, backend);
            loadMs += System.currentTimeMillis() - warmT;
            int tiles = 0;
            long aiMs = 0;
            for (int i = 0; i < passes; i++) {
                AiDenoiseTiler.Result r = AiDenoiseTiler.apply(px, w, h, TILE, OVERLAP, strength, net,
                        BUDGET_MS);
                tiles += r.tiles;
                aiMs += r.ms;
                if (!r.ok) {
                    return fail(model, r.error + (i > 0 ? " (pass " + (i + 1) + ")" : ""), tiles, aiMs, backend);
                }
            }
            lastLog = String.format(Locale.US,
                    "aiDenoise=on model=%s tiles=%d aiMs=%d backend=%s strength=%.2f passes=%d sigma=%.1f loadMs=%d",
                    model, tiles, aiMs, backend, strength, passes, sigmaHint, loadMs);
            Log.i("NightStream", lastLog);
            return true;
        } catch (Throwable t) {
            return fail(model, "exception " + t, 0, 0);
        } finally {
            if (net != null) net.close();
        }
    }

    private static boolean fail(String model, String why, int tiles, long ms) {
        return fail(model, why, tiles, ms, "none");
    }

    private static boolean fail(String model, String why, int tiles, long ms, String backend) {
        lastLog = String.format(Locale.US, "aiDenoise=on model=%s tiles=%d aiMs=%d backend=%s fallback=\"%s\"",
                model, tiles, ms, backend, why);
        Log.w("NightStream", lastLog);
        try {
            PhotonCamera.showToast("AI denoise unavailable, using standard denoise");
        } catch (Throwable ignored) {
        }
        return false;
    }
}
