package com.particlesdevs.photoncamera.processing.eis;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns the gyro stream and per-frame capture metadata into per-frame warp rotations.
 *
 * <p>Frames are delayed by {@code lookaheadFrames} so the smoother can see the camera's
 * future path. Each emitted plan carries one output-ray -> source-ray rotation per row
 * knot (rolling-shutter correction) whose frame-level part is guaranteed by
 * {@link CropGuard} to keep the output inside the source.
 */
public final class EisPlanner {
    public static final int ROW_KNOTS = 17;

    public static final class Config {
        public final WarpModel model;
        public final int sensorOrientationDeg;
        public final int lookaheadFrames;
        /** Gaussian smoothing sigma in seconds. */
        public final double sigmaSeconds;
        public final double fps;
        /** Counter-rotate the frame about the optical axis to keep the horizon level. */
        public final boolean horizonLock;

        public Config(WarpModel model, int sensorOrientationDeg, int lookaheadFrames, double sigmaSeconds,
                      double fps) {
            this(model, sensorOrientationDeg, lookaheadFrames, sigmaSeconds, fps, false);
        }

        public Config(WarpModel model, int sensorOrientationDeg, int lookaheadFrames, double sigmaSeconds,
                      double fps, boolean horizonLock) {
            this.horizonLock = horizonLock;
            this.model = model;
            this.sensorOrientationDeg = sensorOrientationDeg;
            this.lookaheadFrames = Math.max(0, lookaheadFrames);
            this.sigmaSeconds = sigmaSeconds;
            this.fps = fps;
        }
    }

    /** Capture metadata of one camera frame. */
    public static final class FrameInfo {
        public final long timestampNs;
        public final long exposureNs;
        /** SENSOR_ROLLING_SHUTTER_SKEW; <= 0 or implausible means unknown. */
        public final long skewNs;

        public FrameInfo(long timestampNs, long exposureNs, long skewNs) {
            this.timestampNs = timestampNs;
            this.exposureNs = exposureNs;
            this.skewNs = skewNs;
        }
    }

    public static final class FramePlan {
        public final long timestampNs;
        /** Frame-level stabilising rotation (output ray -> source ray at frame centre). */
        public final Quat correction;
        /** ROW_KNOTS row-major 3x3 matrices, top to bottom. */
        public final float[] rowMatrices;
        /** Fraction of the available crop leash that was used (0..1). */
        public final double utilization;

        FramePlan(long timestampNs, Quat correction, float[] rowMatrices, double utilization) {
            this.timestampNs = timestampNs;
            this.correction = correction;
            this.rowMatrices = rowMatrices;
            this.utilization = utilization;
        }
    }

    private static final class Resolved {
        final FrameInfo info;
        final Quat center;
        final Quat[] rows;
        /** Gravity "up" in the gyro world frame when this frame was resolved, or null. */
        double[] up;

        Resolved(FrameInfo info, Quat center, Quat[] rows) {
            this.info = info;
            this.center = center;
            this.rows = rows;
        }
    }

    private final Config cfg;
    private final CropGuard guard;
    private final GyroIntegrator gyro = new GyroIntegrator();
    private final ArrayList<FrameInfo> pending = new ArrayList<>();
    private final ArrayList<Resolved> resolved = new ArrayList<>();
    private final ArrayList<FramePlan> ready = new ArrayList<>();
    /** Index within {@link #resolved} of the next frame to emit. */
    private int nextEmit;
    private Quat lastKnown = Quat.IDENTITY;
    private boolean flushing;
    private double[] upWorld;
    private long lastAccelNs;
    private double rollState;
    private double uprightAxis = Double.NaN;
    /** Time constant of the gravity low-pass, seconds. */
    static final double GRAVITY_TAU_S = 1.5;
    /** Per-frame easing of the roll correction toward level. */
    static final double ROLL_EASE = 0.12;

    public EisPlanner(Config cfg) {
        this.cfg = cfg;
        this.guard = new CropGuard(cfg.model);
    }

    public void onGyroDevice(long tNs, double wx, double wy, double wz) {
        double[] c = AxisMap.toCamera(wx, wy, wz, cfg.sensorOrientationDeg);
        gyro.add(tNs, c[0], c[1], c[2]);
        process();
    }

