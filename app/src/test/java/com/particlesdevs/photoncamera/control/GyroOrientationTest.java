package com.particlesdevs.photoncamera.control;

import android.hardware.SensorManager;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class GyroOrientationTest {
    @Test public void yawUsesCircularMeanAcrossTheAzimuthWrap() {
        float result = Gyro.circularMeanYaw(List.of(179f, -179f, 180f, -180f));
        assertEquals(180d, Math.abs(result), 0.0001d);
    }

    @Test public void portraitRollAcrossPlusMinus180AveragesNearPlusMinus180() {
        float result = Gyro.circularMeanYaw(List.of(179.8f, -179.9f, 179.9f, -179.7f));
        assertEquals(180d, Math.abs(result), 0.5d);
    }

    @Test public void ringAveragesTheLastTenSamplesAcrossTheWrap() {
        Gyro gyro = new Gyro(mock(SensorManager.class));
        for (int i = 0; i < 25; i++) gyro.recordOrientation(i, i % 2 == 0 ? 179f : -179f, i, 179.5f);
        assertEquals(180d, Math.abs(gyro.getYaw()), 0.01d);
        assertEquals((15 + 24) / 2d, gyro.getPitch(), 1e-4);
        assertEquals(179.5d, Math.abs(gyro.getRoll()), 0.01d);
        assertEquals(24L, gyro.getOrientationSnapshot().timestampNs);
    }

    @Test public void recordingOrientationDoesNotAllocate() throws Exception {
        // Measured on the history itself: inline mocks elsewhere in the run instrument Gyro.
        OrientationHistory history = new OrientationHistory();
        // java.lang.management is not on the Android compile classpath; reach the host JVM's bean reflectively.
        Object bean = Class.forName("java.lang.management.ManagementFactory")
                .getMethod("getThreadMXBean").invoke(null);
        java.lang.reflect.Method allocated;
        try {
            allocated = Class.forName("com.sun.management.ThreadMXBean")
                    .getMethod("getThreadAllocatedBytes", long.class);
        } catch (ClassNotFoundException | NoSuchMethodException unsupported) {
            return;
        }
        long id = Thread.currentThread().getId();
        for (int i = 0; i < 20_000; i++) history.record(i, i, -i, i);
        long before = (long) allocated.invoke(bean, id);
        for (int i = 0; i < 100_000; i++) history.record(i, i * 0.5f, -i, i);
        long bytes = (long) allocated.invoke(bean, id) - before;
        assertTrue("allocated " + bytes + " bytes", bytes < 64 * 1024);
    }

    @Test public void readersSeeConsistentAnglesWhileTheSensorWrites() throws Exception {
        Gyro gyro = new Gyro(mock(SensorManager.class));
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread writer = new Thread(() -> {
            try {
                start.await();
                for (int index = 0; index < 50_000; index++)
                    gyro.recordOrientation(index, index % 2 == 0 ? 179f : -179f, 0f, 0f);
            } catch (Throwable error) {
                failure.compareAndSet(null, error);
            }
        });
        Thread reader = new Thread(() -> {
            try {
                start.await();
                for (int index = 0; index < 50_000; index++) {
                    float yaw = gyro.getYaw();
                    // The first sample alone is 179 degrees; any consistent average stays within 1 of the wrap.
                    if (yaw != 0f && Math.abs(Math.abs(yaw) - 180f) > 1.01f)
                        throw new AssertionError("torn yaw " + yaw);
                }
            } catch (Throwable error) {
                failure.compareAndSet(null, error);
            }
        });
        writer.start();
        reader.start();
        start.countDown();
        writer.join(TimeUnit.SECONDS.toMillis(5));
        reader.join(TimeUnit.SECONDS.toMillis(5));
        assertFalse("orientation writer did not finish", writer.isAlive());
        assertFalse("orientation reader did not finish", reader.isAlive());
        assertNull(failure.get());
    }
}
