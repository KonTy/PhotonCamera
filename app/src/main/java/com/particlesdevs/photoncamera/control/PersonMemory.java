package com.particlesdevs.photoncamera.control;

import java.util.List;

/**
 * Appearance and motion memory of the person the user chose. SIMPLE face detection has no IDs, so
 * the signature is face size, aspect, a colour histogram (face + torso) supplied by the caller and a
 * constant-velocity motion estimate. It is transient, never persisted and never a biometric identity.
 */
public final class PersonMemory {
    public static final double GEOMETRY_THRESHOLD = 0.6, RELAXED_GEOMETRY_THRESHOLD = 0.3, COLOR_THRESHOLD = 0.55;
    /** A second candidate this close to the best one makes the choice ambiguous: nobody is claimed. */
    public static final double MARGIN = 0.05;
    /** How long a person stays re-acquirable after last being seen. */
    public static final long REACQUIRE_TIMEOUT_NS = 30_000_000_000L;
    private static final long RELAX_NS = 2_000_000_000L, MAX_VELOCITY_DT_NS = 300_000_000L;
    private static final double HIST_KEEP = 0.85, EDGE_FRACTION = 0.02, PROXIMITY_WIDTHS = 4;

    private double width, height, cx, cy, vx, vy;
    private long seenAt;
    private float[] histogram;
    private Frame frame;
    private boolean set;

    private static final class Frame {
        final int left, top, right, bottom;
        Frame(TappedSubjectTracker.Box b) { left = b.left; top = b.top; right = b.right; bottom = b.bottom; }
    }

    public boolean isSet() { return set; }
    public long seenAt() { return seenAt; }

    public void clear() { set = false; histogram = null; vx = vy = 0; seenAt = 0; }

    /** Sensor-space bounds of the frame; faces touching them are treated as partially visible. */
    public void setFrame(TappedSubjectTracker.Box bounds) { frame = bounds != null && bounds.valid() ? new Frame(bounds) : null; }

    public boolean expired(long timestamp) {
        return set && timestamp > 0 && seenAt > 0 && timestamp - seenAt > REACQUIRE_TIMEOUT_NS;
    }

    /** Start remembering a newly chosen person, discarding any previous one. */
    public void begin(TappedSubjectTracker.Box b, float[] hist, long timestamp) {
        clear();
        remember(b, hist, timestamp);
    }

    public void remember(TappedSubjectTracker.Box b, float[] hist) { remember(b, hist, 0); }

    public void remember(TappedSubjectTracker.Box b, float[] hist, long timestamp) {
        double w = b.right - b.left, h = b.bottom - b.top;
        double ncx = (b.left + b.right) / 2.0, ncy = (b.top + b.bottom) / 2.0;
        boolean clipped = clippedX(b) || clippedY(b);
        if (!set) { width = w; height = h; }
        else if (!clipped) { width = width * 0.7 + w * 0.3; height = height * 0.7 + h * 0.3; }
        if (set && timestamp > seenAt && seenAt > 0 && timestamp - seenAt <= MAX_VELOCITY_DT_NS) {
            double dt = timestamp - seenAt;
            vx = vx * 0.5 + (ncx - cx) / dt * 0.5;
            vy = vy * 0.5 + (ncy - cy) / dt * 0.5;
        } else if (!set || timestamp - seenAt > MAX_VELOCITY_DT_NS) {
            vx = vy = 0;
        }
        cx = ncx; cy = ncy;
        if (timestamp > 0) seenAt = timestamp;
        if (hist != null) {
            if (histogram == null || histogram.length != hist.length) histogram = hist.clone();
            else for (int i = 0; i < hist.length; i++) histogram[i] = (float) (histogram[i] * HIST_KEEP + hist[i] * (1 - HIST_KEEP));
        }
        set = true;
    }

    private boolean clippedX(TappedSubjectTracker.Box b) {
        if (frame == null) return false;
        double m = (frame.right - frame.left) * EDGE_FRACTION;
        return b.left <= frame.left + m || b.right >= frame.right - m;
    }

