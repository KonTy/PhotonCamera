package com.particlesdevs.photoncamera.processing.parameters;

import java.util.Arrays;

/** Hand-held Night sharpness rules: short per-frame exposures, more frames, blurred-frame rejection. */
public final class NightHandheldPolicy {
    public static final int MAX_FRAMES = 30;
    /** Hard burst limit for the opt-in MAX preset; the GPU merge consumes one frame at a time. */
    public static final int STREAM_MAX_FRAMES = 64;
    /** Frame-count guard shared by capture, metadata and processing. */
    public static final int HARD_FRAME_LIMIT = STREAM_MAX_FRAMES;
    private static final long FRAME_BYTES_12MP = 4080L * 3064L * 2L;
    public static final float NIGHT_GAIN_MAX = 24f;
    /** Linear-stage noise-model variance multiplier for the steered ESD3D2 denoise in Night. */
    public static final float NIGHT_DENOISE_VARIANCE_BOOST = 2f;
    public static volatile String lastNoiseProbe = "";
    /** Frames that actually reached the merge in the last Night shot (1 when unknown). */
    public static volatile int lastMergedFrames = 1;
    /** Linear mean luminance the Night exposure gain aims for (about 100/255 once encoded and tone-mapped). */
    public static final float NIGHT_TARGET_LINEAR = 0.07f;
    public static volatile float lastFloatLiftGamma = 1f;
    public static volatile String lastStageMeans = "n/a";
    public static volatile double lastPredictedMean = 0;
    public static final int MEASURE_BINS = 256;
    public static final double MEASURE_TARGET_LUMA = 70;
    public static volatile String lastGainCapReason = "n/a";

    /**
     * Display-gain ceiling for a stacked Night shot. Averaging N frames cuts noise by sqrt(N), so the
     * noise-limited gain may grow by the same factor; the hard max is raised to NIGHT_GAIN_MAX.
     */
    public static float stackedGainCeiling(float noiseLimitedGain, float gainMax, int frames) {
        if (frames <= 1) return Math.min(noiseLimitedGain, gainMax);
        float limit = Math.max(1f, noiseLimitedGain) * (float) Math.sqrt(frames);
        return Math.min(limit, Math.max(gainMax, NIGHT_GAIN_MAX));
    }
    /** Float-domain toe + gamma lift: values near black stay put, midtones get the full lift. */
    public static float nightLift(float o, float gamma) {
        float t = Math.min(1.0f, Math.max(0.0f, (o - 0.0003f) / 0.015f));
        t = t * t * (3 - 2 * t);
        return o + ((float) Math.pow(o, gamma) - o) * t;
    }

    public static final double BLACK_PERCENTILE = 0.03, WHITE_PERCENTILE = 0.995, WHITE_TARGET = 228.0 / 255.0;
    public static final float MAX_FLOAT_BLACK = 0.25f, MAX_FLOAT_STRETCH = 2.0f;

    /** Encoded value (0-1) at the given cumulative fraction of one channel histogram. */
    public static float percentile(int[] h, double frac) {
        long n = 0;
        for (int v : h) n += v;
        if (n == 0) return 0;
        long target = (long) Math.ceil(n * frac), acc = 0;
        for (int i = 0; i < h.length; i++) {
            acc += h[i];
            if (acc >= target) return i / (h.length - 1.0f);
        }
        return 1f;
    }

    /** Per-channel black point (encoded) from the dark tail, bounded. */
    public static float[] floatBlack(int[][] hist) {
        float[] b = new float[3];
        for (int c = 0; c < 3; c++) b[c] = Math.min(MAX_FLOAT_BLACK, percentile(hist[c], BLACK_PERCENTILE));
        return b;
    }

    /** Black-subtracted, renormalised hist copy so gamma/white solving sees the post-black image. */
    public static int[][] subtractBlack(int[][] hist, float[] black) {
        int[][] out = new int[3][hist[0].length];
        for (int c = 0; c < 3; c++) {
            int bins = hist[c].length;
            for (int i = 0; i < bins; i++) {
                float x = Math.max(0f, (i / (bins - 1.0f) - black[c]) / (1f - black[c]));
                out[c][Math.round(x * (bins - 1))] += hist[c][i];
            }
        }
        return out;
    }

