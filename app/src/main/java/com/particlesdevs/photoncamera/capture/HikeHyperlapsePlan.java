package com.particlesdevs.photoncamera.capture;

/**
 * Power plan for a long, battery-saving hike hyperlapse: from the real-time length of the hike and
 * the wanted output length it picks the capture interval, decides whether the sensor streams at a
 * low frame rate (short intervals) or the camera idles between stills (long intervals), and sizes
 * the gyro log. Pure arithmetic so it is host-testable; capture and render consume the result.
 */
public final class HikeHyperlapsePlan {
    public enum Strategy {
        /** Sensor streams at {@link #sensorFps}, screen off, encoder fed only every Nth frame. */
        LOW_FPS_STREAM,
        /** Camera is closed or idle between shots; only the batched gyro log runs. */
        IDLE_BETWEEN_SHOTS
    }

    public static final long IDLE_THRESHOLD_MS = 3_000L;
    public static final int DEFAULT_OUTPUT_FPS = 30;
    public static final long DEFAULT_OUTPUT_SECONDS = 120L;
    public static final long MIN_INTERVAL_MS = 100L;
    /** Gyro samples at 50 Hz, 16 bytes each (timestamp + 3 floats), batched by the sensor hub. */
    public static final int GYRO_HZ = 50, GYRO_BYTES_PER_SAMPLE = 16;

    public final long hikeMillis;
    public final int outputFps;
    public final long outputFrames;
    public final long intervalMillis;
    public final Strategy strategy;
    /** Sensor fps for {@link Strategy#LOW_FPS_STREAM} (AE range = outputFps / speed); 0 when idle. */
    public final int sensorFps;
    public final double speed;
    public final long shots;
    public final long gyroBytes;

    private HikeHyperlapsePlan(long hikeMillis, int outputFps, long outputFrames, long intervalMillis) {
        this.hikeMillis = hikeMillis;
        this.outputFps = outputFps;
        this.outputFrames = outputFrames;
        this.intervalMillis = intervalMillis;
        this.speed = hikeMillis / 1000.0 / (outputFrames / (double) outputFps);
        this.strategy = intervalMillis >= IDLE_THRESHOLD_MS ? Strategy.IDLE_BETWEEN_SHOTS : Strategy.LOW_FPS_STREAM;
        this.sensorFps = strategy == Strategy.LOW_FPS_STREAM
                ? (int) Math.max(1, Math.round(1000.0 / intervalMillis)) : 0;
        this.shots = Math.max(2, hikeMillis / intervalMillis + 1);
        this.gyroBytes = hikeMillis / 1000L * GYRO_HZ * GYRO_BYTES_PER_SAMPLE;
    }

    /** The user chose the hike length and the output length; the interval follows. */
    public static HikeHyperlapsePlan forOutputLength(long hikeMillis, long outputSeconds, int outputFps) {
        if (hikeMillis <= 0 || outputSeconds <= 0 || outputFps <= 0 || outputFps > 120)
            throw new IllegalArgumentException("Invalid hike hyperlapse request");
        long frames = Math.max(2, outputSeconds * outputFps);
        long interval = Math.max(MIN_INTERVAL_MS, hikeMillis / frames);
        return new HikeHyperlapsePlan(hikeMillis, outputFps, frames, interval);
    }

    /** The user chose the interval; the output length follows. */
    public static HikeHyperlapsePlan forInterval(long hikeMillis, long intervalMillis, int outputFps) {
        if (hikeMillis <= 0 || intervalMillis < MIN_INTERVAL_MS || outputFps <= 0 || outputFps > 120)
            throw new IllegalArgumentException("Invalid hike hyperlapse request");
        long frames = Math.max(2, hikeMillis / intervalMillis + 1);
        return new HikeHyperlapsePlan(hikeMillis, outputFps, frames, intervalMillis);
    }

    /** Sensible default: 2-hour hike into a 2-minute 30 fps clip (a shot about every 2 s). */
    public static HikeHyperlapsePlan defaults(long hikeMillis) {
        return forOutputLength(hikeMillis, DEFAULT_OUTPUT_SECONDS, DEFAULT_OUTPUT_FPS);
    }
}
