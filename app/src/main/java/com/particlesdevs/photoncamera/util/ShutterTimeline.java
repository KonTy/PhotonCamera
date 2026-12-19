package com.particlesdevs.photoncamera.util;

import java.util.LinkedHashMap;
import java.util.Map;

/** Shutter-to-save stage timings for one still; stages are elapsed ms since the shutter press. */
public final class ShutterTimeline {
    public static final ShutterTimeline STILL = new ShutterTimeline();

    private final Map<String, Long> marks = new LinkedHashMap<>();
    private long start = -1;

    public synchronized void begin(long nowMs) {
        marks.clear();
        start = nowMs;
    }

    /** Records a stage once per shutter; ignored when no shutter press is being timed. */
    public synchronized void mark(String stage, long nowMs) {
        if (start < 0 || marks.containsKey(stage)) return;
        marks.put(stage, nowMs - start);
    }

    /** Ends the timeline and returns "a=12ms b=40ms(+28)" or null when nothing was timed. */
    public synchronized String finish(String stage, long nowMs) {
        if (start < 0) return null;
        mark(stage, nowMs);
        StringBuilder sb = new StringBuilder();
        long prev = 0;
        for (Map.Entry<String, Long> e : marks.entrySet()) {
            sb.append(sb.length() == 0 ? "" : " ").append(e.getKey()).append('=').append(e.getValue()).append("ms");
            if (prev > 0 || sb.indexOf("(") >= 0) sb.append("(+").append(e.getValue() - prev).append(')');
            prev = e.getValue();
        }
        start = -1;
        marks.clear();
        return sb.toString();
    }
}
