package com.particlesdevs.photoncamera.processing.panorama;

/** Overlap / yaw-step guidance for a horizontal panorama sweep (pure Java, no Android deps). */
public final class PanoramaGuidance {
    public enum Hint { START, HOLD, SHOOT, TOO_FAST }

    public static final double TARGET = 0.30, MIN = 0.25, MAX = 0.35;

    public static double overlapForYaw(double fov, double delta) {
        delta = Math.abs(delta);
        if (delta >= fov) return 0.0;
        double h = fov / 2.0;
        return (Math.tan(h) - Math.tan(delta - h)) / (2.0 * Math.tan(h));
    }

    public static double yawForOverlap(double fov, double overlap) {
        double h = fov / 2.0;
        return h + Math.atan(Math.tan(h) * (1.0 - 2.0 * overlap));
    }

    public static double wrapPi(double a) {
        double r = (a + Math.PI) % (2 * Math.PI);
        if (r < 0) r += 2 * Math.PI;
        return r - Math.PI;
    }

    private final double fov;
    private Double lastShotYaw;
    private int shots;

    public PanoramaGuidance(double fovRad) { this.fov = fovRad; }

    public void markShot(double yaw) { lastShotYaw = yaw; shots++; }

    public int shots() { return shots; }

    /** @param direction +1 sweeping right (yaw increasing), -1 left */
    public Hint update(double yaw, int direction) {
        if (lastShotYaw == null) return Hint.START;
        double delta = wrapPi(yaw - lastShotYaw) * direction;
        double ov = delta < 0 ? 1.0 : overlapForYaw(fov, delta);
        if (ov < MIN) return Hint.TOO_FAST;
        if (ov <= TARGET) return Hint.SHOOT;
        return Hint.HOLD;
    }
}
