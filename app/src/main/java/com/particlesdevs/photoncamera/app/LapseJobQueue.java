package com.particlesdevs.photoncamera.app;

import java.util.ArrayDeque;

/** In-process FIFO of render jobs run by the lapse render service's worker thread. */
final class LapseJobQueue {
    private final ArrayDeque<Runnable> jobs = new ArrayDeque<>();

    synchronized void add(Runnable job) {
        jobs.add(job);
    }

    synchronized boolean isEmpty() {
        return jobs.isEmpty();
    }

    /** Runs queued jobs until empty, including jobs added meanwhile; a failing job never stops the rest. */
    int runAll() {
        int ran = 0;
        Runnable job;
        while ((job = poll()) != null) {
            try {
                job.run();
            } catch (RuntimeException ignored) {
            }
            ran++;
        }
        return ran;
    }

    private synchronized Runnable poll() {
        return jobs.poll();
    }
}