    /** White stretch applied after the lift so the 99.5th percentile lands at WHITE_TARGET. */
    public static float floatStretch(int[][] blackSubtracted, float gamma) {
        float p = 0;
        for (int c = 0; c < 3; c++) {
            p = Math.max(p, liftEncoded(percentile(blackSubtracted[c], WHITE_PERCENTILE), gamma));
        }
        if (p <= 0.05f) return 1f;
        return (float) Math.min(MAX_FLOAT_STRETCH, Math.max(1.0, WHITE_TARGET / p));
    }

    /** Mean luma (0-255) of per-channel encoded-value histograms after the float lift at the given gamma. */
    public static double measuredLuma(int[][] hist, float gamma) {
        return measuredLuma(hist, gamma, 1f);
    }

    public static double measuredLuma(int[][] hist, float gamma, float stretch) {
        double[] w = {0.2126, 0.7152, 0.0722};
        double m = 0;
        for (int c = 0; c < 3; c++) {
            long n = 0;
            double sum = 0;
            int bins = hist[c].length;
            for (int i = 0; i < bins; i++) {
                if (hist[c][i] == 0) continue;
                float x = i / (bins - 1.0f);
                n += hist[c][i];
                sum += hist[c][i] * (double) Math.min(1f, liftEncoded(x, gamma) * stretch);
            }
            if (n > 0) m += w[c] * sum / n;
        }
        return m * 255.0;
    }

    /** Lift of an already display-encoded value; mirrors nightlift.glsl. */
    public static float liftEncoded(float x, float gamma) {
        float t = Math.min(1.0f, Math.max(0.0f, (x - 0.03f) / 0.22f));
        t = t * t * (3 - 2 * t);
        return Math.min(1f, x + ((float) Math.pow(x, gamma) - x) * t);
    }

    public static final float MIN_FLOAT_GAMMA = 0.5f;

    /** Gamma (floored) such that the mean after lift and white stretch hits MEASURE_TARGET_LUMA; 1 when already bright enough. */
    public static float measuredGamma(int[][] hist) {
        if (measuredLuma(hist, 1.0f, floatStretch(hist, 1.0f)) >= MEASURE_TARGET_LUMA) return 1.0f;
        double lo = MIN_FLOAT_GAMMA, hi = 1.0;
        for (int it = 0; it < 16; it++) {
            double mid = (lo + hi) / 2;
            if (measuredLuma(hist, (float) mid, floatStretch(hist, (float) mid)) > MEASURE_TARGET_LUMA) lo = mid; else hi = mid;
        }
        return (float) hi;
    }

    /** Gamma that brings the expected encoded mean luma to ~95/255; 1 when already bright enough. */
    public static float nightGamma(double[] outs, long[] weights, long count) {
        if (count <= 0) return 1.0f;
        double target = 95.0 / 255.0;
        double lo = 0.30, hi = 1.0;
        if (meanEncoded(outs, weights, count, 1.0f) >= target) return 1.0f;
        for (int it = 0; it < 16; it++) {
            double mid = (lo + hi) / 2;
            if (meanEncoded(outs, weights, count, (float) mid) > target) lo = mid; else hi = mid;
        }
        return (float) hi;
    }

    public static double predictedMean(double[] outs, long[] weights, long count, float gamma) {
        return count <= 0 ? 0 : meanEncoded(outs, weights, count, gamma);
    }

    private static double meanEncoded(double[] outs, long[] weights, long count, float gamma) {
        double m = 0;
        for (int i = 0; i < outs.length; i++) {
            if (weights[i] == 0) continue;
            m += weights[i] * Math.pow(nightLift((float) outs[i], gamma), 1.0 / 2.2);
        }
        return m / count;
    }


    public static final String PREF_KEY = "pref_night_preset_key";
    public static final long CAP_START_NS = Preset.HANDHELD.capStartNs;
    public static final long CAP_END_NS = Preset.HANDHELD.capEndNs;
    public static final int MIN_HANDHELD_FRAMES = Preset.HANDHELD.frames;
    public static final int MIN_FRAMES_FOR_REJECTION = 6;
    private static final float REJECT_FACTOR = 1.25f;