    /** Accelerometer sample in Android device axes (m/s^2); only used for Horizon lock. */
    public void onAccelDevice(long tNs, double ax, double ay, double az) {
        if (!cfg.horizonLock || gyro.isEmpty()) return;
        double mag = Math.sqrt(ax * ax + ay * ay + az * az);
        if (Math.abs(mag - 9.81) > 1.5) return;
        Quat q = gyro.orientationAt(tNs);
        if (q == null) q = gyro.latest();
        double[] c = AxisMap.toCamera(ax / mag, ay / mag, az / mag, cfg.sensorOrientationDeg);
        double[] w = q.rotate(c[0], c[1], c[2]);
        if (upWorld == null) {
            upWorld = w;
        } else {
            double a = Math.min(1.0, (tNs - lastAccelNs) * 1e-9 / GRAVITY_TAU_S);
            double x = upWorld[0] + a * (w[0] - upWorld[0]);
            double y = upWorld[1] + a * (w[1] - upWorld[1]);
            double z = upWorld[2] + a * (w[2] - upWorld[2]);
            double n = Math.sqrt(x * x + y * y + z * z);
            if (n > 1e-6) upWorld = new double[]{x / n, y / n, z / n};
        }
        lastAccelNs = tNs;
    }

    public void onFrame(FrameInfo info) {
        pending.add(info);
        int maxPending = Math.max(16, 4 * cfg.lookaheadFrames);
        while (pending.size() > maxPending) {
            FrameInfo f = pending.remove(0);
            Quat[] rows = new Quat[ROW_KNOTS];
            java.util.Arrays.fill(rows, lastKnown);
            Resolved r = new Resolved(f, lastKnown, rows);
            r.up = upWorld;
            resolved.add(r);
        }
        process();
    }

    /** Zero-lookahead causal plan for direct single-pass GPU warping (e.g. 8K60). */
    public FramePlan planImmediate(long timestampNs, long exposureNs, long skewNs) {
        FrameInfo f = new FrameInfo(timestampNs, exposureNs, skewNs);
        Quat[] rows = new Quat[ROW_KNOTS];
        for (int k = 0; k < ROW_KNOTS; k++) {
            long t = rowTimeNs(f, (double) k / (ROW_KNOTS - 1));
            rows[k] = orientation(gyro.isEmpty() ? t : Math.min(t, gyro.lastTimeNs()));
        }
        long mid = rowTimeNs(f, 0.5);
        Quat center = orientation(gyro.isEmpty() ? mid : Math.min(mid, gyro.lastTimeNs()));
        Resolved r = new Resolved(f, center, rows);
        r.up = upWorld;
        resolved.add(r);
        emit(nextEmit++);
        prune();
        return ready.remove(ready.size() - 1);
    }

    /** Plans that became ready since the last call. */
    public List<FramePlan> takeReady() {
        List<FramePlan> out = new ArrayList<>(ready);
        ready.clear();
        return out;
    }

    /** Emits everything still held back, using the data available (end of recording). */
    public List<FramePlan> flush() {
        flushing = true;
        process();
        return takeReady();
    }

    public int heldFrames() {
        return pending.size() + resolved.size() - nextEmit;
    }

    private long skewOf(FrameInfo f) {
        long frameNs = (long) (1e9 / cfg.fps);
        return f.skewNs > 0 && f.skewNs <= frameNs ? f.skewNs : 0;
    }

    private long rowTimeNs(FrameInfo f, double rowFraction) {
        return f.timestampNs + f.exposureNs / 2 + (long) (rowFraction * skewOf(f));
    }

    private void process() {
        while (!pending.isEmpty()) {
            FrameInfo f = pending.get(0);
            long last = rowTimeNs(f, 1.0);
            if (!flushing && (gyro.isEmpty() || gyro.lastTimeNs() < last)) break;
            if (gyro.isEmpty()) {
                lastKnown = Quat.IDENTITY;
            }
            pending.remove(0);
            Quat[] rows = new Quat[ROW_KNOTS];
            for (int k = 0; k < ROW_KNOTS; k++) {
                rows[k] = orientation(rowTimeNs(f, (double) k / (ROW_KNOTS - 1)));
            }
            Quat center = orientation(rowTimeNs(f, 0.5));
            Resolved r = new Resolved(f, center, rows);
            r.up = upWorld;
            resolved.add(r);
        }
        int lookahead = cfg.lookaheadFrames;
        while (nextEmit < resolved.size() && (flushing || nextEmit + lookahead < resolved.size())) {
            emit(nextEmit++);
        }
        prune();
    }

