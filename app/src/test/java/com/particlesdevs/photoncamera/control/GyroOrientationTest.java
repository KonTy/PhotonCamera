package com.particlesdevs.photoncamera.control;

import android.hardware.SensorManager;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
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

    @Test public void yawReadsImmutableSnapshotWhileHistoryQueueMutates()
            throws Exception {
        Gyro gyro = new Gyro(mock(SensorManager.class));
        Field historyField = Gyro.class.getDeclaredField("mYawHistory");
        historyField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Queue<Float> history = (Queue<Float>) historyField.get(gyro);
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread writer = new Thread(() -> {
            try {
                start.await();
                for (int index = 0; index < 50_000; index++) {
                    history.add(index % 2 == 0 ? 179f : -179f);
                    history.poll();
                }
            } catch (Throwable error) {
                failure.compareAndSet(null, error);
            }
        });
        Thread reader = new Thread(() -> {
            try {
                start.await();
                for (int index = 0; index < 50_000; index++) gyro.getYaw();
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