    /** Quick Night configs: shorter per-frame shutter means more stacked frames. */
    public enum Preset {
        HANDHELD(1_000_000_000L / 40, 1_000_000_000L / 25, 24),
        STEADY(1_000_000_000L / 20, 1_000_000_000L / 12, 16),
        BRIGHT(1_000_000_000L / 15, 1_000_000_000L / 8, 12),
        MAX(1_000_000_000L / 15, 1_000_000_000L / 8, 24);

        public final long capStartNs, capEndNs;
        public final int frames;

        Preset(long capStartNs, long capEndNs, int frames) {
            this.capStartNs = capStartNs;
            this.capEndNs = capEndNs;
            this.frames = frames;
        }

        public static Preset parse(String value) {
            if (value != null) {
                for (Preset p : values()) if (p.name().equalsIgnoreCase(value)) return p;
            }
            return HANDHELD;
        }
    }

    private NightHandheldPolicy() {
    }

    public static final double STEADY_DPS = 1.2, SHAKY_DPS = 3.5;
    public static final long STEADY_CEILING_NS = 1_000_000_000L / 3;
    public static final double ISO_TARGET = 1600, ISO_SOFT_MAX = 3200, TRIPOD_ISO_TARGET = 800;
    public static final long TRIPOD_CEILING_NS = 1_000_000_000L;
    public static final int MIN_STEADY_FRAMES = 12;
    public static final long DARK_CEILING_NS = 1_000_000_000L / 2;
    public static final int DARK_ISO = 3200;
    public static volatile long lastHandheldExposureNs = 0;
    public static volatile String lastExposureReason = "n/a";
    private static volatile double gyroSq = -1;
    public static final String PREF_TUNING = "pref_night_tuning";
    public static volatile long lastHandheldIso = 0;
    public static volatile String lastTargetIntegration = "n/a";
    public static final double TARGET_INTEGRATION_MS = 4000, ISO_MORE_LIGHT = 2000;
    public static final int EXPERIMENTAL_MAX_FRAMES = 24;

    /** "Night tuning" setting: false = baseline (27484 behaviour), true = experimental (default). */
    public static boolean experimental() {
        try {
            android.content.Context c =
                    com.particlesdevs.photoncamera.app.PhotonCamera.getSettingsManagerStatic().getContext();
            return !"baseline".equals(androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
                    .getString(PREF_TUNING, "experimental"));
        } catch (Throwable t) {
            return false;
        }
    }

    /** Frames needed to reach the target integration at this exposure, clamped to [base, maxFrames]. */
    public static int framesForIntegration(int base, long exposureNs, double targetMs, int maxFrames) {
        if (exposureNs <= 0) return base;
        int n = (int) Math.ceil(targetMs * 1e6 / exposureNs);
        return Math.max(base, Math.min(maxFrames, n));
    }

    /** Lowest RMS of 250 ms sub-windows over the 1.5 s ending {@code endNs}; 99 when none is valid. */
    public static double minSubWindowRms(long endNs) {
        double best = 99;
        for (int i = 0; i < 6; i++) {
            double r = gyroWindow(endNs - i * 250_000_000L, 250_000_000L)[0];
            if (r < best) best = r;
        }
        return best;
    }

    public static final double STEADY_KEEP_DPS = 1.0;

    /** Steady-hands floor on kept frames: about 10 of 12. */
    public static int steadyKeepFloor(int n) {
        return Math.min(n, (int) Math.ceil(n * 10.0 / 12.0));
    }

    public static final String PREF_STILL_STAB_OFF = "pref_night_still_stab_off";
    public static volatile double captureGyroRms = 99;

    /** Debug: request video stabilization off for Night stills so OIS (if any) can be judged alone. */
    public static boolean stillStabilizationOff() {
        try {
            android.content.Context c =
                    com.particlesdevs.photoncamera.app.PhotonCamera.getSettingsManagerStatic().getContext();
            return androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
                    .getBoolean(PREF_STILL_STAB_OFF, true);
        } catch (Throwable t) {
            return false;
        }
    }

    private static final int RING = 4096;
    private static final long[] ringT = new long[RING];
    private static final float[] ringX = new float[RING], ringY = new float[RING], ringZ = new float[RING];
    private static int ringN = 0;
    public static final long WINDOW_END_LAG_NS = 300_000_000L, WINDOW_LEN_NS = 500_000_000L;
    public static volatile String lastGyroWindow = "n/a";

