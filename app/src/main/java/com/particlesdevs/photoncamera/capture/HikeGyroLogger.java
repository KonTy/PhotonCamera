package com.particlesdevs.photoncamera.capture;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseGyroIntegrator;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseGyroPath;

import java.util.List;

/**
 * Batched low-power gyro logger for hike hyperlapse. Events are delivered from the sensor FIFO in
 * bursts and integrated by their own timestamps, so the CPU can sleep between batches.
 */
final class HikeGyroLogger implements SensorEventListener {
    private static final int RATE_US = 20_000;
    private static final int MAX_LATENCY_US = 10_000_000;

    private final SensorManager manager;
    private final HyperlapseGyroIntegrator integrator;
    private boolean running;

    private HikeGyroLogger(SensorManager manager, long originNs) {
        this.manager = manager;
        // Sign +1 is uncalibrated against Gyro.getRoll; needs live device motion to confirm.
        this.integrator = new HyperlapseGyroIntegrator(originNs, 1d);
    }

    /** Returns null when the device has no gyroscope. */
    static HikeGyroLogger start(Context context, long originNs) {
        SensorManager manager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        Sensor gyro = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if (gyro == null) return null;
        HikeGyroLogger logger = new HikeGyroLogger(manager, originNs);
        logger.running = manager.registerListener(logger, gyro, RATE_US,
                HikeGyroBatching.maxLatencyUs(gyro.getFifoMaxEventCount(), RATE_US, MAX_LATENCY_US));
        return logger.running ? logger : null;
    }

    /** Unregisters (up to one batch of pending events is dropped) and returns the integrated samples. */
    synchronized List<HyperlapseGyroPath.Sample> stop() {
        if (running) {
            manager.unregisterListener(this);
            running = false;
        }
        return integrator.samples();
    }

    /** Samples integrated so far, while the logger keeps running. */
    synchronized List<HyperlapseGyroPath.Sample> snapshot() {
        return new java.util.ArrayList<>(integrator.samples());
    }

    @Override
    public synchronized void onSensorChanged(SensorEvent event) {
        if (running) integrator.onGyro(event.timestamp, event.values[0], event.values[1], event.values[2]);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
