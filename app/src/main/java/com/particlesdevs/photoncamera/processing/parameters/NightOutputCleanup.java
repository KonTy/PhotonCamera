package com.particlesdevs.photoncamera.processing.parameters;

import android.graphics.Bitmap;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * Post-render clean-up for stacked Night output, in display (sRGB) space:
 * <ol>
 * <li>per-channel black point, so the white-balance-amplified pedestal does not tint shadows;</li>
 * <li>isolated impulse (hot pixel / RTS) removal against the local median, only above k*sigma;</li>
 * <li>edge-preserving luma/RGB bilateral denoise whose strength follows the measured noise.</li>
 * </ol>
 * The noise level is measured from the image itself, so strength tracks the applied gain.
 */
public final class NightOutputCleanup {
    static final int MAX_BLACK_OFFSET = 40;
    static final float BLACK_PERCENTILE = 0.02f;
    static final int BLACK_BRIGHT_GUARD = 90;
    static final double TARGET_LUMA = 75;
    static final double HIGHLIGHT_TARGET = 235, MAX_STRETCH = 2.0;
    static final double MIN_GAMMA = 0.50;
    /** A noise-limited float lift that still leaves the frame near black must be rescued in 8 bit. */
    static final double NOISE_LIMITED_MIN_LUMA = 20;
    static final double DARK_RESCUE_TARGET = 45;
    static final double MAX_BALANCE = 1.08;
    /** Dominant (e.g. green sky) channels may be pulled down further than weak ones are pushed up. */
    static final double MIN_BALANCE_GAIN = 1 / 1.12;
    static final double MAX_LIFTED_BALANCE = 1.10;
    /** Frames this dark before the lift are noise-dominated: strict dot removal, capped shadow gain. */
    static final double DARK_FRAME_LUMA = 30;
    static final double SHADOW_SNR_SIGMA = 6;
    static final double BLACK_PIN = 4;
    static final double TOE_WIDTH = 28;

    public static final class Stats {
        public final int[] blackOffsets = new int[3];
        public boolean blackApplied;
        public double noiseSigma;
        public double stretch = 1;
        public double rangeSigma;
        public int impulses, speckles;
        public double columnBandRms;
        public long elapsedMs;
        public double shadowGain = 1;
        public double chromaLf;
        public double meanBefore, meanAfter, liftGamma = 1;
        public final double[] balance = {1, 1, 1};
        NightFloatTone tone;
        int[] pre8;

        @Override
        public String toString() {
            return String.format(Locale.US,
                    "blackOffsetsRGB=%d/%d/%d blackApplied=%b noiseSigma=%.2f denoiseStrength=%.1f impulsesFiltered=%d columnBandRms=%.2f cleanupMs=%d lumaBeforeLift=%.1f lumaAfterLift=%.1f liftGamma=%.2f liftReason=%s highlightStretch=%.2f neutralGainsRGB=%.2f/%.2f/%.2f shadowLiftGain=%.2f lowFreqChroma=%.2f darkSpeckles=%d",
                    blackOffsets[0], blackOffsets[1], blackOffsets[2], blackApplied, noiseSigma, rangeSigma,
                    impulses, columnBandRms, elapsedMs, meanBefore, meanAfter, liftGamma,
                    liftGamma < 1 ? (liftGamma <= MIN_GAMMA + 1e-3 ? "liftGammaFloor" : "targetLuma") : "none", stretch,
                    balance[0], balance[1], balance[2], shadowGain, chromaLf, speckles);
        }
    }

    private NightOutputCleanup() {}

    /** Optional replacement for the bilateral denoise; returns true if it denoised {@code px}. */
    public interface PostLiftDenoiser {
        boolean denoise(int[] px, int w, int h);
    }

    public static Stats apply(Bitmap bmp) {
        return apply(bmp, null);
    }

