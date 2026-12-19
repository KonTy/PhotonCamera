package com.particlesdevs.photoncamera.control;

/** Rate limit (~5 Hz) and minimum-move threshold so tracked-object AF does not hunt. */
public final class ObjectFocusGate {
    public static final long MIN_INTERVAL_MS = 200;
    public static final float MIN_MOVE_FRACTION = 0.04f;
    private long last = -1;
    private float lx, ly;

    public void reset() { last = -1; }

    /** True (and records the point) when the focus region should move to (x,y) in a view of the given width. */
    public boolean accept(long nowMs, float x, float y, float viewWidth) {
        if (last >= 0) {
            if (nowMs - last < MIN_INTERVAL_MS) return false;
            if (Math.hypot(x - lx, y - ly) < MIN_MOVE_FRACTION * viewWidth) return false;
        }
        last = nowMs; lx = x; ly = y;
        return true;
    }
}
