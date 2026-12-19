package com.particlesdevs.photoncamera.tracking;

/** Constant-velocity scalar Kalman filter (position, velocity). */
final class Kalman1D {
    private final double accelVariance;
    double x, v, p00 = 1, p01, p11 = 1;

    Kalman1D(double x, double accelSigma) {
        this.x = x;
        this.accelVariance = accelSigma * accelSigma;
        p00 = 1e-3; p11 = 1;
    }

    void advance(double dt) {
        if (dt <= 0) return;
        x += v * dt;
        double dt2 = dt * dt, dt3 = dt2 * dt, dt4 = dt2 * dt2;
        double n00 = p00 + dt * (2 * p01 + dt * p11) + accelVariance * dt4 / 4;
        double n01 = p01 + dt * p11 + accelVariance * dt3 / 2;
        double n11 = p11 + accelVariance * dt2;
        p00 = n00; p01 = n01; p11 = n11;
    }

    void update(double z, double measurementSigma) {
        double r = measurementSigma * measurementSigma;
        double s = p00 + r;
        double k0 = p00 / s, k1 = p01 / s;
        double y = z - x;
        x += k0 * y;
        v += k1 * y;
        double n00 = (1 - k0) * p00, n01 = (1 - k0) * p01;
        double n11 = p11 - k1 * p01;
        p00 = n00; p01 = n01; p11 = n11;
    }
}
