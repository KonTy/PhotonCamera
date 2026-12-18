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
}
