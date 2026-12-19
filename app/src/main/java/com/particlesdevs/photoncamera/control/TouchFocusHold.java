package com.particlesdevs.photoncamera.control;

/**
 * Decides when a tap-focus lock should be released back to continuous AF and
 * full-frame metering: after a fixed hold, or as soon as the scene's exposure
 * drifts far from the value measured when the lock settled (the subject or the
 * camera moved). Pure logic, fed one frame at a time from the capture callback.
 */
final class TouchFocusHold {
    static final long HOLD_MS = 8000;
    /** AE re-meters on the tapped region right after a tap; the baseline follows it. */
    static final long SETTLE_MS = 800;
    /** Exposure drift (in EV, exposure time x ISO) that counts as a scene change. */
    static final double SCENE_CHANGE_EV = 0.7;
    static final int SCENE_CHANGE_FRAMES = 3;

    /** Frames of an unfocused AF state, after settling, that mean the tapped subject left. */
    static final int UNFOCUSED_FRAMES = 12;
    static final int AF_NOT_FOCUSED_LOCKED = 6;
    static final int AF_PASSIVE_UNFOCUSED = 5;

    private boolean armed;
    private boolean lost;
    private int unfocusedFrames;
    private long armedAtMs;
    private double baselineEv;
    private int changedFrames;

    void arm(long nowMs) {
        armed = true;
        armedAtMs = nowMs;
        baselineEv = Double.NaN;
        changedFrames = 0;
        unfocusedFrames = 0;
        lost = false;
    }

    /** True when the last release was caused by losing the subject rather than the hold timeout. */
    boolean wasLost() {
        return lost;
    }

    void disarm() {
        armed = false;
    }

    boolean isArmed() {
        return armed;
    }

    /** @return true when the lock should be released; the hold disarms itself then. */
    boolean onFrame(long nowMs, long exposureTimeNs, int iso) {
        return onFrame(nowMs, exposureTimeNs, iso, -1);
    }

    boolean onFrame(long nowMs, long exposureTimeNs, int iso, int afState) {
        if (!armed) return false;
        if (nowMs - armedAtMs >= SETTLE_MS) {
            boolean unfocused = afState == AF_NOT_FOCUSED_LOCKED || afState == AF_PASSIVE_UNFOCUSED;
            unfocusedFrames = unfocused ? unfocusedFrames + 1 : 0;
            if (unfocusedFrames >= UNFOCUSED_FRAMES) {
                armed = false;
                lost = true;
                return true;
            }
        }
        if (nowMs - armedAtMs >= HOLD_MS) {
            armed = false;
            return true;
        }
        if (exposureTimeNs <= 0 || iso <= 0) return false;
        double ev = Math.log((double) exposureTimeNs * iso) / Math.log(2);
        if (Double.isNaN(baselineEv) || nowMs - armedAtMs < SETTLE_MS) {
            baselineEv = ev;
            changedFrames = 0;
            return false;
        }
        changedFrames = Math.abs(ev - baselineEv) >= SCENE_CHANGE_EV ? changedFrames + 1 : 0;
        if (changedFrames >= SCENE_CHANGE_FRAMES) {
            armed = false;
            lost = true;
            return true;
        }
        return false;
    }
}
