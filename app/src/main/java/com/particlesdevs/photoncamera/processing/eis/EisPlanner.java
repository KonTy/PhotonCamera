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

        public Config(WarpModel model, int sensorOrientationDeg, int lookaheadFrames, double sigmaSeconds,
                      double fps) {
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

    public EisPlanner(Config cfg) {
        this.cfg = cfg;
        this.guard = new CropGuard(cfg.model);
    }

    public void onGyroDevice(long tNs, double wx, double wy, double wz) {
        double[] c = AxisMap.toCamera(wx, wy, wz, cfg.sensorOrientationDeg);
        gyro.add(tNs, c[0], c[1], c[2]);
        process();
    }

    public void onFrame(FrameInfo info) {
        pending.add(info);
        process();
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
            resolved.add(new Resolved(f, center, rows));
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
        Quat stabilized = cur.center.mul(corr);
        float[] mats = new float[ROW_KNOTS * 9];
        for (int r = 0; r < ROW_KNOTS; r++) {
            double[] m = cur.rows[r].conj().mul(stabilized).matrix();
            for (int i = 0; i < 9; i++) mats[r * 9 + i] = (float) m[i];
        }
        ready.add(new FramePlan(cur.info.timestampNs, corr, mats, util));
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
