package com.particlesdevs.photoncamera.ui.camera.views;

/**
 * Flicker-free state of the track box. Shown at once on a target, smoothed toward it, held dimmed
 * when the target is missing, then faded out; alpha is rate-limited so it can never strobe.
 */
public final class TrackBoxModel {
    static final long HOLD_MS = 1500, FADE_OUT_MS = 200, FADE_IN_MS = 150, TAU_MS = 60;
    static final float DIM = 0.45f;

    public final float[] rect = new float[4];
    public float alpha;
    private final float[] target = new float[4];
    private long lastSeen = Long.MIN_VALUE, lastStep;
    private boolean has;

    /** Latest tracker result; null rect means the target is currently not found. Never clears the box by itself. */
    public void setTarget(float[] r, long now) {
        if (r == null) return;
        System.arraycopy(r, 0, target, 0, 4);
        lastSeen = now;
        if (!has || alpha <= 0f) System.arraycopy(r, 0, rect, 0, 4);
        has = true;
    }

    public void reset() { has = false; alpha = 0f; lastSeen = Long.MIN_VALUE; }

    /** Advances the animation; returns true while something is visible or still animating. */
    public boolean step(long now) {
        long dt = lastStep == 0 ? 16 : Math.min(100, Math.max(0, now - lastStep));
        lastStep = now;
        if (!has) return false;
        long missing = now - lastSeen;
        float goal = missing <= 120 ? 1f : missing <= HOLD_MS ? DIM : 0f;
        float rate = goal > alpha ? dt / (float) FADE_IN_MS : dt / (float) FADE_OUT_MS;
        alpha = goal > alpha ? Math.min(goal, alpha + rate) : Math.max(goal, alpha - rate);
        float k = 1f - (float) Math.exp(-dt / (double) TAU_MS);
        for (int i = 0; i < 4; i++) rect[i] += (target[i] - rect[i]) * k;
        if (alpha <= 0f && missing > HOLD_MS) { has = false; return false; }
        return true;
    }
}
