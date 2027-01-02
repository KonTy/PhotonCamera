package com.particlesdevs.photoncamera.processing.encoder;

import java.util.ArrayList;
import java.util.List;

/**
 * Watches one take for conditions that lose footage. It stops a take only when stopping is what
 * saves the file (storage, battery, emergency heat); everything else is a warning, because a
 * false positive that ended a recording would cost more than the warning.
 */
public final class RecordingHealth {
    public static final long STOP_FREE_BYTES = 1L << 30;
    private static final long STOP_FREE_SECONDS = 30;
    private static final long STARTUP_MS = 3000;
    private static final long NO_FRAME_MS = 2000;
    private static final long NO_DATA_MS = 5000;
    private static final long SILENT_MS = 5000;
    private static final long REPEAT_MS = 15000;
    private static final long BLACK_WARN_MS = 30_000;
    private static final long BLACK_STOP_MS = 60_000;
    // Brightest viewfinder pixel of a covered lens, noise included; a dark stage still has lights.
    public static final int BLACK_LEVEL = 24;
    // android.os.PowerManager.THERMAL_STATUS_SEVERE and _EMERGENCY
    private static final int THERMAL_HOT = 3;
    private static final int THERMAL_STOP = 5;

    /**
     * frameAgeMs is -1 when unknown; amplitude is -1 when there is no microphone reading;
     * brightest is the brightest viewfinder level (0-255), or -1 when unknown.
     */
    public record Sample(long elapsedMs, long writtenBytes, long frameAgeMs, long freeBytes,
                         int batteryPercent, boolean charging, int thermalStatus, int amplitude,
                         int brightest) {
        public Sample(long elapsedMs, long writtenBytes, long frameAgeMs, long freeBytes,
                      int batteryPercent, boolean charging, int thermalStatus, int amplitude) {
            this(elapsedMs, writtenBytes, frameAgeMs, freeBytes, batteryPercent, charging,
                    thermalStatus, amplitude, -1);
        }
    }

    /** stop is non-null when the take must be finalized now; warnings are due for display. */
    public record Verdict(String stop, List<String> warnings) {}

    private long bytes = -1;
    private long bytesAtMs;
    private long soundAtMs;
    private long blackSinceMs = -1;
    private final long[] warnedAtMs = new long[6];
    // Off unless asked for: dark woods or a blacked-out stage look the same as a pocket.
    private final boolean stopWhenBlack;

    public RecordingHealth() {
        this(false);
    }

    public RecordingHealth(boolean stopWhenBlack) {
        this.stopWhenBlack = stopWhenBlack;
    }

    public Verdict check(Sample s) {
        List<String> warnings = new ArrayList<>(0);
        long rate = s.elapsedMs() > 0 ? s.writtenBytes() * 1000 / s.elapsedMs() : 0;
        String stop = null;
        if (s.freeBytes() >= 0 && s.freeBytes() < Math.max(STOP_FREE_BYTES, rate * STOP_FREE_SECONDS)) {
            stop = "storage is almost full";
        } else if (!s.charging() && s.batteryPercent() <= 3) {
            stop = "battery is almost empty";
        } else if (s.thermalStatus() >= THERMAL_STOP) {
            stop = "the phone is overheating";
        }
        if (s.brightest() < 0 || s.brightest() >= BLACK_LEVEL) blackSinceMs = -1;
        else if (blackSinceMs < 0) blackSinceMs = s.elapsedMs();
        long blackMs = blackSinceMs < 0 ? 0 : s.elapsedMs() - blackSinceMs;
        if (stopWhenBlack && stop == null && blackMs >= BLACK_STOP_MS) stop = "the picture stayed black for a minute";
        if (s.writtenBytes() != bytes) {
            bytes = s.writtenBytes();
            bytesAtMs = s.elapsedMs();
        }
        if (s.amplitude() != 0) soundAtMs = s.elapsedMs();
        if (s.elapsedMs() < STARTUP_MS) return new Verdict(stop, warnings);
        warn(warnings, 0, s.frameAgeMs() > NO_FRAME_MS, s.elapsedMs(),
                "Camera stopped sending pictures. Stop and start a new take.");
        warn(warnings, 1, s.elapsedMs() - bytesAtMs > NO_DATA_MS, s.elapsedMs(),
                "Video is no longer being saved. Stop and start a new take.");
        warn(warnings, 2, s.elapsedMs() - soundAtMs > SILENT_MS, s.elapsedMs(),
                "No sound from the microphone");
        warn(warnings, 3, !s.charging() && s.batteryPercent() <= 10, s.elapsedMs(),
                "Battery low. Recording stops and saves at 3%.");
        warn(warnings, 4, s.thermalStatus() >= THERMAL_HOT, s.elapsedMs(), "Phone is very hot");
        warn(warnings, 5, blackMs >= BLACK_WARN_MS, s.elapsedMs(),
                stopWhenBlack
                ? "Black picture. Recording stops and saves after a minute of black."
                : "Black picture. Check the lens; recording continues.");
        return new Verdict(stop, warnings);
    }

    private void warn(List<String> out, int kind, boolean active, long nowMs, String message) {
        if (!active) return;
        if (warnedAtMs[kind] != 0 && nowMs - warnedAtMs[kind] < REPEAT_MS) return;
        warnedAtMs[kind] = nowMs;
        out.add(message);
    }
}
