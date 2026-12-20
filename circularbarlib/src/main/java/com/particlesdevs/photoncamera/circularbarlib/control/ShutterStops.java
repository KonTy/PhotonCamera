package com.particlesdevs.photoncamera.circularbarlib.control;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/** Canonical shutter-speed stops, 180-degree-rule helpers and parsing; pure Java. */
public final class ShutterStops {
    public static final long SEC_NS = 1_000_000_000L;
    public static final double[] ANGLE_PRESETS = {45, 90, 144, 172.8, 180, 270, 360};
    private static final int[] DENOMINATORS = {
            8000, 6400, 5000, 4000, 3200, 2500, 2000, 1600, 1250, 1000, 800, 640, 500, 400, 320,
            250, 200, 160, 125, 100, 80, 60, 50, 40, 30, 25, 20, 15, 13, 10, 8, 6, 5, 4, 3};
    private static final int[] VIDEO_DENOMINATORS = {24, 48, 96, 120, 180, 192, 240, 360, 480, 960};
    private static final double[] LONG_SECONDS = {
            0.3, 0.4, 0.5, 0.6, 0.8, 1, 1.3, 1.6, 2, 2.5, 3.2, 4, 5, 6, 8, 10, 13, 15, 20, 25, 30};

    private static volatile int videoFps;

    private ShutterStops() { }

    /** Exposure of 1/d seconds in ns, rounded. */
    public static long recip(double d) { return Math.round(SEC_NS / d); }

    /** Frame rate of the current video mode; 0 outside video. Read when the dial is built. */
    private static volatile boolean angleFirst;
    public static boolean angleFirst() { return angleFirst; }
    public static void setAngleFirst(boolean v) { angleFirst = v; }

    /** Dial/readout label: speed and, in video, the angle; angle leads when angleFirst. */
    public static String label(long ns, int fps) {
        String speed = format(ns);
        if (fps <= 0) return speed;
        String ang = formatAngle(ns, fps);
        return angleFirst ? ang + " " + speed : speed + " " + ang;
    }

    public static void setVideoFps(int fps) { videoFps = Math.max(0, fps); }

    public static int videoFps() { return videoFps; }

    private static final int[] FPS_MULTIPLIERS = {1, 2, 3, 4, 6, 8, 12, 16, 24, 32, 48, 64, 96, 128};

    /** Exact multiples of the video frame rate (1/fps, 1/(2*fps), 1/(3*fps), ...) within [minNs, limit]. */
    public static List<Long> fpsMultiples(long minNs, long maxNs, int fps) {
        List<Long> result = new ArrayList<>();
        if (fps <= 0) return result;
        long limit = Math.min(maxNs, recip(fps));
        TreeSet<Long> out = new TreeSet<>();
        for (int mult : FPS_MULTIPLIERS) {
            long ns = recip((double) fps * mult);
            if (ns >= minNs && ns <= limit) out.add(ns);
        }
        result.addAll(out);
        if (result.isEmpty()) result.add(clamp(recip(fps), minNs, maxNs, fps));
        return result;
    }

    /** Snaps {@code ns} on a log scale to the nearest exact multiple of {@code fps}. */
    public static long nearestFpsMultiple(long ns, long minNs, long maxNs, int fps) {
        if (fps <= 0) return clamp(ns, minNs, maxNs, 0);
        return nearest(clamp(ns, minNs, maxNs, fps), fpsMultiples(minNs, maxNs, fps));
    }

    /** Ascending exposure times in ns within [min, max], never longer than 1/fps when fps > 0. */
    public static List<Long> stops(long minNs, long maxNs, int fps) {
        long limit = fps > 0 ? Math.min(maxNs, recip(fps)) : maxNs;
        TreeSet<Long> out = new TreeSet<>();
        for (int d : DENOMINATORS) out.add(recip(d));
        for (int d : VIDEO_DENOMINATORS) out.add(recip(d));
        for (double s : LONG_SECONDS) out.add(Math.round(s * SEC_NS));
        if (fps > 0) {
            for (int mult : FPS_MULTIPLIERS) out.add(recip((double) fps * mult));
            out.add(angleToNs(180, fps));
        }
        List<Long> result = new ArrayList<>();
        for (long v : out) if (v >= minNs && v <= limit) result.add(v);
        if (result.isEmpty() || result.get(0) > minNs) result.add(0, Math.min(minNs, limit));
        long top = result.get(result.size() - 1);
        if (limit > top && limit == maxNs) result.add(limit);
        return result;
    }

    public static long angleToNs(double degrees, int fps) {
        return Math.round(degrees / 360.0 / fps * SEC_NS);
    }

    public static double nsToAngle(long ns, int fps) {
        return ns * 360.0 * fps / SEC_NS;
    }

    /** The 180-degree exposure, 1/(2*fps). */
    public static long shutter180(int fps) { return angleToNs(180, fps); }

    public static boolean is180(long ns, int fps) {
        return fps > 0 && Math.abs(ns - shutter180(fps)) <= 1000;
    }

    /** Clamps to the sensor range and to the frame duration when fps > 0. */
    public static long clamp(long ns, long minNs, long maxNs, int fps) {
        long hi = fps > 0 ? Math.min(maxNs, recip(fps)) : maxNs;
        return Math.max(minNs, Math.min(hi, ns));
    }

    /** Snaps to the nearest stop on a log scale. */
    public static long nearest(long ns, List<Long> stops) {
        long best = stops.get(0);
        double bestDist = Double.MAX_VALUE;
        for (long s : stops) {
            double d = Math.abs(Math.log((double) s / ns));
            if (d < bestDist) { bestDist = d; best = s; }
        }
        return best;
    }

    /** 1/10-stop neighbour of ns: step -1/+1 multiplies the time by 2^(step/10). */
    public static long fineStep(long ns, int step) {
        return Math.round(ns * Math.pow(2.0, step / 10.0));
    }

    public static String format(long ns) {
        if (ns >= SEC_NS) {
            double s = ns / (double) SEC_NS;
            return s == Math.rint(s) ? String.format(Locale.US, "%.0f\"", s) : String.format(Locale.US, "%.1f\"", s);
        }
        return "1/" + Math.round(SEC_NS / (double) ns);
    }

    public static String formatAngle(long ns, int fps) {
        double a = nsToAngle(ns, fps);
        return (a == Math.rint(a) ? String.format(Locale.US, "%.0f", a) : String.format(Locale.US, "%.1f", a)) + "\u00b0";
    }

    /**
     * Parses numeric entry: "180" or "1/180" (denominator), "0.5s", "2\"" (seconds), "180deg"/"180\u00b0"
     * (angle, needs fps). Returns -1 if invalid.
     */
    public static long parse(String text, int fps) {
        if (text == null) return -1;
        String t = text.trim().toLowerCase(Locale.US).replace(" ", "");
        try {
            if (t.endsWith("\u00b0") || t.endsWith("deg")) {
                if (fps <= 0) return -1;
                double a = Double.parseDouble(t.replace("\u00b0", "").replace("deg", ""));
                return a > 0 && a <= 360 ? angleToNs(a, fps) : -1;
            }
            if (t.endsWith("s") || t.endsWith("\"")) {
                double s = Double.parseDouble(t.substring(0, t.length() - 1));
                return s > 0 ? Math.round(s * SEC_NS) : -1;
            }
            if (t.startsWith("1/")) t = t.substring(2);
            double d = Double.parseDouble(t);
            return d >= 1 ? Math.round(recip(d)) : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
