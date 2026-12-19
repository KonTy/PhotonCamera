package com.particlesdevs.photoncamera.capture;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/**
 * Sweep attitude for panorama from the game rotation vector (gyroscope + accelerometer, no
 * magnetometer: a desk of monitors and speakers bent the fused heading by ~11 deg per step).
 * Samples are kept with their sensor timestamps so a frame's pose is read at the frame's own
 * SENSOR_TIMESTAMP (same elapsedRealtimeNanos clock), not at the time the app polled.
 */
public final class PanoramaOrientation implements SensorEventListener {
    private static final int CAPACITY = 512;
    private final long[] times = new long[CAPACITY];
    private final double[] yaw = new double[CAPACITY], pitch = new double[CAPACITY], roll = new double[CAPACITY];
    private final double[] speed = new double[CAPACITY];
    private int head = -1, size;
    private final float[] matrix = new float[9], remapped = new float[9], angles = new float[3];
    private final float[] previous = new float[9];
    private long previousTime;
    private double smoothedSpeed;
    private SensorManager manager;
    private Sensor sensor;

    /** Starts listening; false when the phone has no game rotation vector (caller falls back). */
    public synchronized boolean start(SensorManager sensors) {
        stop();
        if (sensors == null) return false;
        Sensor game = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (game == null) return false;
        manager = sensors;
        sensor = game;
        head = -1;
        size = 0;
        previousTime = 0L;
        smoothedSpeed = 0d;
        return sensors.registerListener(this, game, SensorManager.SENSOR_DELAY_FASTEST);
    }

    public synchronized void stop() {
        if (manager != null && sensor != null) manager.unregisterListener(this, sensor);
        manager = null;
        sensor = null;
    }

    public synchronized boolean active() {
        return sensor != null && size > 0;
    }

    public String sensorName() {
        Sensor s = sensor;
        return s == null ? "none" : s.getName();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values);
        // Same axes as Gyro's orientation snapshot, so guidance and manifests keep their meaning.
        SensorManager.remapCoordinateSystem(matrix, SensorManager.AXIS_X, SensorManager.AXIS_Z, remapped);
        SensorManager.getOrientation(remapped, angles);
        add(event.timestamp, Math.toDegrees(angles[0]), Math.toDegrees(angles[1]), Math.toDegrees(angles[2]),
                matrix);
    }

    synchronized void add(long timestampNs, double yawDeg, double pitchDeg, double rollDeg, float[] rotation) {
        double rate = 0d;
        if (previousTime != 0L && timestampNs > previousTime && rotation != null) {
            // Turn between consecutive attitudes: angle of R_prev^T R.
            double trace = 0d;
            for (int r = 0; r < 3; r++)
                for (int c = 0; c < 3; c++) trace += previous[c * 3 + r] * rotation[c * 3 + r];
            double angle = Math.toDegrees(Math.acos(Math.max(-1d, Math.min(1d, (trace - 1d) / 2d))));
            double dt = (timestampNs - previousTime) * 1e-9d;
            rate = angle / dt;
            double alpha = Math.min(1d, dt / 0.12d);
            smoothedSpeed += alpha * (rate - smoothedSpeed);
        }
        if (rotation != null) System.arraycopy(rotation, 0, previous, 0, 9);
        previousTime = timestampNs;
        head = (head + 1) % CAPACITY;
        times[head] = timestampNs;
        yaw[head] = yawDeg;
        pitch[head] = pitchDeg;
        roll[head] = rollDeg;
        speed[head] = smoothedSpeed;
        size = Math.min(CAPACITY, size + 1);
    }

    public synchronized PanoramaMotion latest() {
        if (size == 0) return null;
        return new PanoramaMotion(Math.max(1L, times[head]), yaw[head], pitch[head], roll[head], speed[head]);
    }

    /** Pose at a sensor timestamp, interpolated; null when the history does not cover it. */
    public synchronized PanoramaMotion at(long timestampNs) {
        if (size == 0) return null;
        int newest = head, oldest = (head - size + 1 + CAPACITY) % CAPACITY;
        if (timestampNs >= times[newest]) {
            return timestampNs - times[newest] < 50_000_000L ? latest() : null;
        }
        if (timestampNs < times[oldest]) return null;
        for (int k = 0; k < size - 1; k++) {
            int b = (newest - k + CAPACITY) % CAPACITY, a = (b - 1 + CAPACITY) % CAPACITY;
            if (times[a] <= timestampNs && timestampNs <= times[b]) {
                double t = times[b] == times[a] ? 0d : (double) (timestampNs - times[a]) / (times[b] - times[a]);
                return new PanoramaMotion(Math.max(1L, timestampNs),
                        yaw[a] + t * PanoramaMotion.wrappedDeltaDegrees(yaw[a], yaw[b]),
                        pitch[a] + t * (pitch[b] - pitch[a]),
                        roll[a] + t * PanoramaMotion.wrappedDeltaDegrees(roll[a], roll[b]),
                        speed[a] + t * (speed[b] - speed[a]));
            }
        }
        return null;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
