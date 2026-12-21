package com.particlesdevs.photoncamera.processing.encoder;

import android.os.Build;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Immutable, build-validated policy. Only the current model's table is constructed. */
public record VideoProfile(List<String> sizes, List<String> labSizes, String wideFallback,
                           List<Integer> rates, int regularMax, List<String> colors,
                           List<String> codecs, List<Integer> bitrates, int highSpeedMbps,
                           int apvMax, List<Integer> hevcRates, List<Integer> apvRates,
                           int minMbps, int maxMbps, int defaultFps, Map<String,Integer> frameLimits,
                           boolean allowUnlistedEightK, boolean brokenHighSpeed, String firmware,
                           List<Rule> rules, int steadyMax, List<Probe> probes,
                           List<Integer> labRates, List<Integer> labBitrates) {
    private record Active(String model, VideoProfile profile) {}
    private static volatile Active active;

    public static VideoProfile current() {
        String model = Build.MODEL;
        Active selected = active;
        if (selected == null || !java.util.Objects.equals(model, selected.model)) {
            active = selected = new Active(model, GeneratedVideoProfiles.forModel(model));
        }
        return selected.profile;
    }

    public enum Evidence { UNKNOWN, SUPPORTED, FAILED }

    public record Probe(String id, String label, String size, int fps, String codec, boolean hdr) {
        public boolean highSpeed() { return "highSpeed".equals(size); }
    }

    record Rule(boolean failed, List<String> cameras, List<String> sizes, List<Integer> rates,
                String codec, List<String> colors, boolean recordOnly, List<Integer> bitrates) {}

    /** A wildcard bitrate never overrides a measured failure. No Cartesian product at runtime. */
    public Evidence evidence(String fingerprint, String camera, String size, int fps, String codec,
                             String color, boolean recordOnly, int bitrate) {
        if (firmware == null || !firmware.equals(fingerprint) || camera == null || size == null
                || color == null) return Evidence.UNKNOWN;
        Evidence result = Evidence.UNKNOWN;
        for (int i = 0; i < rules.size(); i++) {
            Rule r = rules.get(i);
            if (r.recordOnly != recordOnly || !r.codec.equals(codec) || !r.sizes.contains(size)
                    || !r.rates.contains(fps) || !r.cameras.contains(camera) || !r.colors.contains(color)
                    || (!r.bitrates.isEmpty() && !r.bitrates.contains(bitrate))) continue;
            if (r.failed) return Evidence.FAILED;
            result = Evidence.SUPPORTED;
        }
        return result;
    }

    public int framingFps(String size, int requested) {
        Integer limit = size == null ? null : frameLimits.get(size);
        return limit == null ? requested : Math.min(limit, requested);
    }

    /** Camera2 reports nanoseconds rounded to an integer; allow a one-nanosecond ceiling. */
    public int framingRate(String size, int requested, long period) {
        int max = Math.min(regularMax, framingFps(size, requested));
        for (int rate : rates) {
            if (rate <= max && period <= (1_000_000_000L + rate - 1) / rate) return rate;
        }
        return 0;
    }

    public int eightKRate(int requested, boolean apv) {
        List<Integer> rates = apv ? apvRates : hevcRates;
        int best = Collections.min(rates);
        for (int rate : rates) if (rate <= requested && rate > best) best = rate;
        return best;
    }
}
