package com.particlesdevs.photoncamera.ui.camera;

/** Ownership of a hold-to-record press: only the press that started a recording may stop it on release. */
final class HoldRecordGate {
    private int generation;
    private boolean held;
    private boolean started;

    /** A hold began; returns the token a delayed start must present. */
    synchronized int begin() {
        held = true;
        started = false;
        return ++generation;
    }

    /** True only while the originating press is still down and nothing cancelled it. */
    synchronized boolean mayStart(int token) {
        return held && !started && token == generation;
    }

    synchronized void markStarted(int token) {
        if (mayStart(token)) started = true;
    }

    /** Finger lifted or gesture cancelled. Returns true when this press owns a recording to stop. */
    synchronized boolean release() {
        boolean stop = held && started;
        held = false;
        started = false;
        generation++;
        return stop;
    }

    /** Pause, destroy or mode change: drop any pending start and any ownership. */
    synchronized void cancel() {
        held = false;
        started = false;
        generation++;
    }
}
