package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

/** Lifecycle of one black-out transition. */
final class PreviewBlackoutState {
    /** Frames of the old stream can land right after a switch starts; ignore them for this long. */
    static final long MIN_HOLD_MS = 60L;

    private boolean active;

    /** Returns false when a black-out is already running (it is only extended). */
    boolean begin() {
        if (active) return false;
        active = true;
        return true;
    }

    boolean end() {
        boolean was = active;
        active = false;
        return was;
    }

    boolean isActive() {
        return active;
    }

    static long holdRemaining(long beganAt, long now) {
        return Math.max(0L, beganAt + MIN_HOLD_MS - now);
    }

    /** A later deadline always wins, so one caller never cuts another's switch short. */
    static long extendDeadline(long current, long now, long ms) {
        return Math.max(current, now + ms);
    }
}