    private Quat orientation(long tNs) {
        if (gyro.isEmpty()) return lastKnown;
        Quat q = gyro.orientationAt(tNs);
        if (q == null) q = tNs < gyro.firstTimeNs() ? gyro.orientationAt(gyro.firstTimeNs()) : gyro.latest();
        lastKnown = q;
        return q;
    }

    private void prune() {
        // Preview can be paused while the recording sensor continues delivering samples.
        if (pending.isEmpty() && !gyro.isEmpty())
            gyro.pruneBefore(gyro.lastTimeNs() - 2_000_000_000L);
        int keep = (int) Math.ceil(3 * cfg.sigmaSeconds * cfg.fps) + 2;
        int drop = nextEmit - keep;
        if (drop > 0) {
            resolved.subList(0, drop).clear();
            nextEmit -= drop;
        }
        if (nextEmit > 0 && !gyro.isEmpty()) {
            Resolved oldest = resolved.get(0);
            gyro.pruneBefore(rowTimeNs(oldest.info, 0.0));
        }
    }

    private void emit(int index) {
        Resolved cur = resolved.get(index);
        double sigma = Math.max(0.5, cfg.sigmaSeconds * cfg.fps);
        double[] avg = average(index, sigma);
        double util = 0;
        for (int pass = 0; pass < 2; pass++) {
            double scale = guard.maxScale(avg);
            util = Math.min(1.0, 1.0 / Math.max(scale, 1e-9));
            if (util <= 0.6) break;
            sigma *= Math.max(0.2, 1.0 - (util - 0.6) / 0.4 * 0.8);
            avg = average(index, sigma);
        }
        double k = Math.min(1.0, 0.98 * guard.maxScale(avg));
        Quat corr = Quat.exp(avg[0] * k, avg[1] * k, avg[2] * k);
        if (cfg.horizonLock && cur.up != null) {
            Quat level = cur.center.mul(corr);
            double[] up = level.conj().rotate(cur.up[0], cur.up[1], cur.up[2]);
            double target = rollState;
            if (up[0] * up[0] + up[1] * up[1] >= 0.04) {
                double angle = Math.atan2(up[0], -up[1]);
                // Anchor portrait and reverse landscape to their own upright direction.
                if (Double.isNaN(uprightAxis)) uprightAxis = Math.rint(angle / (Math.PI / 2)) * (Math.PI / 2);
                target += Math.IEEEremainder(angle - uprightAxis - rollState, 2 * Math.PI);
            }
            double want = rollState + ROLL_EASE * (target - rollState);
            // A 30% step back at the crop limit caused a recurring roll sawtooth.
            // Find the actual safe angle instead, keeping the gyro correction intact.
            double lo = 0, hi = 1;
            if (fitsRoll(corr, want)) lo = 1;
            else for (int i = 0; i < 14; i++) {
                double mid = (lo + hi) * 0.5;
                if (fitsRoll(corr, want * mid)) lo = mid;
                else hi = mid;
            }
            rollState = want * lo;
            corr = corr.mul(Quat.exp(0, 0, rollState));
        }
        Quat stabilized = cur.center.mul(corr);
        float[] mats = new float[ROW_KNOTS * 9];
        for (int r = 0; r < ROW_KNOTS; r++) {
            double[] m = cur.rows[r].conj().mul(stabilized).matrix();
            for (int i = 0; i < 9; i++) mats[r * 9 + i] = (float) m[i];
        }
        ready.add(new FramePlan(cur.info.timestampNs, corr, mats, util));
    }

    private boolean fitsRoll(Quat correction, double roll) {
        return cfg.model.coversOutput(correction.mul(Quat.exp(0, 0, roll)).matrix(), CropGuard.MARGIN);
    }

    /** Gaussian-weighted mean, in the tangent space at frame {@code index}, of the camera path. */
    private double[] average(int index, double sigmaFrames) {
        int past = (int) Math.ceil(3 * sigmaFrames);
        int from = Math.max(0, index - past);
        int to = Math.min(resolved.size() - 1, index + cfg.lookaheadFrames);
        Quat inv = resolved.get(index).center.conj();
        double sx = 0, sy = 0, sz = 0, sw = 0;
        for (int j = from; j <= to; j++) {
            double d = j - index;
            double w = Math.exp(-0.5 * d * d / (sigmaFrames * sigmaFrames));
            double[] v = inv.mul(resolved.get(j).center).log();
            sx += w * v[0];
            sy += w * v[1];
            sz += w * v[2];
            sw += w;
        }
        return new double[]{sx / sw, sy / sw, sz / sw};
    }
}
