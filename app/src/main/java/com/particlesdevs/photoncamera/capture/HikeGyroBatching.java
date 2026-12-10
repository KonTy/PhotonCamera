package com.particlesdevs.photoncamera.capture;

/** Sensor-FIFO aware batching for the hike gyro log. */
final class HikeGyroBatching {
    private HikeGyroBatching() {}

    /**
     * Maximum report latency: the wanted latency, but never more than the FIFO can hold at the
     * sampling rate (a longer value only makes the HAL flush early and wake the CPU anyway).
     * A FIFO of 0 means no hardware batching, so no latency is requested.
     */
    static int maxLatencyUs(int fifoMaxEventCount, int rateUs, int wantedUs) {
        if (fifoMaxEventCount <= 0 || rateUs <= 0 || wantedUs <= 0) return 0;
        long fifoUs = (long) fifoMaxEventCount * rateUs;
        return (int) Math.min(wantedUs, Math.min(fifoUs, Integer.MAX_VALUE));
    }
}
