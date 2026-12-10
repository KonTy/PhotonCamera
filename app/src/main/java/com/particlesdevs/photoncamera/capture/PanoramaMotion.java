package com.particlesdevs.photoncamera.capture;

public record PanoramaMotion(long timestampNs, double yawDegrees, double pitchDegrees,
                             double rollDegrees, double angularSpeedDps) {
    public PanoramaMotion {
        if (timestampNs <= 0)
            throw new IllegalArgumentException("Panorama motion timestamp must be positive");
        if (!Double.isFinite(yawDegrees) || !Double.isFinite(pitchDegrees)
                || !Double.isFinite(rollDegrees) || !Double.isFinite(angularSpeedDps)
                || angularSpeedDps < 0d)
            throw new IllegalArgumentException("Panorama motion must be finite");
    }

    /**
     * Camera elevation in degrees, positive when the lens looks up. The rotation-vector pitch is
     * positive when the top of the phone tilts away from the user (lens down), hence the sign.
     */
    public double elevationDegrees() {
        return -pitchDegrees;
    }

    /** Angle of the optical axis along a sweep axis: heading for horizontal, elevation for vertical. */
    public double axisDegrees(PanoramaAxis axis) {
        return axis == PanoramaAxis.VERTICAL ? elevationDegrees() : yawDegrees;
    }

    public static double wrappedDeltaDegrees(double from, double to) {
        double delta = (to - from) % 360d;
        if (delta > 180d) delta -= 360d;
        if (delta < -180d) delta += 360d;
        return delta;
    }
}
