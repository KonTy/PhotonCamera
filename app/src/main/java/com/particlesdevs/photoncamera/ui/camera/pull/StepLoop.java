package com.particlesdevs.photoncamera.ui.camera.pull;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Runs a motion step for as long as there is motion. Steps may run off the thread that starts the
 * loop, so "stop when idle" and "start unless running" exclude each other.
 */
final class StepLoop {
    private final Consumer<Runnable> scheduler;
    private final Runnable body;
    private final BooleanSupplier active;
    private boolean running;
    private volatile int generation;

    StepLoop(Consumer<Runnable> scheduler, Runnable body, BooleanSupplier active) {
        this.scheduler = scheduler;
        this.body = body;
        this.active = active;
    }

    synchronized void start() {
        if (running) return;
        running = true;
        schedule(++generation);
    }

    synchronized void stop() {
        generation++;
        running = false;
    }

    private void schedule(int owner) {
        scheduler.accept(() -> step(owner));
    }

    private void step(int owner) {
        if (owner != generation) return;
        body.run();
        synchronized (this) {
            if (owner != generation) return;
            if (active.getAsBoolean()) schedule(owner);
            else running = false;
        }
    }
}
