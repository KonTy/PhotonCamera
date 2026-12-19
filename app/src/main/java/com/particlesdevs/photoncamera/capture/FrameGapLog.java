package com.particlesdevs.photoncamera.capture;

/**
 * Measures gaps between repeating-request frame timestamps while a background job (for example the
 * timelapse encode) runs; "previewFrames" counts camera preview results seen in that window, not movie frames, so one device run shows whether that job starves the camera thread.
 */
public final class FrameGapLog {
    private final long stallNs;
    private boolean active;
    private long lastNs = Long.MIN_VALUE;
    private long maxGapNs;
    private int frames;
    private int stalls;

    public FrameGapLog(long stallNs) {
        this.stallNs = stallNs;
    }

    public synchronized void begin() {
        active = true;
        lastNs = Long.MIN_VALUE;
        maxGapNs = 0;
        frames = 0;
        stalls = 0;
    }

    public synchronized void onFrame(long sensorTimestampNs) {
        if (!active) return;
        if (lastNs != Long.MIN_VALUE && sensorTimestampNs > lastNs) {
            long gap = sensorTimestampNs - lastNs;
            maxGapNs = Math.max(maxGapNs, gap);
            if (gap > stallNs) stalls++;
        }
        lastNs = sensorTimestampNs;
        frames++;
    }

    /** Stops measuring and returns a one-line summary. */
    public synchronized String end() {
        active = false;
        return "previewFrames=" + frames + " maxGapMs=" + maxGapNs / 1_000_000L
                + " stalls(>" + stallNs / 1_000_000L + "ms)=" + stalls;
    }
}
