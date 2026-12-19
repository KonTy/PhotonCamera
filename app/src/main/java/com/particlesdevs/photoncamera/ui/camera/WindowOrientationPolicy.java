package com.particlesdevs.photoncamera.ui.camera;

import android.view.OrientationEventListener;

/**
 * Chooses which landscape the camera window uses. The window never goes portrait; it only flips
 * to reverse landscape while the phone is held landscape with the USB port on the left
 * (listener angle ~90). Every other reading, including portrait and upside down, maps to normal
 * landscape, so returning to portrait always restores the same rotation. Unknown (flat) readings
 * keep the last state.
 */
final class WindowOrientationPolicy {
    static final int ENTER_REVERSE_WITHIN = 35;
    static final int LEAVE_REVERSE_BEYOND = 55;

    private boolean reverse;

    /** @return true when the requested window orientation changed. */
    boolean update(int listenerDegrees) {
        if (listenerDegrees == OrientationEventListener.ORIENTATION_UNKNOWN) return false;
        int d = Math.abs(listenerDegrees - 90) % 360;
        d = Math.min(d, 360 - d);
        boolean next = reverse ? d < LEAVE_REVERSE_BEYOND : d <= ENTER_REVERSE_WITHIN;
        if (next == reverse) return false;
        reverse = next;
        return true;
    }

    boolean isReverse() {
        return reverse;
    }
}
