package com.particlesdevs.photoncamera.capture;

import java.util.function.BooleanSupplier;

/** Polling wait that always ends: on the condition, the timeout, or a thread interrupt. */
final class BoundedWait {
    private BoundedWait() {}

    static boolean until(BooleanSupplier condition, long timeoutMs) {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() - deadline >= 0) return false;
            try {
                Thread.sleep(1);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return condition.getAsBoolean();
            }
        }
        return true;
    }
}
