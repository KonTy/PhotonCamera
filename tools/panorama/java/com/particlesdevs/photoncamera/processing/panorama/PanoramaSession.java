package com.particlesdevs.photoncamera.processing.panorama;

import java.util.concurrent.atomic.AtomicBoolean;

/** Thread-safe capture/stitch state machine with monotonic progress and cooperative cancel. */
public final class PanoramaSession {
    public enum State { IDLE, ARMED, CAPTURING, STITCHING, DONE, CANCELLED, FAILED }

    public static final class CancelledException extends RuntimeException {}

    private final AtomicBoolean cancelFlag = new AtomicBoolean();
    private State state = State.IDLE;
    private int frames;
    private int expected;
    private double progress;
    private static final double CAPTURE_WEIGHT = 0.25;

    public PanoramaSession(int expectedFrames) { expected = Math.max(1, expectedFrames); }

    public synchronized State state() { return state; }
    public synchronized double progress() { return state == State.DONE ? 1.0 : progress; }
    public boolean isCancelled() { return cancelFlag.get(); }
    public void checkCancel() { if (cancelFlag.get()) throw new CancelledException(); }

    public synchronized void arm() { require(state == State.IDLE); state = State.ARMED; }

    public synchronized void frameCaptured() {
        if (state == State.ARMED) state = State.CAPTURING;
        require(state == State.CAPTURING);
        frames++;
        expected = Math.max(expected, frames);
        progress = Math.max(progress, CAPTURE_WEIGHT * frames / expected);
    }

    public synchronized void finishCapture(int minFrames) {
        require(state == State.CAPTURING && frames >= minFrames);
        progress = Math.max(progress, CAPTURE_WEIGHT);
        state = State.STITCHING;
    }

    /** Worker: overall stitch progress in [0,1] mapped into [0.25, 0.999]. */
    public synchronized void stitchProgress(double frac) {
        require(state == State.STITCHING);
        double p = CAPTURE_WEIGHT + (0.999 - CAPTURE_WEIGHT) * Math.min(Math.max(frac, 0), 1);
        progress = Math.max(progress, p);
    }

    public synchronized void cancel() {
        if (state == State.IDLE || state == State.DONE || state == State.CANCELLED || state == State.FAILED) return;
        cancelFlag.set(true);
        if (state == State.ARMED || state == State.CAPTURING) state = State.CANCELLED;
    }

    public synchronized void acknowledgeCancel() {
        if (state == State.STITCHING && cancelFlag.get()) state = State.CANCELLED;
    }

    public synchronized void complete() {
        require(state == State.STITCHING);
        state = cancelFlag.get() ? State.CANCELLED : State.DONE;
    }

    public synchronized void fail() { require(state == State.CAPTURING || state == State.STITCHING); state = State.FAILED; }

    private static void require(boolean ok) { if (!ok) throw new IllegalStateException(); }
}
