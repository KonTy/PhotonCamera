package com.particlesdevs.photoncamera.processing.encoder;

import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Combo;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Dimension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The only place that decides what happens to a combination of size, frame rate, color, codec and
 * bitrate. Menus, dialogs, saved settings and the recorder all ask here; limits and measurements
 * come from {@link VideoProfile}. Missing advertisement is never a refusal by itself.
 */
public final class VideoRules {
    public enum Verdict {
        /** Recorded on this lens and firmware. */
        PROVEN,
        /** Advertised by the camera and the encoder. */
        LISTED,
        /** Not listed, but this phone is known to deliver modes it does not list. */
        TRY,
        /** Failed in an earlier test; still tried when the user confirms. */
        FAILED_BEFORE,
        /** Not listed, on a phone where that has not been explored. */
        UNLISTED,
        /** Impossible together; another setting has to change. */
        CONFLICT
    }

    public record Ruling(Verdict verdict, boolean recordOnly, String reason) {
        /** Needs neither a question nor another setting. */
        public boolean direct() {
            return verdict == Verdict.PROVEN || verdict == Verdict.LISTED || verdict == Verdict.TRY;
        }
    }

    /** What only the running phone can answer. */
    public interface Facts {
        boolean listed(Combo combo, boolean recordOnly);
        default boolean probeFailed(Combo combo) { return false; }
        default boolean highSpeedBlocked() { return HighSpeedGuard.blocked(); }
    }

    private final VideoProfile profile;
    private final String fingerprint, lens;
    private final Facts facts;

    /** @param lens the lens whose measurements apply, or null when the recording route is unknown. */
    public VideoRules(VideoProfile profile, String fingerprint, String lens, Facts facts) {
        this.profile = profile;
        this.fingerprint = fingerprint;
        this.lens = lens;
        this.facts = facts;
    }

    public static boolean hdr(String color) { return "hlg10".equals(color) || "hdr10".equals(color); }

    private static boolean eightK(String size) { return VideoCodecSupport.EIGHT_K_OUTPUT.equals(size); }

    /** Highest configured rate for this size and codec that does not exceed the requested one. */
    public static int capFps(VideoProfile profile, String size, String codec, int fps) {
        boolean apv = "apv".equals(codec);
        if (eightK(size)) return profile.eightKRate(fps, apv);
        int capped = Math.min(fps, profile.frameLimits().getOrDefault(size, fps));
        return apv ? Math.min(capped, profile.apvMax()) : capped;
    }

    public Ruling evaluate(Combo c) {
        String format = formatConflict(c);
        if (format != null) return new Ruling(Verdict.CONFLICT, false, format);
        if (c.fps > profile.regularMax() && facts.highSpeedBlocked())
            return new Ruling(Verdict.CONFLICT, false, c.fps + " fps crashes this phone's camera.");
        boolean hdr = hdr(c.color);
        VideoProfile.Evidence live = evidence(c, false);
        VideoProfile.Evidence encoderOnly = hdr ? evidence(c, true) : VideoProfile.Evidence.UNKNOWN;
        boolean recordOnly = hdr && live != VideoProfile.Evidence.SUPPORTED
                && (encoderOnly == VideoProfile.Evidence.SUPPORTED
                || profile.routeRecorded(fingerprint, lens, c.resolution, c.codec, c.color, true)
                && !profile.routeRecorded(fingerprint, lens, c.resolution, c.codec, c.color, false));
        boolean proven = live == VideoProfile.Evidence.SUPPORTED || encoderOnly == VideoProfile.Evidence.SUPPORTED;
        if (facts.probeFailed(c) || !proven && (live == VideoProfile.Evidence.FAILED
                || encoderOnly == VideoProfile.Evidence.FAILED))
            return new Ruling(Verdict.FAILED_BEFORE, recordOnly, null);
        String limit = limitConflict(c, proven);
        if (limit != null) return new Ruling(Verdict.CONFLICT, false, limit);
        if (proven) return new Ruling(Verdict.PROVEN, recordOnly, null);
        if (facts.listed(c, recordOnly)) return new Ruling(Verdict.LISTED, recordOnly, null);
        return new Ruling(profile.tryUnlisted() && c.fps <= profile.regularMax()
                ? Verdict.TRY : Verdict.UNLISTED, recordOnly, null);
    }

