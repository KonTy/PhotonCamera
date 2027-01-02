package com.particlesdevs.photoncamera.app;

/** Makes sure work requested while the render worker is finishing is not left behind. */
final class LapseDrainGate {
    private boolean running;
    private boolean requested;

    /** Notes a request; true when no worker is running, so one has to be started. */
    synchronized boolean request() {
        requested = true;
        return !running;
    }

    /** Claims the worker slot; false when a worker already owns it and will see the request. */
    synchronized boolean begin() {
        requested = true;
        if (running) return false;
        running = true;
        requested = false;
        return true;
    }

    /** True when more was requested and the worker must go round again; otherwise it is released. */
    synchronized boolean again() {
        boolean more = requested;
        requested = false;
        running = more;
        return more;
    }

    synchronized void abandon() {
        running = false;
    }
}
