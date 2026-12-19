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

    /** Quantised listener angle (0/90/180/270): the phone's pose, independent of the window. */
    private int absQuarter;
    private int displayRotation;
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
     * The pose is tracked absolutely and the control rotation is derived from the display rotation that
     * is current now, so a sensor event arriving before or after the window flips can never be
     * compensated twice.
     *
     * @return true when the target rotation changed
     */
    public boolean update(int listenerDegrees, int displayRotation) {
        if (listenerDegrees == OrientationEventListener.ORIENTATION_UNKNOWN) return false;
        int quantised = (Math.round(listenerDegrees / 90f) % 4) * 90;
        if (!initialised) {
            initialised = true;
            absQuarter = quantised;
            this.displayRotation = displayRotation;
            viewRotation = toViewRotation(deviceQuarter());
            if (viewRotation > 180) viewRotation -= 360;
            return viewRotation != 0;
        }
        boolean poseMoved = circularDistance(listenerDegrees, absQuarter) >= HYSTERESIS_DEGREES;
        if (poseMoved) absQuarter = quantised;
        return retarget(displayRotation);
    }

    /** Re-evaluates after the window rotated; the phone's pose is unchanged. */
    public boolean onDisplayRotationChanged(int oldDisplayRotation, int newDisplayRotation) {
        return retarget(newDisplayRotation);
    }

    private boolean retarget(int display) {
        displayRotation = display;
        if (!initialised) return false;
        int delta = toViewRotation(deviceQuarter()) - Math.floorMod(viewRotation, 360);
        delta = Math.floorMod(delta + 180, 360) - 180;
        if (delta == 0) return false;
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
        return relativeDegrees(absQuarter, displayRotation);
    }
}
