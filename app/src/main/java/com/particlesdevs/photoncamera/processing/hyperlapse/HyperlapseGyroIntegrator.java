package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.util.ArrayList;
import java.util.List;

/**
 * Integrates timestamped gyro rate about the optical axis into a roll path. Events carry sensor
 * timestamps, so batched (late) delivery from the sensor FIFO yields the same path as live delivery.
 */
public final class HyperlapseGyroIntegrator {
    /** Gaps longer than this are treated as sensor stalls and not integrated across. */
    static final long MAX_GAP_NS = 2_000_000_000L;
    /** Roll samples are kept at most this often so a multi-hour hike stays small. */
    static final long MIN_SPACING_US = 100_000L;

    private final long originNs;
    private final double sign;
    private long lastNs = Long.MIN_VALUE;
    private double lastRate;
    private double roll;
    private double yaw;
    private double pitch;
    private double lastYawRate;
    private double lastPitchRate;
    private long lastKeptUs = Long.MIN_VALUE;
    private final List<HyperlapseGyroPath.Sample> samples = new ArrayList<>();

    /** sign is +1 or -1 and maps the device axis to the Gyro.getRoll convention (calibrated on device). */
    public HyperlapseGyroIntegrator(long originNs, double sign) {
        this.originNs = originNs;
        this.sign = sign < 0 ? -1d : 1d;
    }

    public void onGyro(long timestampNs, double rateRadPerSecAboutAxis) {
        onGyro(timestampNs, 0d, 0d, rateRadPerSecAboutAxis);
    }

    /** Three-axis form: yaw about the vertical image axis, pitch about the horizontal, roll about the optical axis. */
    public void onGyro(long timestampNs, double pitchRate, double yawRate, double rollRate) {
        double rateRadPerSecAboutAxis = rollRate;
        if (timestampNs < originNs || (lastNs != Long.MIN_VALUE && timestampNs <= lastNs)) return;
        double rate = sign * rateRadPerSecAboutAxis;
        if (lastNs != Long.MIN_VALUE && timestampNs - lastNs <= MAX_GAP_NS) {
            double dt = (timestampNs - lastNs) * 1e-9;
            roll += 0.5 * (rate + lastRate) * dt;
            yaw += 0.5 * (sign * yawRate + lastYawRate) * dt;
            pitch += 0.5 * (sign * pitchRate + lastPitchRate) * dt;
        }
        lastNs = timestampNs;
        lastRate = rate;
        lastYawRate = sign * yawRate;
        lastPitchRate = sign * pitchRate;
        long us = (timestampNs - originNs) / 1000L;
        if (lastKeptUs == Long.MIN_VALUE || us - lastKeptUs >= MIN_SPACING_US) {
            samples.add(new HyperlapseGyroPath.Sample(us, roll, yaw, pitch));
            lastKeptUs = us;
        }
    }

    public List<HyperlapseGyroPath.Sample> samples() {
        return List.copyOf(samples);
    }
}
