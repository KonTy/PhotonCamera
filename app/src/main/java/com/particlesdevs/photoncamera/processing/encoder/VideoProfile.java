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
                           boolean tryUnlisted, boolean brokenHighSpeed, String firmware,
                           List<Rule> rules, int steadyMax, List<Probe> probes,
                           List<Integer> labRates, List<Integer> labBitrates,
                           List<SlowMotion> slowMotion, List<StillRule> stills,
                           List<String> stockCrashCameras, String stockCrashFallback) {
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

    /** Profile measured on this exact firmware, whatever the model name; null when there is none. */
    public static VideoProfile forFirmware(String fingerprint) {
        return GeneratedVideoProfiles.forFirmware(fingerprint);
    }

    /** Slow-motion sizes tried at one rate, best first. */
    public record SlowMotion(int fps, List<String> sizes) {}

    /** A maximum-resolution still that must not be requested, or is binned from the full RAW frame. */
    public record StillRule(List<String> cameras, List<String> sizes, boolean blocked, String property,
                            boolean whenSet, String replacement, int cell) {}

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

    /** Exact fixed-rate overrides do not qualify a different lens, transfer or bitrate. */
    public boolean measured(String fingerprint, String camera, String size, int fps, String codec,
                            String color, boolean recordOnly, int mbps) {
        if (mbps <= 0 || mbps > Integer.MAX_VALUE / 1_000_000) return false;
        return evidence(fingerprint, camera, size, fps, codec, color, recordOnly, mbps * 1_000_000)
                == Evidence.SUPPORTED;
    }

    /** Highest configured 8K rate that does not exceed the requested one, else the lowest. */
    int eightKRate(int fps, boolean apv) {
        List<Integer> rates = apv ? apvRates : hevcRates;
        int best = Collections.min(rates);
        for (int rate : rates) if (rate <= fps && rate > best) best = rate;
        return best;
    }

    /** Prefer a working preview, otherwise offer the measured recorder-only alternative. */
    public VideoTrial measuredRoute(String fingerprint, String camera, String size, int fps,
                                    String codec, String color, int preferredMbps) {
        if (firmware == null || !firmware.equals(fingerprint)) return null;
        for (int pass = 0; pass < 2; pass++) {
            boolean recordOnly = pass == 1;
            if (recordOnly && !"hdr10".equals(color) && !"hlg10".equals(color)) break;
            for (int i = -1; i < bitrates.size(); i++) {
                int mbps = i < 0 ? preferredMbps : bitrates.get(i);
                if (i < 0 && !bitrates.contains(mbps)) continue;
                // Legacy wildcard rules keep older menus operable, but do not provide
                // evidence of an exact bitrate for a newly proposed recording route.
                for (Rule r : rules) {
                    if (r.failed || r.recordOnly != recordOnly || !r.codec.equals(codec) || r.bitrates.isEmpty()
                            || !r.rates.contains(fps) || !r.sizes.contains(size) || !r.colors.contains(color)
                            || camera == null || !r.cameras.contains(camera) || !r.bitrates.contains(mbps * 1_000_000)) continue;
                    if (measured(fingerprint, camera, size, fps, codec, color, recordOnly, mbps))
                        return new VideoTrial(size, fps, codec, color, mbps, recordOnly);
                }
            }
        }
        return null;
    }

    /** True when some rate or bitrate recorded with this lens, size, codec and color over this route. */
    boolean routeRecorded(String fingerprint, String camera, String size, String codec, String color,
                          boolean recordOnly) {
        if (firmware == null || !firmware.equals(fingerprint) || camera == null) return false;
        for (Rule r : rules) if (!r.failed && r.recordOnly == recordOnly && r.codec.equals(codec)
                && r.cameras.contains(camera) && r.sizes.contains(size) && r.colors.contains(color)) return true;
        return false;
    }
}