    private VideoProfile.Evidence evidence(Combo c, boolean recordOnly) {
        return profile.evidence(fingerprint, lens, c.resolution, c.fps, c.codec, c.color, recordOnly,
                (int) Math.min(Integer.MAX_VALUE, c.mbps * 1_000_000L));
    }

    private static String formatConflict(Combo c) {
        if ("avc".equals(c.codec) && !"sdr8".equals(c.color)) return "H.264 records 8-bit SDR only.";
        if ("avc".equals(c.codec) && eightK(c.resolution)) return "H.264 does not record 8K.";
        if ("apv".equals(c.codec) && "sdr8".equals(c.color)) return "APV is always 10-bit.";
        return null;
    }

    /** A recorded mode overrides the configured rate limit, but most recordings do not vouch for a bitrate. */
    private String limitConflict(Combo c, boolean proven) {
        int cap = proven ? c.fps : capFps(profile, c.resolution, c.codec, c.fps);
        if (cap != c.fps) return c.resolution + " " + label(c.codec) + " is set up for up to " + cap + " fps here.";
        if (eightK(c.resolution) && "hevc".equals(c.codec)
                && (c.mbps < profile.minMbps() || c.mbps > profile.maxMbps()))
            return "8K H.265 uses " + profile.minMbps() + "-" + profile.maxMbps() + " Mbit/s.";
        return null;
    }

    private static String label(String codec) {
        return "apv".equals(codec) ? "APV" : "avc".equals(codec) ? "H.264" : "H.265";
    }

    /** Smallest change that removes every conflict while keeping the picked setting. */
    public Combo fit(Combo c, Dimension fixed) {
        // Each step settles one rule; a later one can only meet rules that are already checked.
        for (int step = 0; step < 6; step++) {
            if (evaluate(c).verdict() != Verdict.CONFLICT) return c;
            Combo next = correct(c, fixed);
            if (next.equals(c)) return c;
            c = next;
        }
        return c;
    }

    private Combo correct(Combo c, Dimension fixed) {
        boolean keepCodec = fixed == Dimension.CODEC, keepSize = fixed == Dimension.RESOLUTION;
        if ("avc".equals(c.codec) && !"sdr8".equals(c.color))
            return keepCodec ? VideoPickResolver.with(c, Dimension.COLOR, "sdr8")
                    : VideoPickResolver.with(c, Dimension.CODEC, "hevc");
        if ("avc".equals(c.codec) && eightK(c.resolution))
            return keepCodec ? VideoPickResolver.with(c, Dimension.RESOLUTION, profile.wideFallback())
                    : VideoPickResolver.with(c, Dimension.CODEC, "hevc");
        if ("apv".equals(c.codec) && "sdr8".equals(c.color))
            return fixed == Dimension.COLOR ? VideoPickResolver.with(c, Dimension.CODEC, "hevc")
                    : VideoPickResolver.with(c, Dimension.COLOR, "sdr10");
        if (c.fps > profile.regularMax() && facts.highSpeedBlocked())
            return VideoPickResolver.with(c, Dimension.FPS, profile.regularMax());
        int cap = capFps(profile, c.resolution, c.codec, c.fps);
        if (cap != c.fps) {
            if (fixed == Dimension.FPS) {
                if ("apv".equals(c.codec) && capFps(profile, c.resolution, "hevc", c.fps) == c.fps)
                    return VideoPickResolver.with(c, Dimension.CODEC, "hevc");
                if (!profile.wideFallback().equals(c.resolution)
                        && capFps(profile, profile.wideFallback(), c.codec, c.fps) == c.fps)
                    return VideoPickResolver.with(c, Dimension.RESOLUTION, profile.wideFallback());
            }
            return VideoPickResolver.with(c, Dimension.FPS, cap);
        }
        if (fixed == Dimension.BITRATE && !keepSize)
            return VideoPickResolver.with(c, Dimension.RESOLUTION, profile.wideFallback());
        return VideoPickResolver.with(c, Dimension.BITRATE,
                Math.max(profile.minMbps(), Math.min(profile.maxMbps(), c.mbps)));
    }