    /** Gyro sample in rad/s with its sensor timestamp (ns). */
    public static synchronized void observeGyro(long tsNs, float x, float y, float z) {
        int k = ringN++ % RING;
        ringT[k] = tsNs; ringX[k] = x; ringY[k] = y; ringZ[k] = z;
    }

    /** Test hook. */
    static synchronized void resetGyro() { ringN = 0; }

    /**
     * Bias-removed RMS angular speed (deg/s) over [endNs-lenNs, endNs]; {rms, biasDps, rawRms, samples}.
     * rms is 99 when the window holds fewer than 5 samples.
     */
    public static synchronized double[] gyroWindow(long endNs, long lenNs) {
        int n = Math.min(ringN, RING);
        double sx = 0, sy = 0, sz = 0, sq = 0;
        int c = 0;
        for (int i = 0; i < n; i++) {
            if (ringT[i] < endNs - lenNs || ringT[i] > endNs) continue;
            sx += ringX[i]; sy += ringY[i]; sz += ringZ[i];
            sq += (double) ringX[i] * ringX[i] + (double) ringY[i] * ringY[i] + (double) ringZ[i] * ringZ[i];
            c++;
        }
        if (c < 5) return new double[]{99, 0, 99, c};
        double mx = sx / c, my = sy / c, mz = sz / c;
        double raw = sq / c, bias = mx * mx + my * my + mz * mz;
        double k = 180 / Math.PI;
        return new double[]{Math.sqrt(Math.max(0, raw - bias)) * k, Math.sqrt(bias) * k, Math.sqrt(raw) * k, c};
    }

    /** Viewfinder gyro RMS ending before the shutter tap, in deg/s; logs window, bias and raw RMS. */
    public static double gyroRmsDps() {
        long now = android.os.SystemClock.elapsedRealtimeNanos();
        double[] w = gyroWindow(now - WINDOW_END_LAG_NS, WINDOW_LEN_NS);
        lastGyroWindow = String.format(java.util.Locale.US, "windowMs=%d-%d bias=%.2f raw=%.2f n=%d",
                (WINDOW_END_LAG_NS + WINDOW_LEN_NS) / 1_000_000, WINDOW_END_LAG_NS / 1_000_000, w[1], w[2], (int) w[3]);
        if (!experimental()) return w[0];
        double m = minSubWindowRms(now - WINDOW_END_LAG_NS);
        lastGyroWindow += String.format(java.util.Locale.US, " oldRms=%.2f subMinRms=%.2f", w[0], m);
        return Math.min(w[0], m);
    }

    /** Bias-removed gyro RMS over one frame's exposure window ending at its sensor timestamp. */
    public static double frameGyroRmsDps(long frameTsNs, long exposureNs) {
        long len = Math.max(exposureNs, 1_000_000L);
        return gyroWindow(frameTsNs + len, len)[0];
    }

    /** Tripod: keep ISO at the target by lengthening frames up to the ceiling. */
    public static long tripodExposureNs(long exposureNs, double isoNorm, double isoTargetNorm, long ceilingNs) {
        if (isoNorm <= isoTargetNorm) return exposureNs;
        long need = (long) (exposureNs * isoNorm / isoTargetNorm);
        return Math.max(exposureNs, Math.min(ceilingNs, need));
    }

    /**
     * The viewfinder is at its gain and shutter limits, so the scene is darker than the metering
     * can express and matching the viewfinder would collect far too little light.
     */
    public static boolean mayBrighten(double compensationStops, int manualEvSteps) {
        return compensationStops >= 0 && manualEvSteps >= 0;
    }

    public static boolean darkerThanMetering(long previewExposureNs, int previewIso, int analogIso) {
        return analogIso > 0 && previewIso >= analogIso * 0.8 && previewExposureNs >= 1_000_000_000L / 20;
    }

    /** Longest per-frame exposure the measured hand shake allows; OIS is not assumed. */
    public static long gyroCeilingNs(long presetEndNs, double rmsDps) {
        if (rmsDps >= SHAKY_DPS) return presetEndNs;
        if (rmsDps <= STEADY_DPS) return Math.max(presetEndNs, STEADY_CEILING_NS);
        double t = (rmsDps - STEADY_DPS) / (SHAKY_DPS - STEADY_DPS);
        return Math.max(presetEndNs, (long) (STEADY_CEILING_NS + t * (presetEndNs - STEADY_CEILING_NS)));
    }

