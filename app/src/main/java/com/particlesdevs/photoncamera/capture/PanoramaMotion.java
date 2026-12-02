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

    public static double wrappedDeltaDegrees(double from, double to) {
        double delta = (to - from) % 360d;
        if (delta > 180d) delta -= 360d;
        if (delta < -180d) delta += 360d;
        return delta;
    }
}