    public static Stats apply(Bitmap bmp, PostLiftDenoiser hook) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        Stats s = apply(px, w, h, hook);
        bmp.setPixels(px, 0, w, 0, 0, w, h);
        return s;
    }

    public static Stats apply(int[] px, int w, int h) {
        return apply(px, w, h, null);
    }

    public static Stats apply(int[] px, int w, int h, PostLiftDenoiser hook) {
        return apply(px, w, h, hook, null);
    }

    /**
     * With {@code tone} set, the tone stages record their parameters and the pixels before the spatial stages are
     * kept in {@code Stats.pre8}; the 8-bit shadow dither is skipped because the output is native 10-bit.
     */
    public static Stats apply(int[] px, int w, int h, PostLiftDenoiser hook, NightFloatTone tone) {
        long t0 = System.currentTimeMillis();
        Stats s = new Stats();
        s.tone = tone;
        dump(px, w, h, "1_merge", true);
        blackPoint(px, s);
        s.columnBandRms = removeColumnBanding(px, w, h, tone);
        neutralizeAndLift(px, w, h, s);
        int[] y = lumaPlane(px, w, h);
        s.noiseSigma = estimateNoise(y, w, h);
        if (s.liftGamma >= 1) {
            s.shadowGain = NightShadowLift.apply(px, w, h, shadowGainLimit(s.noiseSigma), tone);
            if (s.shadowGain > 1) {
                y = lumaPlane(px, w, h);
                s.noiseSigma = estimateNoise(y, w, h);
            }
        }
        dump(px, w, h, "2_cleanup_pre", false);
        if (tone != null) s.pre8 = px.clone();
        s.impulses = removeImpulses(px, y, w, h, s.noiseSigma, s.meanBefore < DARK_FRAME_LUMA);
        s.speckles = suppressDarkSpeckles(px, y, w, h, s.noiseSigma);
        s.chromaLf = NightLowFreqChroma.apply(px, w, h, s.noiseSigma);
        s.rangeSigma = Math.max(0, Math.min(48, 2.2 * s.noiseSigma));
        com.particlesdevs.photoncamera.processing.ml.AiDenoise.sigmaHint = s.noiseSigma;
        final int[] preAi = hook != null && reinjectEnabled() ? px.clone() : null;
        if (hook != null && hook.denoise(px, w, h)) {
            s.rangeSigma = 0;
            if (preAi != null) {
                dump(px, w, h, "3_after_ai", false);
                long t1 = System.currentTimeMillis();
                NightAiReinject r = NightAiReinject.apply(preAi, px, w, h);
                com.particlesdevs.photoncamera.util.Log.i("NightOutputCleanup", String.format(java.util.Locale.US,
                        "NightStream aiDetailReinject sigmaR=%.3f meanW=%.3f p95W=%.3f ms=%d",
                        r.sigmaR, r.meanW, r.p95W, System.currentTimeMillis() - t1));
                dump(px, w, h, "3b_after_reinject", false);
            }
        } else if (s.rangeSigma >= 3) bilateral(px, w, h, Math.min(28, s.rangeSigma));
        if (preAi == null) dump(px, w, h, "3_after_ai", false);
        if (tone == null && NightHandheldPolicy.experimental()) shadowDither(px, 0x9E3779B9);
        s.elapsedMs = System.currentTimeMillis() - t0;
        return s;
    }

    /**
     * Gray-world balance of the midtones (bounded) plus a closed-loop gamma lift towards TARGET_LUMA.
     * The gamma curve keeps 255 fixed, so highlights are not clipped.
     */
    /** A floored float lift means the scene is noise-limited; lifting again in 8 bit only amplifies and bands noise. */
    static boolean floatLiftNoiseLimited() {
        return NightHandheldPolicy.lastFloatLiftGamma <= NightHandheldPolicy.MIN_FLOAT_GAMMA + 0.01f
                && NightHandheldPolicy.lastFloatLiftGamma < 1f;
    }

    static void neutralizeAndLift(int[] px, int w, int h, Stats s) {
        double[] sum = new double[3];
        long n = 0;
        double ySum = 0;
        long yN = 0;
        for (int i = 0; i < px.length; i += 7) {
            int p = px[i];
            int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
            int l = (77 * r + 150 * g + 29 * b) >> 8;
            ySum += l;
            yN++;
            if (l >= 4 && l <= 200) {
                sum[0] += r;
                sum[1] += g;
                sum[2] += b;
                n++;
            }
        }
        if (yN == 0) return;
        s.meanBefore = ySum / yN;
        s.meanAfter = s.meanBefore;
        double[] gain = {1, 1, 1};
        if (n > 1000) {
            double m = (sum[0] * 0.299 + sum[1] * 0.587 + sum[2] * 0.114) / (0.299 * n + 0.587 * n + 0.114 * n);
            for (int c = 0; c < 3; c++) {
                gain[c] = sum[c] > 0 ? Math.max(MIN_BALANCE_GAIN, Math.min(MAX_BALANCE, m / (sum[c] / n))) : 1;
            }
            // keep luma unchanged
            double ly = 0.299 * sum[0] * gain[0] + 0.587 * sum[1] * gain[1] + 0.114 * sum[2] * gain[2];
            double l0 = 0.299 * sum[0] + 0.587 * sum[1] + 0.114 * sum[2];
            if (ly > 0) for (int c = 0; c < 3; c++) gain[c] *= l0 / ly;
        }
        double gamma = 1;
        int[] hist = new int[256];
        long hn = 0;
        final boolean nearBlack = s.meanBefore < NOISE_LIMITED_MIN_LUMA;
        final double target = floatLiftNoiseLimited() && nearBlack ? DARK_RESCUE_TARGET : TARGET_LUMA;
        if (s.meanBefore >= 1 && s.meanBefore < target && (!floatLiftNoiseLimited() || nearBlack)) {
            for (int i = 0; i < px.length; i += 7, hn++) hist[luma(px[i])]++;
            double lo = MIN_GAMMA, hi = 1;
            for (int it = 0; it < 14; it++) {
                double mid = (lo + hi) / 2, m = 0;
                for (int v = 0; v < 256; v++) if (hist[v] > 0) m += hist[v] * (double) liftValue(v / 255.0, mid);
                if (m / hn > target) lo = mid; else hi = mid;
            }
            gamma = hi;
        }
        s.liftGamma = gamma;
        System.arraycopy(gain, 0, s.balance, 0, 3);
        if (gamma >= 0.999 && Math.abs(gain[0] - 1) + Math.abs(gain[1] - 1) + Math.abs(gain[2] - 1) < 0.02) return;
        if (hn == 0) for (int i = 0; i < px.length; i += 7, hn++) hist[luma(px[i])]++;
        double stretch = 1;
        long acc = 0;
        for (int v = 0; v < 256; v++) {
            acc += hist[v];
            if (acc >= hn * 0.995) {
                int lifted = liftValue(v / 255.0, gamma);
                if (lifted > 8) stretch = Math.max(1, Math.min(MAX_STRETCH, HIGHLIGHT_TARGET / lifted));
                break;
            }
        }
        // The stretch lifts upper midtones too; never let it overshoot the target mean.
        for (int it = 0; it < 24 && stretch > 1.001 && hn > 0; it++) {
            double est = 0;
            for (int v = 0; v < 256; v++) {
                if (hist[v] == 0) continue;
                int m = liftValue(v / 255.0, gamma);
                est += hist[v] * Math.min(255.0, m * (1 + (stretch - 1) * smooth((m - 40) / 100.0)));
            }
            if (est / hn <= target * 1.2) break;
            stretch = 1 + (stretch - 1) * 0.8;
        }
        s.stretch = stretch;
        // The gamma lift compresses channel ratios, so balance on the lifted data: iterate the gains until
        // the post-lift midtone channel means agree.
        int[][] sel = new int[3][256];
        long selN = 0;
        for (int i = 0; i < px.length; i += 7) {
            int p = px[i];
            int l = luma(p);
            if (l >= 4 && l <= 200) {
                sel[0][(p >> 16) & 255]++;
                sel[1][(p >> 8) & 255]++;
                sel[2][p & 255]++;
                selN++;
            }
        }
        int[][] lut = buildLut(gain, gamma, stretch);
        if (selN > 1000) {
            for (int it = 0; it < 8; it++) {
                double[] mc = new double[3];
                for (int c = 0; c < 3; c++) {
                    for (int v = 0; v < 256; v++) if (sel[c][v] > 0) mc[c] += sel[c][v] * (double) lut[c][v];
                    mc[c] /= selN;
                }
                double m = 0.299 * mc[0] + 0.587 * mc[1] + 0.114 * mc[2];
                boolean done = true;
                for (int c = 0; c < 3; c++) {
                    if (mc[c] < 1) continue;
                    double r = m / mc[c];
                    if (Math.abs(r - 1) > 0.015) done = false;
                    gain[c] = Math.max(1 / MAX_LIFTED_BALANCE, Math.min(MAX_LIFTED_BALANCE,
                            gain[c] * Math.pow(r, 0.85 / Math.max(gamma, MIN_GAMMA))));
                }
                lut = buildLut(gain, gamma, stretch);
                if (done) break;
            }
            System.arraycopy(gain, 0, s.balance, 0, 3);
        }
        if (s.tone != null) {
            s.tone.gain = gain.clone();
            s.tone.gamma = gamma;
            s.tone.stretch = stretch;
            s.tone.lutApplied = true;
        }
        final int[][] fl = lut;
        IntStream.range(0, px.length / 1024 + 1).parallel().forEach(b -> {
            for (int i = b * 1024, e = Math.min(px.length, i + 1024); i < e; i++) {
                int p = px[i];
                px[i] = 0xFF000000 | (fl[0][(p >> 16) & 255] << 16) | (fl[1][(p >> 8) & 255] << 8)
                        | fl[2][p & 255];
            }
        });
        double a = 0;
        long k = 0;
        for (int i = 0; i < px.length; i += 7, k++) a += luma(px[i]);
        s.meanAfter = a / k;
    }

    private static int[][] buildLut(double[] gain, double gamma, double stretch) {
        int[][] lut = new int[3][256];
        for (int c = 0; c < 3; c++) {
            for (int v = 0; v < 256; v++) {
                double wt = smooth((v - BLACK_PIN) / (2 * TOE_WIDTH)) * (1 - smooth((v - 170) / 70.0));
                double x = Math.min(1.0, v * (1 + (gain[c] - 1) * wt) / 255.0);
                int m = liftValue(x, gamma);
                lut[c][v] = (int) Math.min(255, Math.round(m * (1 + (stretch - 1) * smooth((m - 40) / 100.0))));
            }
        }
        return lut;
    }

    /**
     * Gamma lift that fades in over the toe: a pixel at or below BLACK_PIN stays where it was, so the
     * black floor is not raised, while midtones receive the full lift.
     */
    static double smooth(double t) {
        t = Math.min(1.0, Math.max(0.0, t));
        return t * t * (3 - 2 * t);
    }

    static int liftValue(double x, double gamma) {
        double lifted = Math.pow(x, gamma);
        double t = Math.min(1.0, Math.max(0.0, (x * 255.0 - BLACK_PIN) / TOE_WIDTH));
        t = t * t * (3 - 2 * t);
        return (int) Math.round(255.0 * (x + (lifted - x) * t));
    }

    static int[] lumaPlane(int[] px, int w, int h) {
        int[] y = new int[w * h];
        IntStream.range(0, h).parallel().forEach(r -> {
            for (int i = r * w, e = i + w; i < e; i++) y[i] = luma(px[i]);
        });
        return y;
    }

    static int luma(int p) {
        return (77 * ((p >> 16) & 255) + 150 * ((p >> 8) & 255) + 29 * (p & 255)) >> 8;
    }

    /** Subtracts each channel's 0.5th percentile (capped) unless the scene has no real blacks. */
    static void blackPoint(int[] px, Stats s) {
        int[][] hist = new int[3][256];
        int n = 0;
        for (int i = 0; i < px.length; i += 3, n++) {
            int p = px[i];
            hist[0][(p >> 16) & 255]++;
            hist[1][(p >> 8) & 255]++;
            hist[2][p & 255]++;
        }
        int target = Math.max(1, (int) (n * BLACK_PERCENTILE));
        int[] off = new int[3];
        int maxP = 0;
        for (int c = 0; c < 3; c++) {
            int acc = 0, v = 0;
            while (v < 255 && (acc += hist[c][v]) < target) v++;
            maxP = Math.max(maxP, v);
            off[c] = Math.min(v, MAX_BLACK_OFFSET);
        }
        if (maxP > BLACK_BRIGHT_GUARD) return;
        s.blackOffsets[0] = off[0];
        s.blackOffsets[1] = off[1];
        s.blackOffsets[2] = off[2];
        if (off[0] + off[1] + off[2] == 0) return;
        s.blackApplied = true;
        if (s.tone != null) s.tone.blackOff = off.clone();
        int[][] lut = new int[3][256];
        for (int c = 0; c < 3; c++) {
            for (int v = 0; v < 256; v++) {
                lut[c][v] = Math.max(0, Math.min(255, Math.round((v - off[c]) * 255f / (255 - off[c]))));
            }
        }
        IntStream.range(0, px.length / 1024 + 1).parallel().forEach(b -> {
            for (int i = b * 1024, e = Math.min(px.length, i + 1024); i < e; i++) {
                int p = px[i];
                px[i] = 0xFF000000 | (lut[0][(p >> 16) & 255] << 16) | (lut[1][(p >> 8) & 255] << 8)
                        | lut[2][p & 255];
            }
        });
    }

    /** Robust luma noise std (levels) from the 3x3 residual of dark/mid pixels (MAD). */
    static double estimateNoise(int[] y, int w, int h) {
        int[] hist = new int[256];
        int count = 0;
        for (int r = 2; r < h - 2; r += 3) {
            for (int x = 2; x < w - 2; x += 3) {
                int i = r * w + x;
                if (y[i] > 140) continue;
                int sum = y[i - w - 1] + y[i - w] + y[i - w + 1] + y[i - 1] + y[i + 1]
                        + y[i + w - 1] + y[i + w] + y[i + w + 1];
                int d = Math.abs(y[i] * 8 - sum) / 8;
                hist[Math.min(d, 255)]++;
                count++;
            }
        }
        if (count < 100) return 0;
        int acc = 0, med = 0;
        while (med < 255 && (acc += hist[med]) < count / 2) med++;
        // residual std = sigma*sqrt(1+1/8); MAD of |N(0,s)| median = 0.6745 s
        return (med + 0.5) / 0.6745 / Math.sqrt(1.125);
    }

    /** Replaces pixels more than k*sigma from the 5x5 median; returns how many were replaced. */
    static int removeImpulses(int[] px, int[] y, int w, int h, double sigma) {
        return removeImpulses(px, y, w, h, sigma, false);
    }

    /** Largest local shadow gain that keeps the amplified noise sigma below SHADOW_SNR_SIGMA. */
    static double shadowGainLimit(double sigma) {
        return Math.max(1, Math.min(NightShadowLift.MAX_GAIN, SHADOW_SNR_SIGMA / Math.max(sigma, 0.5)));
    }

    /**
     * Real impulses are rare and extreme; a low threshold treated foliage texture as impulses and smeared it.
     * Near-black frames have no texture to protect, so they use the strict threshold and no extreme rule.
     */
    static int removeImpulses(int[] px, int[] y, int w, int h, double sigma, boolean dark) {
        final int thr = dark ? (int) Math.max(16, Math.round(4.0 * sigma))
                : (int) Math.max(IMPULSE_MIN_THRESHOLD, Math.round(6.0 * sigma));
        final int strictThr = (int) Math.max(16, Math.round(4.0 * sigma));
        final int pre = Math.min(thr, strictThr) * 6 / 10;
        int[] out = px.clone();
        int[] counts = new int[h];
        IntStream.range(2, h - 2).parallel().forEach(r -> {
            int[] win = new int[24];
            int c = 0;
            for (int x = 2; x < w - 2; x++) {
                int i = r * w + x, v = y[i], sum = 0, k = 0;
                for (int dy = -2; dy <= 2; dy++) {
                    int o = i + dy * w;
                    for (int dx = -2; dx <= 2; dx++) {
                        if ((dy | dx) == 0) continue;
                        int n = y[o + dx];
                        win[k++] = n;
                        sum += n;
                    }
                }
                int mean = sum / 24;
                if (Math.abs(v - mean) <= pre) continue;
                Arrays.sort(win);
                // Dark flat neighbourhoods (lifted shadows) have no texture to protect: strict there regardless of the global mean.
                boolean strict = dark || (mean < STRICT_LOCAL_LUMA && win[23] - win[0] < 2.5 * strictThr);
                if (!strict && v <= win[23] && v >= win[0]) continue;
                int med = (win[11] + win[12]) >> 1;
                if (Math.abs(v - med) <= (strict ? strictThr : thr)) continue;
                int d = med - v, p = px[i];
                out[i] = 0xFF000000 | (cl(((p >> 16) & 255) + d) << 16) | (cl(((p >> 8) & 255) + d) << 8)
                        | cl((p & 255) + d);
                c++;
            }
            counts[r] = c;
        });
        System.arraycopy(out, 0, px, 0, px.length);
        int total = 0;
        for (int c : counts) total += c;
        return total;
    }

    public static final String PREF_AI_REINJECT = "pref_night_ai_reinject";

    static boolean reinjectEnabled() {
        if (!NightHandheldPolicy.experimental()) return false;
        try {
            android.content.Context c = com.particlesdevs.photoncamera.app.PhotonCamera
                    .getSettingsManagerStatic().getContext();
            return androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
                    .getBoolean(PREF_AI_REINJECT, true);
        } catch (Throwable t) {
            return true;
        }
    }

    static final int IMPULSE_MIN_THRESHOLD = 28;
    public static final String PREF_DEBUG_DUMP = "pref_night_debug_dump";
    private static volatile String dumpTag;
    private static volatile String pendingTag;

    /** Returns the shared dump tag for this shot when the debug pref is on (else null); used by GL stage dumps. */
    public static String beginStageDump() {
        try {
            android.content.Context c = com.particlesdevs.photoncamera.app.PhotonCamera
                    .getSettingsManagerStatic().getContext();
            boolean on = androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
                    .getBoolean(PREF_DEBUG_DUMP, false);
            pendingTag = on ? String.valueOf(System.currentTimeMillis()) : null;
        } catch (Throwable t) {
            pendingTag = null;
        }
        return pendingTag;
    }

    /** Writes an ARGB bitmap as night_<tag>_<stage>.png into DCIM/PhotonDebug. */
    public static void writeStagePng(String tag, String stage, int[] px, int w, int h) {
        try {
            java.io.File dir = new java.io.File(android.os.Environment.getExternalStorageDirectory(), "DCIM/PhotonDebug");
            dir.mkdirs();
            android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888);
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(dir, "night_" + tag + "_" + stage + ".png"))) {
                bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o);
            }
            bm.recycle();
        } catch (Throwable ignored) {
        }
    }

    /** Debug (default off): writes 8-bit PNGs of the pipeline stages to /sdcard/DCIM/PhotonDebug/. */
    static void dump(int[] px, int w, int h, String stage, boolean first) {
        try {
            if (first && pendingTag != null) {
                dumpTag = pendingTag;
                pendingTag = null;
            } else if (first) {
                android.content.Context c = com.particlesdevs.photoncamera.app.PhotonCamera
                        .getSettingsManagerStatic().getContext();
                boolean on = androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
                        .getBoolean(PREF_DEBUG_DUMP, false);
                dumpTag = on ? String.valueOf(System.currentTimeMillis()) : null;
            }
            String tag = dumpTag;
            if (tag == null) return;
            java.io.File dir = new java.io.File(android.os.Environment.getExternalStorageDirectory(), "DCIM/PhotonDebug");
            dir.mkdirs();
            android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888);
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(dir, "night_" + tag + "_" + stage + ".png"))) {
                bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o);
            }
            bm.recycle();
        } catch (Throwable t) {
            dumpTag = null;
        }
    }

    static final int SPECKLE_BG_R = 15, SPECKLE_BLOB_R = 2, SPECKLE_DARK = 32;

    /**
     * Multi-pixel bright blobs (amplified raw spikes grown by demosaic) on flat dark ground: a 5x5 mean that
     * exceeds the 31x31 background by a noise-scaled margin, in a window with low variance (no wires/edges),
     * is pulled back to the background. Textured or bright surroundings are never touched.
     */
    static int suppressDarkSpeckles(int[] px, int[] y, int w, int h, double sigma) {
        if (w < 64 || h < 64) return 0;
        long[] sum = new long[(w + 1) * (h + 1)], sq = new long[(w + 1) * (h + 1)];
        for (int r = 0; r < h; r++) {
            long rs = 0, rq = 0;
            for (int x = 0; x < w; x++) {
                int v = y[r * w + x];
                rs += v; rq += (long) v * v;
                sum[(r + 1) * (w + 1) + x + 1] = sum[r * (w + 1) + x + 1] + rs;
                sq[(r + 1) * (w + 1) + x + 1] = sq[r * (w + 1) + x + 1] + rq;
            }
        }
        final double blobThr = Math.max(8, 2.5 * sigma), pixThr = Math.max(6, 1.5 * sigma);
        int[] out = px.clone();
        int[] counts = new int[h];
        IntStream.range(SPECKLE_BG_R, h - SPECKLE_BG_R).parallel().forEach(r -> {
            int c = 0;
            for (int x = SPECKLE_BG_R; x < w - SPECKLE_BG_R; x++) {
                int i = r * w + x, v = y[i];
                if (v > SPECKLE_DARK + 40) continue;
                double m5 = box(sum, w, x, r, SPECKLE_BLOB_R);
                double bg = box(sum, w, x, r, SPECKLE_BG_R);
                if (bg > SPECKLE_DARK || m5 - bg <= blobThr || v - bg <= pixThr) continue;
                double var = box(sq, w, x, r, SPECKLE_BG_R) - bg * bg;
                if (var > 9 * sigma * sigma + 25) continue;
                int d = (int) Math.round(v - bg), p = px[i];
                out[i] = 0xFF000000 | (cl(((p >> 16) & 255) - d) << 16) | (cl(((p >> 8) & 255) - d) << 8) | cl((p & 255) - d);
                c++;
            }
            counts[r] = c;
        });
        System.arraycopy(out, 0, px, 0, px.length);
        int total = 0;
        for (int c : counts) total += c;
        return total;
    }

    private static double box(long[] t, int w, int x, int r, int rad) {
        int x0 = x - rad, x1 = x + rad + 1, y0 = r - rad, y1 = r + rad + 1, W = w + 1;
        long a = t[y1 * W + x1] - t[y0 * W + x1] - t[y1 * W + x0] + t[y0 * W + x0];
        return a / (double) ((2 * rad + 1) * (2 * rad + 1));
    }
    static final int STRICT_LOCAL_LUMA = 45;
    static final int BAND_DARK = 90;
    static final int BAND_MAX = 12;
    static final double BAND_MAX_MEAN_LUMA = 60;
    static final float BAND_MAX_GAIN = 0.2f;
    static final int BAND_RADIUS = 16;

    /**
     * Vertical column banding (per-column readout offset): per column and channel, the
     * median of dark pixels minus a +-16 column moving average of those medians is the
     * offset; it is subtracted from dark pixels only. Returns the RMS offset removed.
     */
    static final int DITHER_MAX_LEVEL = 48;

    /** Triangular +-1 LSB dither (same step on all channels) in dark pixels so the 8-bit encode does not posterize shadows. */
    static void shadowDither(int[] px, int seed) {
        int r = seed | 1;
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int rr = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
            if (Math.max(rr, Math.max(g, b)) >= DITHER_MAX_LEVEL) continue;
            r ^= r << 13; r ^= r >>> 17; r ^= r << 5;
            int d = (r & 1) + ((r >> 1) & 1) - 1;
            if (d == 0) continue;
            px[i] = (p & 0xFF000000) | (clamp8(rr + d) << 16) | (clamp8(g + d) << 8) | clamp8(b + d);
        }
    }

    private static int clamp8(int v) { return v < 0 ? 0 : Math.min(v, 255); }

    static double removeColumnBanding(int[] px, int w, int h) {
        return removeColumnBanding(px, w, h, null);
    }

    static double removeColumnBanding(int[] px, int w, int h, NightFloatTone tone) {
        if (tone != null) return removeColumnBandingDarkRows(px, w, h, tone);
        if (w < 2 * BAND_RADIUS + 1 || h < 64) return 0;
        // Scene content, not readout offset, dominates the dark-pixel column medians in a well-lit frame;
        // correcting them paints segmented vertical lines on edges and flat surfaces.
        if (meanLuma(px) > BAND_MAX_MEAN_LUMA) return 0;
        float[][] med = new float[3][w];
        boolean[] ok = new boolean[w];
        int[] hist = new int[256];
        for (int x = 0; x < w; x++) {
            int n0 = 0;
            for (int c = 0; c < 3; c++) {
                java.util.Arrays.fill(hist, 0);
                int n = 0, sh = 16 - 8 * c;
                for (int yy = 0; yy < h; yy += 2) {
                    int v = (px[yy * w + x] >> sh) & 0xFF;
                    if (v < BAND_DARK) { hist[v]++; n++; }
                }
                if (c == 0) n0 = n;
                int acc = 0, half = n / 2, m = 0;
                while (m < 255 && acc + hist[m] <= half) acc += hist[m++];
                med[c][x] = m;
            }
            ok[x] = n0 >= h / 8;
        }
        float[][] off = new float[3][w];
        double sq = 0;
        long cnt = 0;
        for (int x = 0; x < w; x++) {
            if (!ok[x]) continue;
            for (int c = 0; c < 3; c++) {
                double sum = 0;
                int n = 0;
                for (int k = Math.max(0, x - BAND_RADIUS); k <= Math.min(w - 1, x + BAND_RADIUS); k++) {
                    if (ok[k]) { sum += med[c][k]; n++; }
                }
                float o = (float) (med[c][x] - sum / n);
                o = Math.max(-BAND_MAX, Math.min(BAND_MAX, o));
                off[c][x] = o;
                sq += o * o;
                cnt++;
            }
        }
        if (cnt == 0) return 0;
        for (int yy = 0; yy < h; yy++) {
            for (int x = 0; x < w; x++) {
                if (!ok[x]) continue;
                int p = px[yy * w + x], out = p & 0xFF000000;
                for (int c = 0; c < 3; c++) {
                    int sh = 16 - 8 * c, v = (p >> sh) & 0xFF;
                    if (v < BAND_DARK + BAND_MAX) v = cl(Math.round(v - off[c][x]));
                    out |= v << sh;
                }
                px[yy * w + x] = out;
            }
        }
        return Math.sqrt(sq / cnt);
    }

    /**
     * Experimental float path. The column pattern in dark Night frames is multiplicative (its amplitude
     * follows the signal level), so it is estimated as a per-column gain from mostly-dark rows only,
     * normalised by each row's mean. Scene content in lit rows cannot leak in and no luma gate is needed.
     */
    static double removeColumnBandingDarkRows(int[] px, int w, int h, NightFloatTone tone) {
        if (w < 2 * BAND_RADIUS + 1 || h < 64) return 0;
        double[][] acc = new double[3][w];
        int nr = 0;
        double[] rm = new double[3];
        for (int y = 0; y < h; y++) {
            int base = y * w, dark = 0;
            rm[0] = rm[1] = rm[2] = 0;
            for (int x = 0; x < w; x++) {
                int p = px[base + x], r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
                if (r < BAND_DARK && g < BAND_DARK && b < BAND_DARK) dark++;
                rm[0] += r; rm[1] += g; rm[2] += b;
            }
            if (dark * 10L <= w * 7L) continue;
            for (int c = 0; c < 3; c++) rm[c] /= w;
            if (rm[0] < 8 || rm[1] < 8 || rm[2] < 8) continue;
            nr++;
            for (int x = 0; x < w; x++) {
                int p = px[base + x];
                acc[0][x] += ((p >> 16) & 0xFF) / rm[0];
                acc[1][x] += ((p >> 8) & 0xFF) / rm[1];
                acc[2][x] += (p & 0xFF) / rm[2];
            }
        }
        if (nr < 32) return 0;
        float[][] gain = new float[3][w];
        double sq = 0;
        for (int c = 0; c < 3; c++) {
            double[] cum = new double[w + 1];
            for (int x = 0; x < w; x++) cum[x + 1] = cum[x] + acc[c][x] / nr;
            for (int x = 0; x < w; x++) {
                int lo = Math.max(0, x - BAND_RADIUS), hi = Math.min(w - 1, x + BAND_RADIUS);
                double ma = (cum[hi + 1] - cum[lo]) / (hi - lo + 1);
                float e = (float) Math.max(-BAND_MAX_GAIN, Math.min(BAND_MAX_GAIN, acc[c][x] / nr / ma - 1));
                gain[c][x] = e;
                sq += e * e;
            }
        }
        tone.bandGain = gain;
        for (int i = 0; i < px.length; i++) {
            int x = i % w, p = px[i], out = p & 0xFF000000;
            for (int c = 0; c < 3; c++) {
                int sh = 16 - 8 * c;
                out |= cl(Math.round(bandGainApply((p >> sh) & 0xFF, gain[c][x]))) << sh;
            }
            px[i] = out;
        }
        return Math.sqrt(sq / (3.0 * w)) * 100;
    }

    /** Divides out the column gain below the dark range, tapering to no change above it. */
    static float bandGainApply(float v, float e) {
        if (v >= BAND_DARK + BAND_MAX) return v;
        float t = v <= BAND_DARK ? 1f : (BAND_DARK + BAND_MAX - v) / BAND_MAX;
        return v - t * (v - v / (1 + e));
    }

    static double meanLuma(int[] px) {
        double sum = 0;
        long n = 0;
        for (int i = 0; i < px.length; i += 7, n++) sum += luma(px[i]);
        return n == 0 ? 0 : sum / n;
    }

    private static int cl(int v) {
        return v < 0 ? 0 : Math.min(v, 255);
    }

    /** 5x5 (corner-less) bilateral on RGB, range weights from luma differences. */
    static void bilateral(int[] px, int w, int h, double sigmaR) {
        int[] y = lumaPlane(px, w, h);
        float[] rw = new float[256];
        for (int d = 0; d < 256; d++) rw[d] = (float) Math.exp(-0.5 * d * d / (sigmaR * sigmaR));
        final float[] sw = {1f, 0.8f, 0.45f};
        int[] out = px.clone();
        IntStream.range(2, h - 2).parallel().forEach(r -> {
            for (int x = 2; x < w - 2; x++) {
                int i = r * w + x, v = y[i];
                if (v > 200) continue;
                float wr = 0, wg = 0, wb = 0, ws = 0;
                for (int dy = -2; dy <= 2; dy++) {
                    int ady = Math.abs(dy);
                    for (int dx = -2; dx <= 2; dx++) {
                        int adx = Math.abs(dx);
                        if (adx + ady > 3) continue;
                        int j = i + dy * w + dx;
                        float wt = sw[Math.max(adx, ady)] * rw[Math.abs(y[j] - v)];
                        int p = px[j];
                        wr += wt * ((p >> 16) & 255);
                        wg += wt * ((p >> 8) & 255);
                        wb += wt * (p & 255);
                        ws += wt;
                    }
                }
                out[i] = 0xFF000000 | ((int) (wr / ws + 0.5f) << 16) | ((int) (wg / ws + 0.5f) << 8)
                        | (int) (wb / ws + 0.5f);
            }
        });
        System.arraycopy(out, 0, px, 0, px.length);
    }
}