    /** Lengthens the per-frame cap just enough to keep ISO at the target, within the gyro ceiling. */
    public static long handheldCapEndNs(long presetEndNs, double rmsDps, double energy, double isoTargetNorm) {
        long need = (long) (energy / Math.max(1, isoTargetNorm));
        return Math.max(presetEndNs, Math.min(gyroCeilingNs(presetEndNs, rmsDps), need));
    }

    /** Fewer, longer frames keep the total light the same; never below MIN_STEADY_FRAMES. */
    public static int framesForExposure(int base, long presetEndNs, long exposureNs) {
        if (exposureNs <= presetEndNs || presetEndNs <= 0) return base;
        int n = (int) Math.ceil((double) base * presetEndNs / exposureNs);
        return Math.max(Math.min(base, MIN_STEADY_FRAMES), Math.min(base, n));
    }

    public static String label(Preset p) {
        switch (p) {
            case STEADY: return "Steady 1/12 s x16";
            case BRIGHT: return "Bright 1/8 s x12";
            case MAX: return "Max 1/8 s x24";
            default: return "Handheld 1/25 s x24";
        }
    }

    /** Route name for logs: still phone with the long stack on runs as TRIPOD. */
    public static String routeName(boolean tripod) {
        return tripod && longStack() ? "TRIPOD" : preset().name();
    }

    /** Chip text that shows what the next shot will really use. */
    public static String chipLabel(Preset p, boolean tripod, boolean longStack, int frames) {
        if (tripod && longStack) return "Tripod up to 1 s x" + frames;
        return label(p);
    }

    public static Preset next(Preset p) {
        Preset[] all = Preset.values();
        return all[(p.ordinal() + 1) % all.length];
    }

    public static void savePreset(Preset p) {
        try {
            android.content.Context c =
                    com.particlesdevs.photoncamera.app.PhotonCamera.getSettingsManagerStatic().getContext();
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
                    .edit().putString(PREF_KEY, p.name()).apply();
        } catch (Throwable ignored) {
        }
    }

    public static final String PREF_LINEAR_DENOISE = "pref_night_linear_denoise";

    public static boolean linearDenoise() {
        try {
            android.content.Context c =
                    com.particlesdevs.photoncamera.app.PhotonCamera.getSettingsManagerStatic().getContext();
            return androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
                    .getBoolean(PREF_LINEAR_DENOISE, true);
        } catch (Throwable t) {
            return false;
        }
    }

    public static final String PREF_LONG_STACK = "pref_night_long_stack";
    /** Long-stack tripod Night: frames of up to this length. */
    public static final long LONG_STACK_FRAME_NS = 1_000_000_000L;
    public static final int LONG_STACK_FRAMES = 20;
    /** Last long-stack decision for the NightStream log. */
    public static volatile String lastStillness = "off";

