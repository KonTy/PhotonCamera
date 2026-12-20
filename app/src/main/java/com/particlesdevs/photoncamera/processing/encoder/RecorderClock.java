package com.particlesdevs.photoncamera.processing.encoder;

import android.os.SystemClock;

/** Camera2 SurfaceTexture uses the sensor clock, while MediaRecorder needs CLOCK_MONOTONIC.
 * Sample the suspend offset once per recording; never timestamp delayed frames at render time. */
public final class RecorderClock {
    private RecorderClock() {}

    public static long sensorOffsetNs(boolean realtime) {
        if (!realtime) return 0;
        long before = System.nanoTime();
        long elapsed = SystemClock.elapsedRealtimeNanos();
        long after = System.nanoTime();
        return elapsed - (before + (after - before) / 2);
    }
}