    private boolean clippedY(TappedSubjectTracker.Box b) {
        if (frame == null) return false;
        double m = (frame.bottom - frame.top) * EDGE_FRACTION;
        return b.top <= frame.top + m || b.bottom >= frame.bottom - m;
    }

    /** Geometry similarity 0..1 from size and aspect; a dimension cut by the frame edge is not penalised when smaller. */
    public double geometry(TappedSubjectTracker.Box b) {
        if (!set) return 0;
        double w = b.right - b.left, h = b.bottom - b.top;
        boolean cx = clippedX(b), cy = clippedY(b);
        double wr = cx && w < width ? 1 : Math.min(w, width) / Math.max(w, width);
        double hr = cy && h < height ? 1 : Math.min(h, height) / Math.max(h, height);
        double aspect = cx || cy ? 1 : Math.min(w / h, width / height) / Math.max(w / h, width / height);
        return Math.sqrt(wr * hr) * aspect;
    }

    /** Proximity 0..1 of the box centre to the motion-predicted centre after the given gap. */
    double proximity(TappedSubjectTracker.Box b, long timestamp) {
        long gap = timestamp > seenAt && seenAt > 0 ? Math.min(timestamp - seenAt, 1_000_000_000L) : 0;
        double px = cx + vx * gap, py = cy + vy * gap;
        double d = Math.hypot((b.left + b.right) / 2.0 - px, (b.top + b.bottom) / 2.0 - py);
        return Math.max(0, 1 - d / (PROXIMITY_WIDTHS * Math.max(1, width)));
    }

    /** Colour similarity to the memory, or -1 when either side has no histogram. */
    public double colour(float[] h) { return AppearanceHistogram.similarity(histogram, h); }

    /** Combined score 0..1, or -1 when the candidate is rejected outright. */
    public double score(TappedSubjectTracker.Box b, float[] h, long timestamp) {
        if (!set) return -1;
        double g = geometry(b), c = colour(h);
        long gap = timestamp > seenAt && seenAt > 0 ? timestamp - seenAt : 0;
        double relax = Math.min(1.0, gap / (double) RELAX_NS);
        double minGeometry = c >= 0 ? GEOMETRY_THRESHOLD + (RELAXED_GEOMETRY_THRESHOLD - GEOMETRY_THRESHOLD) * relax
                : GEOMETRY_THRESHOLD;
        if (g < minGeometry) return -1;
        if (c >= 0 && c < COLOR_THRESHOLD) return -1;
        double wg = 0.25, wc = c >= 0 ? 0.6 : 0, wm = 0.15 * Math.max(0, 1 - gap / (double) RELAX_NS);
        if (c < 0) wg = 0.7;
        return (wg * g + wc * Math.max(c, 0) + wm * proximity(b, timestamp)) / (wg + wc + wm);
    }

    public TappedSubjectTracker.Face best(List<TappedSubjectTracker.Face> faces,
                                          java.util.function.Function<TappedSubjectTracker.Box, float[]> appearance) {
        return best(faces, appearance, 0);
    }

    /**
     * Best candidate that matches in geometry and (when both sides have one) colour, and clearly beats
     * every other candidate. Null keeps a decoy or an ambiguous pair unclaimed.
     */
    public TappedSubjectTracker.Face best(List<TappedSubjectTracker.Face> faces,
                                          java.util.function.Function<TappedSubjectTracker.Box, float[]> appearance,
                                          long timestamp) {
        TappedSubjectTracker.Face best = null;
        double top = -1, second = -1;
        for (TappedSubjectTracker.Face f : faces) {
            if (f == null || !f.bounds.valid()) continue;
            double s = score(f.bounds, appearance == null ? null : appearance.apply(f.bounds), timestamp);
            if (s < 0) continue;
            if (s > top) { second = top; top = s; best = f; }
            else if (s > second) second = s;
        }
        return second >= 0 && top - second < MARGIN ? null : best;
    }
}
