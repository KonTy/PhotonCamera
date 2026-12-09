package com.particlesdevs.photoncamera.processing.autoframe;

/**
 * Virtual camera for Auto Framing. Works in the upright source frame, normalised 0..1 with y down.
 *
 * <p>The crop window has a fixed size. The subject is smoothed with a One-Euro filter, the window
 * only chases the subject once it leaves a dead zone around the window centre (so a person who
 * sways stays still on screen), and the window itself moves like a critically damped spring so
 * starts and stops are eased and there is no overshoot. When the subject is lost the window holds,
 * then drifts back to the centre after {@link #LOST_HOLD_S}. The window never leaves the frame.
 */
public final class AutoFramePath {
    public static final double LOST_HOLD_S = 2.0;
    private static final double MAX_DT = 0.25;

    /** Crop window in source-normalised units: centre and size. */
    public static final class Crop {
        public final double cx, cy, w, h;

        Crop(double cx, double cy, double w, double h) {
            this.cx = cx; this.cy = cy; this.w = w; this.h = h;
        }

        public double left() { return cx - w / 2; }
        public double top() { return cy - h / 2; }
    }

    public static final class Config {
        /** Crop size as fractions of the source width and height. */
        public double cropW = 0.5, cropH = 0.5;
        /** Dead zone half-size as a fraction of the crop size. */
        public double deadZone = 0.12;
        /** Spring natural frequency in rad/s: higher follows tighter. */
        public double omega = 3.5;
        /** Subject filter, One-Euro: lower minCutoff is steadier, higher beta is more responsive. */
        public double minCutoff = 0.8, beta = 2.0;
        /** Keep the subject centre this far above the window centre (fraction of window height). */
        public double headroom = 0.0;
    }

    /** Crop size fractions for an output aspect ratio (w/h) cut from a source of the given pixel size. */
    public static double[] cropFor(int srcW, int srcH, double outAspect, double heightFraction) {
        double h = heightFraction;
        double w = h * srcH * outAspect / srcW;
        if (w > 1) { h /= w; w = 1; }
        return new double[]{w, h};
    }

    private final Config cfg;
    private double x = 0.5, y = 0.5, vx, vy;
    private double tx = 0.5, ty = 0.5;
    private final OneEuro fx = new OneEuro(), fy = new OneEuro();
    private long lastNs = -1, lastSeenNs = -1;
    private boolean everSeen;

    public AutoFramePath(Config cfg) {
        this.cfg = cfg;
        clamp();
    }

    /** Subject centre in source-normalised coordinates, or null when nothing is tracked. */
    public Crop update(long tNs, double[] subject) {
        double dt = lastNs < 0 ? 0 : Math.min(MAX_DT, Math.max(0, (tNs - lastNs) / 1e9));
        lastNs = tNs;
        if (subject != null) {
            double sx = fx.filter(subject[0], dt, cfg.minCutoff, cfg.beta);
            double sy = fy.filter(subject[1], dt, cfg.minCutoff, cfg.beta) + cfg.headroom * cfg.cropH;
            if (!everSeen) { x = sx; y = sy; clamp(); everSeen = true; }
            lastSeenNs = tNs;
            double hx = cfg.deadZone * cfg.cropW, hy = cfg.deadZone * cfg.cropH;
            tx = Math.abs(sx - x) > hx ? sx - Math.signum(sx - x) * hx : x;
            ty = Math.abs(sy - y) > hy ? sy - Math.signum(sy - y) * hy : y;
        } else {
            fx.reset(); fy.reset();
            if (everSeen && lastSeenNs >= 0 && (tNs - lastSeenNs) / 1e9 > LOST_HOLD_S) { tx = 0.5; ty = 0.5; }
            else { tx = x; ty = y; }
        }
        step(dt);
        return crop();
    }

    public Crop crop() { return new Crop(x, y, cfg.cropW, cfg.cropH); }

    private void step(double dt) {
        if (dt <= 0) return;
        double w = cfg.omega, e = Math.exp(-w * dt);
        double dx = x - tx, dy = y - ty;
        double jx = vx + w * dx, jy = vy + w * dy;
        x = tx + (dx + jx * dt) * e;
        y = ty + (dy + jy * dt) * e;
        vx = (vx - jx * w * dt) * e;
        vy = (vy - jy * w * dt) * e;
        clamp();
    }

    private void clamp() {
        double mx = cfg.cropW / 2, my = cfg.cropH / 2;
        if (x < mx) { x = mx; vx = Math.max(0, vx); } else if (x > 1 - mx) { x = 1 - mx; vx = Math.min(0, vx); }
        if (y < my) { y = my; vy = Math.max(0, vy); } else if (y > 1 - my) { y = 1 - my; vy = Math.min(0, vy); }
    }

    /** One-Euro low-pass filter (Casiez et al. 2012). */
    static final class OneEuro {
        private double prev, dPrev;
        private boolean init;

        void reset() { init = false; }

        double filter(double v, double dt, double minCutoff, double beta) {
            if (!init || dt <= 0) { init = true; prev = v; dPrev = 0; return v; }
            double d = (v - prev) / dt;
            double ad = alpha(dt, 1.0);
            dPrev = ad * d + (1 - ad) * dPrev;
            double a = alpha(dt, minCutoff + beta * Math.abs(dPrev));
            prev = a * v + (1 - a) * prev;
            return prev;
        }

        private static double alpha(double dt, double cutoff) {
            double r = 2 * Math.PI * cutoff * dt;
            return r / (r + 1);
        }
    }

    /**
     * Sensor texture point for an output point: the upright crop point rotated back by the display
     * rotation. Returns {sx, sy} in sensor-normalised y-down units for output (u, v) in 0..1 y-down.
     */
    public static double[] sensorPoint(Crop c, double u, double v, int rotationDegrees) {
        double px = c.left() + u * c.w, py = c.top() + v * c.h;
        double rad = Math.toRadians(rotationDegrees);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double qx = px - 0.5, qy = py - 0.5;
        return new double[]{cos * qx + sin * qy + 0.5, -sin * qx + cos * qy + 0.5};
    }
}
