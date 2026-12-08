package com.particlesdevs.photoncamera.control;

import java.util.List;

/**
 * Appearance memory of the person the user chose. SIMPLE face detection has no IDs, so the
 * signature is face size, aspect and an optional colour histogram supplied by the caller.
 */
public final class PersonMemory {
    public static final double MATCH_THRESHOLD = 0.6;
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

    /** 0..1 similarity of a candidate to the remembered person. */
    public double score(TappedSubjectTracker.Box b, float[] hist) {
        if (!set) return 0;
        double w = b.right - b.left, h = b.bottom - b.top;
        double size = Math.min(w, width) / Math.max(w, width) * Math.min(h, height) / Math.max(h, height);
        double aspect = Math.min(w / h, width / height) / Math.max(w / h, width / height);
        double geometry = Math.sqrt(size) * aspect;
        if (hist == null || histogram == null || hist.length != histogram.length) return geometry;
        double overlap = 0, total = 0;
        for (int i = 0; i < hist.length; i++) { overlap += Math.min(hist[i], histogram[i]); total += histogram[i]; }
        double color = total > 0 ? overlap / total : 0;
        return geometry * 0.4 + color * 0.6;
    }

    /** Best candidate at or above the threshold; null keeps the decoy unclaimed. */
    public TappedSubjectTracker.Face best(List<TappedSubjectTracker.Face> faces) {
        TappedSubjectTracker.Face best = null;
        double top = MATCH_THRESHOLD;
        for (TappedSubjectTracker.Face f : faces) {
            if (f == null || !f.bounds.valid()) continue;
            double s = score(f.bounds, null);
            if (s >= top) { top = s; best = f; }
        }
        return best;
    }
}
