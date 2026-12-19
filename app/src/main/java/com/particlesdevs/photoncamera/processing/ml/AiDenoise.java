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
    /** Optional pause (ms, 0-50) after each tile so the UI keeps the GPU; default 0 = off. */
    public static final String PREF_YIELD_MS = "night_ai_denoise_yield_ms";
    private static final long WARM_MAX_AGE_MS = 120_000;
    private static final long WARM_MIN_FREE_BYTES = 600L << 20;
    private static final WarmModelCache<AiDenoiseNcnn> WARM =
            new WarmModelCache<>(WARM_MAX_AGE_MS, System::currentTimeMillis);
    /** Optional per-tile progress sink set by the UI/pipeline owner. */
    public static volatile AiDenoiseTiler.TileObserver tileObserver;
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

    /** Test override: Android/data/<package>/files/ai_denoise_off (adb can write it) disables AI denoise. */
    private static boolean offByFile() {
        try {
            Context c = PhotonCamera.getSettingsManagerStatic().getContext();
            java.io.File base = c.getExternalFilesDir(null);
            return base != null && new java.io.File(base, "ai_denoise_off").isFile();
        } catch (Throwable t) {
            return false;
        }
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

    /**
     * Yield pause: Android/data/&lt;package&gt;/files/night_ai_denoise_yield_ms (adb can write it, no run-as)
     * wins over the string pref; absent or invalid means 0.
     */
    private static long yieldOverrideMs(Context c, SharedPreferences p) {
        try {
            java.io.File base = c.getExternalFilesDir(null);
            java.io.File f = base == null ? null : new java.io.File(base, PREF_YIELD_MS);
            if (f != null && f.isFile()) {
                return AiDenoiseTiler.parseYieldMs(new String(java.nio.file.Files.readAllBytes(f.toPath())));
            }
            return AiDenoiseTiler.parseYieldMs(p.getString(PREF_YIELD_MS, "0"));
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Loads and warms the model in the background (Night capture start) when memory allows. */
    public static void prewarm() {
        SharedPreferences p = prefs();
        if (p == null || !p.getBoolean(PREF_ENABLED, true) || offByFile()) return;
        try {
            Context c = PhotonCamera.getSettingsManagerStatic().getContext();
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            if (!WarmModelCache.memoryAllows(mi.availMem, mi.lowMemory, WARM_MIN_FREE_BYTES)) {
                Log.i("NightStream", "aiDenoise prewarm skipped: low memory avail=" + (mi.availMem >> 20) + "MB");
                return;
            }
            final long ticket = WARM.begin();
            final android.content.res.AssetManager assets = c.getAssets();
            Thread t = new Thread(() -> {
                long t0 = System.currentTimeMillis();
                AiDenoiseNcnn net = warmLoad(assets);
                boolean stored = WARM.put(ticket, net);
                Log.i("NightStream", "aiDenoise prewarm " + (stored ? "ready" : "dropped") + " ms="
                        + (System.currentTimeMillis() - t0));
            }, "ai-denoise-prewarm");
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        } catch (Throwable t) {
            Log.i("NightStream", "aiDenoise prewarm failed " + t);
        }
    }

    /** Frees a prewarmed model (capture cancelled or mode left). */
    public static void release() {
        WARM.release();
    }

    private static AiDenoiseNcnn warmLoad(android.content.res.AssetManager assets) {
        AiDenoiseNcnn net = AiDenoiseNcnn.load(assets, true);
        if (net == null) return null;
        java.nio.FloatBuffer wi = AiDenoiseTiler.newTileBuffer(TILE), wo = AiDenoiseTiler.newTileBuffer(TILE);
        for (int i = 0; i < 3 * TILE * TILE; i++) wi.put(i, 0.5f);
        if (!net.isGpu() || !net.run(wi, wo, TILE)) {
            net.close();
            return null;
        }
        return net;
    }

    /** @return true if the AI pass completed, so the standard denoise can be skipped. */
    public static boolean denoise(int[] px, int w, int h) {
        lastLog = "aiDenoise=off";
        SharedPreferences p = prefs();
        if (p == null || !p.getBoolean(PREF_ENABLED, true) || offByFile()) return false;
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
        float darkMean = darkMean(px);
        if (darkMean < DARK_MEAN) {
            lastLog = String.format(Locale.US, "aiDenoise=on model=%s aiSkip=dark mean=%.4f", model, darkMean);
            Log.i("NightStream", lastLog);
            return false;
        }
        sigmaHint = measureSigma(px, w, h);
        passes = adaptivePasses(passes, sigmaHint);
        long t0 = System.currentTimeMillis();
        AiDenoiseNcnn net = null;
        try {
            Context c = PhotonCamera.getSettingsManagerStatic().getContext();
            net = WARM.take();
            boolean prewarmed = net != null;
            if (net == null) net = warmLoad(c.getAssets());
            long loadMs = System.currentTimeMillis() - t0;
            if (net == null) return fail(model, "load or gpu warm-up failed", 0, 0);
            String backend = "gpu";
            long yieldMs = yieldOverrideMs(c, p);
            int[] original = px.clone();
            int tiles = 0;
            int tileFallbacks = 0;
            long aiMs = 0;
            String reject = null;
            for (int i = 0; i < passes; i++) {
                AiDenoiseTiler.Result r = AiDenoiseTiler.apply(px, w, h, TILE, OVERLAP, strength, net,
                        BUDGET_MS, tileObserver, yieldMs);
                tiles += r.tiles;
                tileFallbacks += r.tileFallbacks;
                aiMs += r.ms;
                if (reject == null) reject = r.firstReject;
                if (!r.ok) {
                    System.arraycopy(original, 0, px, 0, px.length);
                    return fail(model, r.error + (i > 0 ? " (pass " + (i + 1) + ")" : ""), tiles, aiMs, backend);
                }
            }
            if (tileFallbacks * 2 > tiles) {
                System.arraycopy(original, 0, px, 0, px.length);
                return fail(model, "unreliable on this input aiTileFallback=" + tileFallbacks + "/" + tiles + " reject=" + reject,
                        tiles, aiMs, backend);
            }
            lastLog = String.format(Locale.US,
                    "aiDenoise=on size=%dx%d model=%s tiles=%d aiMs=%d backend=%s strength=%.2f passes=%d sigma=%.1f aiTileFallback=%d loadMs=%d prewarmed=%b yieldMs=%d",
                    w, h, model, tiles, aiMs, backend, strength, passes, sigmaHint, tileFallbacks, loadMs, prewarmed, AiDenoiseTiler.clampYieldMs(yieldMs));
            Log.i("NightStream", lastLog);
            return true;
        } catch (Throwable t) {
            return fail(model, "exception " + t, 0, 0);
        } finally {
            if (net != null) net.close();
        }
    }

    /** Inputs this dark on every channel are out of the model's range (it adds a large offset): skip inference. */
    static final float DARK_MEAN = 0.005f;

    /** Largest per-channel mean of the ARGB pixels in [0,1] (so the result is below the cutoff only if all are). */
    static float darkMean(int[] px) {
        if (px.length == 0) return 1f;
        long r = 0, g = 0, b = 0;
        for (int p : px) {
            r += (p >> 16) & 255;
            g += (p >> 8) & 255;
            b += p & 255;
        }
        return Math.max(r, Math.max(g, b)) / (255f * px.length);
    }

    /** Noise sigma (8-bit levels) of the actual AI input: MAD of a 3x3 Laplacian-style high-pass on luma. */
    static float measureSigma(int[] px, int w, int h) {
        int[] hist = new int[256];
        int n = 0;
        for (int y = 1; y < h - 1; y += 2) {
            for (int x = 1; x < w - 1; x += 2) {
                int i = y * w + x;
                int c = luma(px[i]);
                int d = Math.abs(4 * c - luma(px[i - 1]) - luma(px[i + 1]) - luma(px[i - w]) - luma(px[i + w]));
                hist[Math.min(255, d / 4)]++;
                n++;
            }
        }
        if (n == 0) return 0f;
        int acc = 0, m = 0;
        while (m < 255 && acc + hist[m] < n / 2) acc += hist[m++];
        return (float) (1.4826 * (m + 0.5) / Math.sqrt(1.25));
    }

    private static int luma(int p) {
        return (((p >> 16) & 255) * 77 + ((p >> 8) & 255) * 150 + (p & 255) * 29) >> 8;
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
