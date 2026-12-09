package com.particlesdevs.photoncamera.ui.camera;

import android.view.OrientationEventListener;

/**
 * Maps raw {@link OrientationEventListener} degrees to the in-place rotation of camera controls
 * while the window itself stays put. Quarter turns switch only after the device passes
 * {@link #HYSTERESIS_DEGREES} from the current one, and the result is cumulative so animations
 * always take the short way round.
 */
public final class UiOrientation {
    static final int HYSTERESIS_DEGREES = 60;

    private int deviceQuarter;
    private int viewRotation;
    private boolean initialised;

    /** Display rotation (Surface.ROTATION_*) to the listener angle at which the window is upright. */
    static int uprightDegrees(int displayRotation) {
        return (360 - displayRotation * 90) % 360;
    }

    /** Clockwise device rotation relative to an upright window, 0-359. */
    static int relativeDegrees(int listenerDegrees, int displayRotation) {
        return ((listenerDegrees - uprightDegrees(displayRotation)) % 360 + 360) % 360;
    }

    private static int circularDistance(int a, int b) {
        int d = Math.abs(a - b) % 360;
        return Math.min(d, 360 - d);
    }

    /**
     * @return true when the target rotation changed
     */
    public boolean update(int listenerDegrees, int displayRotation) {
        if (listenerDegrees == OrientationEventListener.ORIENTATION_UNKNOWN) return false;
        int relative = relativeDegrees(listenerDegrees, displayRotation);
        if (!initialised) {
            initialised = true;
            deviceQuarter = (Math.round(relative / 90f) % 4) * 90;
            viewRotation = toViewRotation(deviceQuarter);
            if (viewRotation > 180) viewRotation -= 360;
            return viewRotation != 0;
        }
        if (circularDistance(relative, deviceQuarter) < HYSTERESIS_DEGREES) return false;
        int next = (Math.round(relative / 90f) % 4) * 90;
        return moveTo(next);
    }

    /** Re-bases after the window rotated; the device quarter is kept relative to the new window. */
    public boolean onDisplayRotationChanged(int oldDisplayRotation, int newDisplayRotation) {
        int shift = uprightDegrees(oldDisplayRotation) - uprightDegrees(newDisplayRotation);
        int next = (((deviceQuarter + shift) % 360) + 360) % 360;
        return moveTo(next);
    }

    private boolean moveTo(int quarter) {
        if (quarter == deviceQuarter) return false;
        int delta = toViewRotation(quarter) - toViewRotation(deviceQuarter);
        if (delta > 180) delta -= 360;
        else if (delta <= -180) delta += 360;
        deviceQuarter = quarter;
        viewRotation += delta;
        return true;
    }

    /** Counter-clockwise compensation for a clockwise device turn, as a view rotation in degrees. */
    private static int toViewRotation(int quarter) {
        return quarter == 0 ? 0 : 360 - quarter;
    }

    /** Cumulative degrees to give {@link android.view.View#setRotation}; may exceed 360 or be negative. */
    public int viewRotation() {
        return viewRotation;
    }

    /** Device rotation in 0/90/180/270 relative to an upright window. */
    public int deviceQuarter() {
        return deviceQuarter;
    }
}
