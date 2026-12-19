package com.particlesdevs.photoncamera.processing.encoder;

/** Tracks how many decoded timelapse frames are alive at once so the render's memory bound can be asserted and logged. */
final class LiveFrameGauge {
    private int live;
    private int peak;

    void acquire() {
        live++;
        if (live > peak) peak = live;
    }

    void release() {
        if (live == 0) throw new IllegalStateException("No live frame to release");
        live--;
    }

    int live() { return live; }

    int peak() { return peak; }
}
