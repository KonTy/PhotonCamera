package com.particlesdevs.photoncamera.capture;

/**
 * Geometry of a panorama sweep frame copied from the on-screen preview. The frame is stored as
 * shown (the viewfinder is upright for the UI orientation the user holds), so its horizontal
 * field of view follows the copied rect's aspect, not the gravity sensor.
 */
public final class PanoramaFrameGeometry {
    private PanoramaFrameGeometry() {}

    /**
     * Horizontal and vertical field of view of a frame with the given pixel size, when the
     * sensor's long side spans longSideDegrees and the preview crops only the short side.
     */
    public static double[] fieldsOfView(double longSideDegrees, int width, int height) {
        if (!(longSideDegrees > 0d) || width <= 0 || height <= 0)
            throw new IllegalArgumentException("Panorama frame geometry is invalid");
        int longSide = Math.max(width, height), shortSide = Math.min(width, height);
        double shortDegrees = Math.toDegrees(2d * Math.atan(
                Math.tan(Math.toRadians(longSideDegrees) / 2d) * shortSide / longSide));
        return width >= height
                ? new double[]{longSideDegrees, shortDegrees}
                : new double[]{shortDegrees, longSideDegrees};
    }

    /**
     * Clockwise degrees that turn a copied viewfinder frame world-upright. The copy follows the
     * display rotation, so a phone held at another quarter turn than the UI (gravity says how it
     * is held) sees the world sideways. heldRotation and displayRotation are Surface.ROTATION_*
     * quarter turns. Device tests: held portrait (0) under the landscape UI (1) needs 90.
     */
    public static int uprightRotation(int heldRotation, int displayRotation) {
        return ((displayRotation - heldRotation) % 4 + 4) % 4 * 90;
    }

    /**
     * Surface.ROTATION_* quarter turn the phone is held at, from the gravity vector in device
     * axes; -1 when the phone lies too flat to tell.
     */
    public static int heldRotation(float gx, float gy) {
        if (Math.hypot(gx, gy) < 4d) return -1;
        if (Math.abs(gy) >= Math.abs(gx)) return gy > 0f ? 0 : 2;
        return gx > 0f ? 1 : 3;
    }

    /**
     * Clockwise degrees that turn a sensor-oriented camera frame upright, from the sensor
     * orientation and the Surface.ROTATION_* quarter turn the phone is held at (the JPEG
     * orientation rule: device orientation is counter-clockwise from natural).
     */
    public static int streamRotation(int sensorOrientation, int heldRotation, boolean front) {
        int device = (360 - heldRotation * 90) % 360;
        return front ? (sensorOrientation - device + 360) % 360 : (sensorOrientation + device) % 360;
    }
}
