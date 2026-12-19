package com.particlesdevs.photoncamera.capture;

import java.util.Locale;

/** Formats the per-shot battery and thermal line that live lapse runs use to measure %/h. */
public final class LapseTelemetry {
    private LapseTelemetry() {}

    /** Battery drain in percentage points per hour, or NaN until at least a minute has elapsed. */
    public static double drainPerHour(int startPercent, int nowPercent, long elapsedMs) {
        if (elapsedMs < 60_000L) return Double.NaN;
        return (startPercent - nowPercent) * 3_600_000.0 / elapsedMs;
    }

    /** Thermal-zone readings are millidegrees on most kernels and degrees on a few; -1 is unknown. */
    public static float zoneCelsius(long raw) {
        if (raw <= 0) return -1f;
        return raw >= 1000 ? raw / 1000f : raw;
    }

    public static String line(long shot, long elapsedMs, int startPercent, int nowPercent,
                              int batteryTenthsC, float cpuC, boolean charging) {
        double drain = drainPerHour(startPercent, nowPercent, elapsedMs);
        return String.format(Locale.US,
                "Lapse telemetry: shot=%d t=%ds batt=%d%% drain=%s%%/h battTemp=%.1fC cpuTemp=%s charging=%b",
                shot, elapsedMs / 1000L, nowPercent,
                Double.isNaN(drain) ? "n/a" : String.format(Locale.US, "%.2f", drain),
                batteryTenthsC / 10f,
                cpuC < 0 ? "n/a" : String.format(Locale.US, "%.1fC", cpuC), charging);
    }
}
