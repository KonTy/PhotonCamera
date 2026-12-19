package com.particlesdevs.photoncamera.capture;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Actual rejections in this controller/backend lifetime; never decoded-support evidence. */
final class VideoRouteGuard {
    static final class Key {
        final String device, output, selection;
        final Map<String, Object> settings;

        Key(String device, String output, String selection, Map<String, ?> settings) {
            if (device == null || device.isEmpty() || output == null || output.isEmpty()
                    || selection == null || selection.isEmpty()) {
                throw new IllegalArgumentException("Incomplete video device/output/selection route");
            }
            this.device = device;
            this.output = output;
            this.selection = selection;
            Map<String, Object> snapshot = new HashMap<>();
            for (Map.Entry<String, ?> entry : settings.entrySet()) {
                Object value = entry.getValue();
                snapshot.put(entry.getKey(), value instanceof Set
                        ? Collections.unmodifiableSet(new HashSet<>((Set<?>) value)) : value);
            }
            this.settings = Collections.unmodifiableMap(snapshot);
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key key = (Key) other;
            return device.equals(key.device) && output.equals(key.output)
                    && selection.equals(key.selection) && settings.equals(key.settings);
        }

        @Override public int hashCode() {
            return Objects.hash(device, output, selection, settings);
        }
    }

    private final LinkedHashMap<Key, String> rejected = new LinkedHashMap<>();

    synchronized void recordRejected(Key key, String reason) {
        rejected.put(Objects.requireNonNull(key), Objects.requireNonNull(reason));
        if (rejected.size() > 32) rejected.remove(rejected.keySet().iterator().next());
    }

    synchronized String rejection(Key key) {
        return rejected.get(key);
    }
}
