package com.particlesdevs.photoncamera.processing.encoder;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure resolver for entering/leaving 8K: 8K is never disabled, the other video settings move to
 * the nearest combination {@link VideoCodecSupport#matchesEightKSettings} accepts, and the
 * previous values come back when the user leaves 8K.
 */
public final class EightKResolver {
    public static final int FPS_MODE_30 = 2;
    public static final int MIN_MBPS = 30, MAX_MBPS = 200;

    private EightKResolver() {}

    public static final class Settings {
        public final boolean hevc, hdr;
        public final int fpsMode, sessionType, mbps;

        public Settings(boolean hevc, boolean hdr, int fpsMode, int sessionType, int mbps) {
            this.hevc = hevc; this.hdr = hdr; this.fpsMode = fpsMode;
            this.sessionType = sessionType; this.mbps = mbps;
        }

        @Override public boolean equals(Object o) {
            if (!(o instanceof Settings)) return false;
            Settings s = (Settings) o;
            return hevc == s.hevc && hdr == s.hdr && fpsMode == s.fpsMode
                    && sessionType == s.sessionType && mbps == s.mbps;
        }

        @Override public int hashCode() { return ((((hevc ? 1 : 0) * 31 + (hdr ? 1 : 0)) * 31 + fpsMode) * 31 + sessionType) * 31 + mbps; }
    }

    public static final class Result {
        public final Settings settings;
        public final List<String> changes;
        Result(Settings s, List<String> c) { settings = s; changes = c; }
    }

    /** Clamps a saved fps mode to the measured 8K maximum of the codec (see {@link VideoCapabilityMatrix}). */
    public static int capFpsMode(String resolution, int fpsMode, boolean apv) {
        if (fpsMode > 0 && fpsMode < VideoModeSupport.modeCount()) {
            int requested = VideoModeSupport.fpsForMode(fpsMode);
            int capped = VideoCapabilityMatrix.framingFps(resolution, requested);
            if (requested != capped) return VideoModeSupport.modeForFps(capped);
        }
        if (fpsMode <= 0 || !VideoCodecSupport.isEightKOutput(resolution)) return fpsMode;
        int max = VideoCapabilityMatrix.maxFps(true, apv ? VideoCapabilityMatrix.Codec.APV : VideoCapabilityMatrix.Codec.HEVC);
        int fps = VideoModeSupport.fpsForMode(fpsMode);
        if (fps > max) return VideoModeSupport.modeForFps(max);
        return VideoCodecSupport.isEightKFpsMode(fpsMode) ? fpsMode : FPS_MODE_30;
    }

    public static Result toEightK(Settings in, String[] fpsLabels) { return toEightK(in, fpsLabels, false); }

    public static Result toEightK(Settings in, String[] fpsLabels, boolean apv) {
        List<String> ch = new ArrayList<>();
        boolean hevc = true;
        boolean hdr = false;
        int fpsMode = in.fpsMode > 0 && capFpsMode("7680x4320", in.fpsMode, apv) == in.fpsMode ? in.fpsMode : FPS_MODE_30;
        int session = 0;
        int mbps = Math.max(MIN_MBPS, Math.min(MAX_MBPS, in.mbps <= 0 ? MAX_MBPS : in.mbps));
        if (!in.hevc && !apv) ch.add("codec H.264\u2192HEVC");
        if (in.hdr) ch.add("HDR\u2192SDR");
        if (in.fpsMode != fpsMode && in.fpsMode > 0) ch.add("fps " + label(fpsLabels, in.fpsMode) + "\u219230");
        if (in.mbps != mbps && in.mbps > 0) ch.add("bitrate " + in.mbps + "\u2192" + mbps + " Mbit/s");
        return new Result(new Settings(hevc, hdr, fpsMode, session, mbps), ch);
    }

    /** Settings to restore on leaving 8K: the saved ones, unless the user changed that field while in 8K. */
    public static Settings restore(Settings saved, Settings current, Settings enteredWith) {
        return new Settings(
                current.hevc == enteredWith.hevc ? saved.hevc : current.hevc,
                current.hdr == enteredWith.hdr ? saved.hdr : current.hdr,
                current.fpsMode == enteredWith.fpsMode ? saved.fpsMode : current.fpsMode,
                current.sessionType == enteredWith.sessionType ? saved.sessionType : current.sessionType,
                current.mbps == enteredWith.mbps ? saved.mbps : current.mbps);
    }

    private static String label(String[] labels, int mode) {
        return labels != null && mode >= 0 && mode < labels.length ? labels[mode] : Integer.toString(mode);
    }
}