    /** The combination to apply for a menu pick and how it is expected to behave. */
    public record Plan(Combo combo, Ruling ruling, String reason) {}

    /**
     * The pick itself when it can be attempted; otherwise the nearest combination that can.
     * Options are the values other settings may move to for a high-speed rate the camera does not
     * list: only those need a session type that refuses anything unlisted.
     */
    public Plan plan(Combo picked, Dimension fixed, VideoPickResolver.Options options) {
        Ruling first = evaluate(picked);
        if (attemptable(picked, first)) return new Plan(picked, first, null);
        Combo fitted = fit(picked, fixed);
        Ruling ruling = evaluate(fitted);
        if (attemptable(fitted, ruling) || options == null)
            return new Plan(fitted, ruling, first.reason());
        Combo listed = VideoPickResolver.highest(fitted, fixed, options, c -> evaluate(c).direct());
        return listed == null ? new Plan(fitted, ruling, first.reason())
                : new Plan(listed, evaluate(listed), first.reason());
    }

    private boolean attemptable(Combo c, Ruling ruling) {
        return ruling.verdict() != Verdict.CONFLICT
                && (ruling.verdict() != Verdict.UNLISTED || c.fps <= profile.regularMax());
    }

    /**
     * What to record instead, best first, when this combination did not start: the other HDR
     * route, APV where it recorded the same mode, then less color, then less speed, then less size.
     */
    public List<VideoTrial> fallbacks(Combo c, boolean recordOnly) {
        List<VideoTrial> out = new ArrayList<>();
        boolean hdr = hdr(c.color);
        if (hdr) add(out, c, !recordOnly);
        VideoTrial apv = hdr && "hevc".equals(c.codec)
                ? profile.measuredRoute(fingerprint, lens, c.resolution, c.fps, "apv", c.color, c.mbps) : null;
        if (apv != null) out.add(apv);
        Combo sdr10 = "sdr8".equals(c.color) ? null : VideoPickResolver.with(c, Dimension.COLOR, "sdr10");
        if (hdr) add(out, sdr10, false);
        if ("apv".equals(c.codec)) add(out, VideoPickResolver.with(sdr10, Dimension.CODEC, "hevc"), false);
        Combo sdr8 = new Combo(c.resolution, c.fps, "sdr8", "hevc", c.mbps);
        add(out, sdr8, false);
        if (c.fps > 30) add(out, VideoPickResolver.with(sdr8, Dimension.FPS, 30), false);
        if (pixels(c.resolution) > pixels("3840x2160")) add(out, new Combo("3840x2160", Math.min(30, c.fps), "sdr8", "hevc", c.mbps), false);
        add(out, new Combo("1920x1080", 30, "sdr8", "hevc", Math.min(50, c.mbps)), false);
        out.remove(trial(c, recordOnly));
        return out;
    }

    private void add(List<VideoTrial> out, Combo c, boolean recordOnly) {
        VideoTrial trial = trial(c, recordOnly);
        if (trial != null && evaluate(c).verdict() != Verdict.CONFLICT && !out.contains(trial)
                && evidence(c, recordOnly) != VideoProfile.Evidence.FAILED) out.add(trial);
    }

    /** Exact recorder request for a combination, or null when the profile does not describe its size or rate. */
    public VideoTrial trial(Combo c, boolean recordOnly) {
        int mbps = Collections.min(profile.bitrates());
        for (int rate : profile.bitrates()) if (rate <= c.mbps) { mbps = rate; break; }
        try {
            return new VideoTrial(c.resolution, c.fps, c.codec, c.color, mbps, recordOnly);
        } catch (IllegalArgumentException undescribed) {
            return null;
        }
    }

    public static int pixels(String size) {
        int x = size.indexOf('x');
        try { return Integer.parseInt(size.substring(0, x)) * Integer.parseInt(size.substring(x + 1)); }
        catch (RuntimeException invalid) { return 0; }
    }
}
