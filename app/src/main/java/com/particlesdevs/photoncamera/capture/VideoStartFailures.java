package com.particlesdevs.photoncamera.capture;

import java.util.HashMap;
import java.util.Map;

/**
 * How many starts of a video mode failed just now. A failure may be passing (microphone busy,
 * storage error), so it is forgotten and the selected mode is tried again.
 */
final class VideoStartFailures {
    static final long FORGET_MS = 60_000;

    private record Entry(int count, long atMs) {}

    private final Map<String, Entry> entries = new HashMap<>();

    int count(String key, long nowMs) {
        Entry entry = entries.get(key);
        return entry == null || nowMs - entry.atMs > FORGET_MS ? 0 : entry.count;
    }

    int add(String key, long nowMs) {
        int count = count(key, nowMs) + 1;
        entries.put(key, new Entry(count, nowMs));
        return count;
    }

    void remove(String key) {
        entries.remove(key);
    }

    int size() {
        return entries.size();
    }

    void clear() {
        entries.clear();
    }
}
