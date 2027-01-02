package com.particlesdevs.photoncamera.control;

public final class IntervalCaptureSequence {
    public record State(boolean active, boolean pending, int completed, int total) {}

    private static final Object PROCESS = new Object();
    private static IntervalCaptureSequence owner;
    private static boolean rawProcessing;
    /** How long a still waits for an interval capture before it is processed beside it. */
    static long ownerWaitMillis = 30_000;
    private boolean active;
    private int completed, total;
    private long serial, pending, origin, period, due, lastStarted;

    public synchronized boolean acquireProcess() {
        if (!busy()) throw new IllegalStateException("Interval capture has no active owner");
        synchronized (PROCESS) {
            if (rawProcessing || (owner != null && owner != this)) return false;
            owner = this;
            return true;
        }
    }

    public static boolean processBusy() {
        synchronized (PROCESS) { return owner != null; }
    }

    public static boolean rawProcessingBusy() {
        synchronized (PROCESS) { return rawProcessing; }
    }

    public static void beginRawProcessing(boolean interval) {
        synchronized (PROCESS) {
            // Shots wait their turn, also for an interval capture that started meanwhile:
            // a photo already taken must not be lost.
            boolean interrupted = false;
            long deadline = System.nanoTime() + ownerWaitMillis * 1_000_000L;
            while (rawProcessing || (!interval && owner != null && System.nanoTime() < deadline)) {
                try {
                    if (rawProcessing) PROCESS.wait();
                    else PROCESS.wait(Math.max(1, (deadline - System.nanoTime()) / 1_000_000L));
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
            rawProcessing = true;
        }
    }

    public static void endRawProcessing() {
        synchronized (PROCESS) {
            rawProcessing = false;
            PROCESS.notifyAll();
        }
    }

    public boolean anotherProcessOwner() {
        synchronized (PROCESS) { return owner != null && owner != this; }
    }

    public State processState() {
        IntervalCaptureSequence current;
        synchronized (PROCESS) { current = owner; }
        return current == null ? state() : current.state();
    }

    private void releaseProcessIfIdle() {
        if (active || pending != 0) return;
        synchronized (PROCESS) {
            if (owner != this) return;
            owner = null;
            PROCESS.notifyAll();
        }
    }

    public synchronized void start(int count, long intervalMillis, long now) {
        if (busy()) throw new IllegalStateException("An interval capture is still retiring");
        if (count < 2 || count > 300 || intervalMillis < 1000 || intervalMillis > 300_000
                || now < 0 || now > Long.MAX_VALUE - intervalMillis * count) {
            throw new IllegalArgumentException("Invalid interval capture count, interval or clock");
        }
        active = true;
        completed = 0;
        total = count;
        origin = due = now;
        period = intervalMillis;
    }

    /** Starts one foreground-owned still; recurring sequence validation remains unchanged. */
    public synchronized void startOneShot(long now) {
        if (busy()) throw new IllegalStateException("An interval capture is still retiring");
        if (now < 0) throw new IllegalArgumentException("Invalid interval clock");
        active = true;
        completed = 0;
        total = 1;
        origin = due = now;
        period = 0;
    }

    public synchronized long begin(long now) {
        if (!active || pending != 0 || now < due) return 0;
        if (serial == Long.MAX_VALUE) throw new IllegalStateException("Interval capture identity exhausted");
        lastStarted = now;
        pending = ++serial;
        return pending;
    }

    public synchronized boolean finish(long ticket, boolean saved, long now) {
        if (ticket == 0 || pending != ticket) return false;
        if (now < lastStarted) throw new IllegalArgumentException("Interval capture clock moved backwards");
        long next = due;
        if (active && saved && completed + 1 < total) {
            // A start that ran late by under the tolerance must not push the next shot a whole slot later.
            long elapsed = Math.max(now, Math.addExact(lastStarted, period - Math.min(1500, period / 10))) - origin;
            long slot = elapsed / period + (elapsed % period == 0 ? 0 : 1);
            next = Math.addExact(origin, Math.multiplyExact(slot, period));
        }
        pending = 0;
        if (saved) completed++;
        if (!saved || completed == total) active = false;
        due = next;
        releaseProcessIfIdle();
        return true;
    }

    /** A lost shot: it is not counted, and the sequence goes on at the next slot. */
    public synchronized boolean skip(long ticket, long now) {
        if (ticket == 0 || pending != ticket) return false;
        if (active && period > 0) {
            long elapsed = Math.max(now, lastStarted) - origin;
            due = Math.addExact(origin, Math.multiplyExact(elapsed / period + 1, period));
        }
        pending = 0;
        releaseProcessIfIdle();
        return true;
    }

    public synchronized void stop() {
        active = false;
        releaseProcessIfIdle();
    }
    public synchronized boolean active() { return active; }
    public synchronized boolean pending() { return pending != 0; }
    public synchronized boolean busy() { return active || pending != 0; }
    public synchronized State state() { return new State(active, pending != 0, completed, total); }
    public synchronized long delay(long now) { return Math.max(0, due - now); }
}
