package com.particlesdevs.photoncamera.processing.eis;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class EisPlannerTest {
    private static final int W = 3840, H = 2160;
    private static final double F = 2760.0;
    private static final double FPS = 30.0;
    private static final long FRAME_NS = (long) (1e9 / FPS);
    private static final long GYRO_NS = 2_500_000L;
    private static final long EXPOSURE_NS = 8_000_000L;
    private static final long SKEW_NS = 15_000_000L;

    private interface Path {
        /** Camera orientation (camera-to-world) at time t seconds. */
        Quat at(double t);
    }

    private static EisPlanner.Config config(double crop, int lookahead) {
        WarpModel m = new WarpModel(W, H, F, F, W / 2.0, H / 2.0, WarpModel.zoomForCrop(crop));
        return new EisPlanner.Config(m, 90, lookahead, 0.15, FPS);
    }

    /** Runs the planner over a synthetic recording and returns frame i's plan. */
    private static List<EisPlanner.FramePlan> run(Path path, EisPlanner.Config cfg, double seconds) {
        EisPlanner planner = new EisPlanner(cfg);
        List<EisPlanner.FramePlan> plans = new ArrayList<>();
        long t0 = 1_000_000_000L;
        long end = t0 + (long) (seconds * 1e9);
        long nextFrame = t0;
        for (long t = t0; t <= end; t += GYRO_NS) {
            double ts = (t - t0) * 1e-9;
            double dt = 1e-4;
            Quat a = path.at(ts), b = path.at(ts + dt);
            double[] w = a.conj().mul(b).log();
            double[] dev = AxisMap.toDevice(w[0] / dt, w[1] / dt, w[2] / dt, cfg.sensorOrientationDeg);
            planner.onGyroDevice(t, dev[0], dev[1], dev[2]);
            // The frame's end-of-readout must be covered by gyro before it is delivered.
            while (nextFrame + EXPOSURE_NS / 2 + SKEW_NS <= t) {
                planner.onFrame(new EisPlanner.FrameInfo(nextFrame, EXPOSURE_NS, SKEW_NS));
                nextFrame += FRAME_NS;
            }
            plans.addAll(planner.takeReady());
        }
        plans.addAll(planner.flush());
        return plans;
    }

    @Test public void handheldMicroJitterIsSuppressedWithReal4kRingAndPreviewLatency() {
        Path shake = t -> Quat.exp(0.001 * Math.sin(2 * Math.PI * 8 * t),
                0.002 * Math.sin(2 * Math.PI * 9 * t), 0.001 * Math.sin(2 * Math.PI * 7 * t));
        for (int delay : new int[]{0, EisGlRenderer.lookaheadFor(W, H, FPS, 256L << 20)}) {
            List<EisPlanner.FramePlan> plans = run(shake, config(0.15, delay), 4.0);
            Quat[] raw = new Quat[80], corrected = new Quat[80];
            for (int i = 0; i < raw.length; i++) {
                var plan = plans.get(i + 20);
                raw[i] = shake.at((plan.timestampNs - 1_000_000_000L + (EXPOSURE_NS + SKEW_NS) / 2) * 1e-9);
                corrected[i] = raw[i].mul(plan.correction);
            }
            double ratio = rmsSecondDifference(raw) / rmsSecondDifference(corrected);
            assertTrue("delay=" + delay + " reduction=" + ratio, ratio > (delay == 0 ? 4 : 10));
        }
    }

    private static Path running(final double panDegPerSec) {
        return t -> {
            double pitch = Math.toRadians(1.5) * Math.sin(2 * Math.PI * 2.5 * t);
            double roll = Math.toRadians(1.0) * Math.sin(2 * Math.PI * 2.5 * t + 1.0);
            double yaw = Math.toRadians(1.0) * Math.sin(2 * Math.PI * 1.0 * t)
                    + Math.toRadians(panDegPerSec) * t;
            return Quat.exp(0, yaw, 0).mul(Quat.exp(pitch, 0, 0)).mul(Quat.exp(0, 0, roll));
        };
    }

    private static double rmsSecondDifference(Quat[] q) {
        double sum = 0;
        int n = 0;
        for (int i = 1; i + 1 < q.length; i++) {
            double[] a = q[i - 1].conj().mul(q[i]).log();
            double[] b = q[i].conj().mul(q[i + 1]).log();
            double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
            sum += dx * dx + dy * dy + dz * dz;
            n++;
        }
        return Math.sqrt(sum / n);
    }

    @Test
    public void runningShakeIsReducedAtLeastFiveTimesWhilePanIsFollowed() {
        EisPlanner.Config cfg = config(0.2, 9);
        Path path = running(10);
        List<EisPlanner.FramePlan> plans = run(path, cfg, 6.0);
        long t0 = 1_000_000_000L;
        int n = plans.size();
        Quat[] raw = new Quat[n], out = new Quat[n];
        for (int i = 0; i < n; i++) {
            double t = (plans.get(i).timestampNs - t0 + EXPOSURE_NS / 2 + SKEW_NS / 2) * 1e-9;
            raw[i] = path.at(t);
            out[i] = raw[i].mul(plans.get(i).correction);
        }
        // Skip start/end transients where the window is one-sided.
        Quat[] rawMid = java.util.Arrays.copyOfRange(raw, 30, n - 30);
        Quat[] outMid = java.util.Arrays.copyOfRange(out, 30, n - 30);
        double ratio = rmsSecondDifference(rawMid) / rmsSecondDifference(outMid);
        assertTrue("jitter reduction " + ratio, ratio >= 5.0);

        // The deliberate pan (10 deg/s) must still be followed.
        double[] d = outMid[0].conj().mul(outMid[outMid.length - 1]).log();
        double seconds = (outMid.length - 1) / FPS;
        double yawRate = Math.toDegrees(d[1]) / seconds;
        assertEquals(10.0, yawRate, 1.5);
    }

    @Test
    public void outputNeverExposesBordersEvenForViolentMotion() {
        EisPlanner.Config cfg = config(0.1, 5);
        Path violent = t -> Quat.exp(
                Math.toRadians(12) * Math.sin(2 * Math.PI * 3.0 * t),
                Math.toRadians(20) * Math.sin(2 * Math.PI * 1.3 * t),
                Math.toRadians(8) * Math.sin(2 * Math.PI * 2.1 * t));
        List<EisPlanner.FramePlan> plans = run(violent, cfg, 5.0);
        assertTrue(plans.size() > 100);
        for (EisPlanner.FramePlan p : plans) {
            assertTrue("frame-level correction exposes border",
                    cfg.model.coversOutput(p.correction.matrix(), CropGuard.MARGIN * 0.999));
            assertTrue(p.utilization >= 0 && p.utilization <= 1.0);
        }
    }

    @Test
    public void plansAreDelayedByLookaheadAndFlushedAtTheEnd() {
        EisPlanner.Config cfg = config(0.15, 6);
        EisPlanner planner = new EisPlanner(cfg);
        long t0 = 5_000_000_000L;
        for (int i = 0; i < 400; i++) planner.onGyroDevice(t0 + i * GYRO_NS, 0, 0, 0);
        int delivered = 0;
        for (int i = 0; i < 10; i++) {
            planner.onFrame(new EisPlanner.FrameInfo(t0 + i * FRAME_NS, EXPOSURE_NS, SKEW_NS));
            delivered += planner.takeReady().size();
        }
        assertEquals(10 - 6, delivered);
        assertEquals(6, planner.flush().size());
        assertEquals(0, planner.heldFrames());
    }

    @Test
    public void frameWaitsForGyroCoverageBeforeBeingResolved() {
        EisPlanner planner = new EisPlanner(config(0.15, 0));
        long t0 = 7_000_000_000L;
        planner.onGyroDevice(t0, 0, 0, 0);
        planner.onFrame(new EisPlanner.FrameInfo(t0, EXPOSURE_NS, SKEW_NS));
        assertTrue(planner.takeReady().isEmpty());
        planner.onGyroDevice(t0 + 40_000_000L, 0, 0, 0);
        assertEquals(1, planner.takeReady().size());
    }

    @Test
    public void rollingShutterRowsDifferByRateTimesSkew() {
        EisPlanner.Config cfg = config(0.15, 0);
        final double rate = Math.toRadians(30); // yaw rate rad/s
        Path yaw = t -> Quat.exp(0, rate * t, 0);
        List<EisPlanner.FramePlan> plans = run(yaw, cfg, 1.0);
        EisPlanner.FramePlan p = plans.get(plans.size() / 2);
        double[] top = new double[9], bottom = new double[9];
        for (int i = 0; i < 9; i++) {
            top[i] = p.rowMatrices[i];
            bottom[i] = p.rowMatrices[(EisPlanner.ROW_KNOTS - 1) * 9 + i];
        }
        // Rotation between the first and last row matrices is rate * skew.
        double trace = 0;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) trace += top[j * 3 + i] * bottom[j * 3 + i];
        }
        double angle = Math.acos(Math.max(-1, Math.min(1, (trace - 1) / 2)));
        assertEquals(rate * SKEW_NS * 1e-9, angle, 2e-4);
    }

    @Test
    public void stationaryCameraGetsIdentityCorrection() {
        List<EisPlanner.FramePlan> plans = run(t -> Quat.IDENTITY, config(0.15, 5), 2.0);
        for (EisPlanner.FramePlan p : plans) assertEquals(0.0, p.correction.angle(), 1e-6);
    }

    /** Holds a static camera rolled by {@code rollDeg} and returns the last plan's roll correction. */
    private static double heldRollCorrection(double rollDeg, boolean lock, WarpModel[] modelOut) {
        WarpModel m = new WarpModel(W, H, F, F, W / 2.0, H / 2.0, WarpModel.zoomForCrop(0.15));
        modelOut[0] = m;
        EisPlanner planner = new EisPlanner(new EisPlanner.Config(m, 90, 4, 0.15, FPS, lock));
        Quat pose = Quat.exp(0, 0, Math.toRadians(rollDeg));
        double[] up = pose.conj().rotate(0, -1, 0);
        double[] dev = AxisMap.toDevice(up[0] * 9.81, up[1] * 9.81, up[2] * 9.81, 90);
        long t0 = 1_000_000_000L, nextFrame = t0;
        List<EisPlanner.FramePlan> plans = new ArrayList<>();
        for (long t = t0; t <= t0 + 6_000_000_000L; t += GYRO_NS) {
            planner.onGyroDevice(t, 0, 0, 0);
            planner.onAccelDevice(t, dev[0], dev[1], dev[2]);
            while (nextFrame + EXPOSURE_NS / 2 + SKEW_NS <= t) {
                planner.onFrame(new EisPlanner.FrameInfo(nextFrame, EXPOSURE_NS, SKEW_NS));
                nextFrame += FRAME_NS;
            }
            plans.addAll(planner.takeReady());
        }
        assertTrue(plans.size() > 100);
        double end = plans.get(plans.size() - 1).correction.log()[2];
        for (int i = plans.size() - 45; i < plans.size(); i++)
            assertEquals("stationary tilt must not oscillate at crop limit", end,
                    plans.get(i).correction.log()[2], Math.toRadians(0.01));
        return plans.get(plans.size() - 1).correction.log()[2];
    }

    @Test
    public void horizonUsesNearestUprightAxisInPortraitAndReverseLandscape() {
        for (double tilt : new double[]{93, -87, 183})
            assertEquals(-Math.toRadians(3), heldRollCorrection(tilt, true, new WarpModel[1]), 0.001);
    }

    @Test
    public void horizonLockCounterRotatesATiltedStillCamera() {
        WarpModel[] m = new WarpModel[1];
        assertEquals(0.0, heldRollCorrection(3, false, m), 1e-3);
        double corr = heldRollCorrection(3, true, m);
        assertEquals(-Math.toRadians(3), corr, Math.toRadians(0.7));
    }

    @Test
    public void horizonLockNeverExposesBordersWhenTheTiltExceedsTheCropMargin() {
        WarpModel[] m = new WarpModel[1];
        double corr = heldRollCorrection(40, true, m);
        assertTrue(Math.abs(corr) > Math.toRadians(1));
        assertTrue(Math.abs(corr) < Math.toRadians(40));
        assertTrue(m[0].coversOutput(Quat.exp(0, 0, corr).matrix(), CropGuard.MARGIN));
    }
}
