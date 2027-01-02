package com.particlesdevs.photoncamera.control;

import java.util.Arrays;

/** Thread-safe, allocation-free moving average of the recent device orientation, in degrees. */
final class OrientationHistory {
    private static final int SIZE = 10;

    private final float[] yaws = new float[SIZE];
    private final float[] pitches = new float[SIZE];
    private final float[] rolls = new float[SIZE];
    private int count, next;
    private long timestampNs;
    private float yaw, pitch, roll;

    synchronized void record(long sampleNs, float sampleYaw, float samplePitch, float sampleRoll) {
        yaws[next] = sampleYaw;
        pitches[next] = samplePitch;
        rolls[next] = sampleRoll;
        next = (next + 1) % SIZE;
        if (count < SIZE) count++;
        float pitchSum = 0f;
        for (int i = 0; i < count; i++) pitchSum += pitches[i];
        timestampNs = sampleNs;
        yaw = circularMeanDegrees(yaws, count);
        pitch = pitchSum / count;
        // Roll wraps at +-180 when the phone is upright (portrait).
        roll = circularMeanDegrees(rolls, count);
    }

    synchronized void clear() {
        Arrays.fill(yaws, 0f);
        Arrays.fill(pitches, 0f);
        Arrays.fill(rolls, 0f);
        count = next = 0;
        timestampNs = 0;
        yaw = pitch = roll = 0f;
    }

    synchronized float yaw() {
        return yaw;
    }

    synchronized float pitch() {
        return pitch;
    }

    synchronized float roll() {
        return roll;
    }

    synchronized long timestampNs() {
        return timestampNs;
    }

    synchronized Gyro.OrientationSnapshot snapshot() {
        return new Gyro.OrientationSnapshot(timestampNs, yaw, pitch, roll);
    }

    private static float circularMeanDegrees(float[] values, int count) {
        double sine = 0d;
        double cosine = 0d;
        int used = 0;
        for (int i = 0; i < count; i++) {
            float value = values[i];
            if (!Float.isFinite(value)) continue;
            double radians = Math.toRadians(value);
            sine += Math.sin(radians);
            cosine += Math.cos(radians);
            used++;
        }
        return used == 0 ? 0f : (float) Math.toDegrees(Math.atan2(sine, cosine));
    }
}
