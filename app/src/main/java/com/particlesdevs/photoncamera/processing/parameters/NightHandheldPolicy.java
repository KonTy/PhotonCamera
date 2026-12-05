package com.particlesdevs.photoncamera.processing.parameters;

import java.util.Arrays;

/** Hand-held Night sharpness rules: short per-frame exposures, more frames, blurred-frame rejection. */
public final class NightHandheldPolicy {
    public static final int MAX_FRAMES = 30;
    public static final float NIGHT_GAIN_MAX = 16f;
    /** Frames that actually reached the merge in the last Night shot (1 when unknown). */
    public static volatile int lastMergedFrames = 1;

    /**
     * Display-gain ceiling for a stacked Night shot. Averaging N frames cuts noise by sqrt(N), so the
     * noise-limited gain may grow by the same factor; the hard max is raised to NIGHT_GAIN_MAX.
     */
    public static float stackedGainCeiling(float noiseLimitedGain, float gainMax, int frames) {
        if (frames <= 1) return Math.min(noiseLimitedGain, gainMax);
        float limit = Math.max(1f, noiseLimitedGain) * (float) Math.sqrt(frames);
        return Math.min(limit, Math.max(gainMax, NIGHT_GAIN_MAX));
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
        BRIGHT(1_000_000_000L / 15, 1_000_000_000L / 8, 12);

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

    public static String label(Preset p) {
        switch (p) {
            case STEADY: return "Steady 1/12 s x16";
            case BRIGHT: return "Bright 1/8 s x12";
            default: return "Handheld 1/25 s x24";
        }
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
        if (tripod) return computed;
        return Math.min(MAX_FRAMES, Math.max(Math.max(computed, configured), preset().frames));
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