    public static boolean longStack() {
        try {
            android.content.Context c =
                    com.particlesdevs.photoncamera.app.PhotonCamera.getSettingsManagerStatic().getContext();
            return androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
                    .getBoolean(PREF_LONG_STACK, true);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Frame count for the still-phone long stack: fixed light budget, reduced if memory cannot hold it. */
    public static int longStackFrames(long budgetBytes) {
        return (int) Math.max(MIN_FRAMES_FOR_REJECTION,
                Math.min(LONG_STACK_FRAMES, budgetBytes / FRAME_BYTES_12MP));
    }

    /** Long-stack exposure ceiling: the longest frame the HAL allows, capped at one second. */
    public static long longStackExposureNs(long halMaxNs) {
        return Math.max(1L, Math.min(halMaxNs, LONG_STACK_FRAME_NS));
    }

    public static Preset preset() {
        try {
            android.content.Context c =
                    com.particlesdevs.photoncamera.app.PhotonCamera.getSettingsManagerStatic().getContext();
            return Preset.parse(androidx.preference.PreferenceManager
                    .getDefaultSharedPreferences(c).getString(PREF_KEY, null));
        } catch (Throwable t) {
            return Preset.HANDHELD;
        }
    }

    /** Shorter exposures need more frames to collect the same light. */
    public static int frames(int computed, int configured, boolean tripod) {
        if (tripod && longStack()) {
            int n = longStackFrames(memoryBudgetBytes());
            if (com.particlesdevs.photoncamera.settings.PreferenceKeys.isAstrophotographyEnabled()) {
                n = AstroExposurePolicy.stillFrames(IsoExpoSelector.GenerateExpoPair(-1,
                        com.particlesdevs.photoncamera.app.PhotonCamera.getCaptureController()).exposure, n);
            }
            lastStillness = "still frames=" + n;
            return n;
        }
        if (longStack()) lastStillness = "moving->handheld";
        if (tripod) return computed;
        Preset p = preset();
        int base = p == Preset.MAX ? streamFrames(memoryBudgetBytes())
                : Math.min(MAX_FRAMES, Math.max(Math.max(computed, configured), p.frames));
        int n = framesForExposure(base, p.capEndNs, lastHandheldExposureNs);
        lastTargetIntegration = "n/a";
        if (experimental() && lastHandheldIso > ISO_MORE_LIGHT && lastHandheldExposureNs > 0) {
            int more = framesForIntegration(n, lastHandheldExposureNs, TARGET_INTEGRATION_MS,
                    Math.min(EXPERIMENTAL_MAX_FRAMES, Math.max(n, streamFrames(memoryBudgetBytes()))));
            lastTargetIntegration = "targetIntegrationMs=" + (int) TARGET_INTEGRATION_MS + " frames " + n + "->" + more;
            com.particlesdevs.photoncamera.util.Log.d("NightHandheldPolicy", lastTargetIntegration);
            n = more;
        }
        return n;
    }

    /** MAX-preset frame count: the preset's 60, reduced when the memory budget cannot hold them. */
    public static int streamFrames(long budgetBytes) {
        long fit = budgetBytes / FRAME_BYTES_12MP;
        return (int) Math.max(MIN_HANDHELD_FRAMES, Math.min(Preset.MAX.frames, fit));
    }

    /** Half of the currently available RAM; unknown (tests) allows the full preset. */
    public static long memoryBudgetBytes() {
        try {
            android.content.Context c =
                    com.particlesdevs.photoncamera.app.PhotonCamera.getSettingsManagerStatic().getContext();
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            ((android.app.ActivityManager) c.getSystemService(android.content.Context.ACTIVITY_SERVICE))
                    .getMemoryInfo(mi);
            return mi.availMem / 2;
        } catch (Throwable t) {
            return Long.MAX_VALUE;
        }
    }

    /** Per-pixel contributor-evidence bit masks; indices past 31 share the top bit. */
    public static int committedMask(int admitted) {
        int shift = admitted - 1;
        return shift >= 32 ? -1 : (1 << shift) - 1;
    }

    public static int requiredMask(int admitted) {
        return committedMask(admitted) | candidateMask(admitted);
    }

    public static int candidateMask(int admitted) {
        return 1 << Math.min(admitted - 1, 31);
    }

    /** Total light collected, in milliseconds of integration. */
    public static double integrationMs(long[] exposuresNs) {
        double s = 0;
        for (long e : exposuresNs) s += e;
        return s / 1e6;
    }

    /** Mean luma (0..255) of ARGB pixels. */
    public static double meanLuma(int[] argb, int count) {
        if (count <= 0) return 0;
        double s = 0;
        for (int i = 0; i < count; i++) {
            int p = argb[i];
            s += 0.299 * ((p >> 16) & 255) + 0.587 * ((p >> 8) & 255) + 0.114 * (p & 255);
        }
        return s / count;
    }

    /**
     * @param shakiness per-frame gyro shakiness (any order)
     * @return how many of the sharpest frames to keep; at least half of them
     */
    public static int keepCount(float[] shakiness) {
        int n = shakiness.length;
        if (n < MIN_FRAMES_FOR_REJECTION) return n;
        float[] s = shakiness.clone();
        Arrays.sort(s);
        float median = s[n / 2];
        int keep = 0;
        for (float v : s) if (v <= median * REJECT_FACTOR) keep++;
        return Math.max(keep, (n + 1) / 2);
    }
}
