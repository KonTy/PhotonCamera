package com.particlesdevs.photoncamera.ui.camera;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Debug-broadcast preference overrides that last only for the test session: the first prior value per key is restored on stop. */
final class DebugSessionOverrides {
    private final Map<String, Runnable> restores = new LinkedHashMap<>();

    /** Records the prior value once per key without changing anything. */
    synchronized <T> void remember(String key, Supplier<T> getter, Consumer<T> setter) {
        if (restores.containsKey(key)) return;
        T prior;
        try {
            prior = getter.get();
        } catch (RuntimeException unreadable) {
            return;
        }
        restores.put(key, () -> setter.accept(prior));
    }

    synchronized int restoreAll() {
        int restored = 0;
        for (Runnable restore : restores.values()) {
            try {
                restore.run();
                restored++;
            } catch (RuntimeException ignored) {
                // a restore that fails must not block the rest
            }
        }
        restores.clear();
        return restored;
    }
}
