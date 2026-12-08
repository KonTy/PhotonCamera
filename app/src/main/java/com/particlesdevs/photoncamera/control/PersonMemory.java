package com.particlesdevs.photoncamera.control;

import java.util.List;

/**
 * Appearance memory of the person the user chose. SIMPLE face detection has no IDs, so the
 * signature is face size, aspect and an optional colour histogram supplied by the caller.
 */
public final class PersonMemory {
    public static final double GEOMETRY_THRESHOLD = 0.6, COLOR_THRESHOLD = 0.55;
    private double width, height;
    private float[] histogram;
    private boolean set;

    public boolean isSet() { return set; }

    public void clear() { set = false; histogram = null; }

    public void remember(TappedSubjectTracker.Box b, float[] hist) {
        double w = b.right - b.left, h = b.bottom - b.top;
        if (!set) { width = w; height = h; }
        else { width = width * 0.7 + w * 0.3; height = height * 0.7 + h * 0.3; }
        if (hist != null) histogram = hist.clone();
        set = true;
    }

    /** Geometry similarity 0..1 from size and aspect. */
    public double geometry(TappedSubjectTracker.Box b) {
        if (!set) return 0;
        double w = b.right - b.left, h = b.bottom - b.top;
        double size = Math.min(w, width) / Math.max(w, width) * Math.min(h, height) / Math.max(h, height);
        double aspect = Math.min(w / h, width / height) / Math.max(w / h, width / height);
        return Math.sqrt(size) * aspect;
    }

    /**
     * Best candidate that matches in BOTH geometry and (when both sides have one) colour histogram.
     * Null keeps a decoy unclaimed.
     */
    public TappedSubjectTracker.Face best(List<TappedSubjectTracker.Face> faces,
                                          java.util.function.Function<TappedSubjectTracker.Box, float[]> appearance) {
        TappedSubjectTracker.Face best = null;
        double top = 0;
        for (TappedSubjectTracker.Face f : faces) {
            if (f == null || !f.bounds.valid()) continue;
            double g = geometry(f.bounds);
            if (g < GEOMETRY_THRESHOLD) continue;
            double score = g;
            float[] h = appearance == null ? null : appearance.apply(f.bounds);
            double c = AppearanceHistogram.similarity(histogram, h);
            if (c >= 0) {
                if (c < COLOR_THRESHOLD) continue;
                score = g * 0.4 + c * 0.6;
            }
            if (score > top) { top = score; best = f; }
        }
        return best;
    }
}
