package com.particlesdevs.photoncamera.processing.panorama;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Polls cancellation and relays native progress while the native stitch runs. */
public final class PanoramaCancelMonitor {
    public static final long POLL_MS = 50L;

    private final Thread thread;
    private final AtomicReference<RuntimeException> failure = new AtomicReference<>();

    public PanoramaCancelMonitor(BooleanSupplier cancelled, IntConsumer progress,
                                 int[] nativeProgress, int[] cancelFlag) {
        thread = new Thread(() -> {
            int reported = -1;
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    if (cancelled.getAsBoolean()) {
                        cancelFlag[0] = 1;
                        return;
                    }
                    int current = Math.max(0, Math.min(100, nativeProgress[0]));
                    if (current != reported) {
                        progress.accept(current);
                        reported = current;
                    }
                    if (current >= 100) return;
                    Thread.sleep(POLL_MS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (RuntimeException error) {
                    failure.compareAndSet(null, error);
                    cancelFlag[0] = 1;
                    return;
                }
            }
        }, "panorama-monitor");
        thread.setDaemon(true);
    }

    public void start() {
        thread.start();
    }

    public void stop() throws InterruptedException {
        thread.interrupt();
        thread.join();
    }

    public RuntimeException failure() {
        return failure.get();
    }
}
