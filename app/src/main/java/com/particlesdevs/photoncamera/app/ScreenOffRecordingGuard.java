package com.particlesdevs.photoncamera.app;

import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;
import android.os.StatFs;

public final class ScreenOffRecordingGuard {
    public static final long MINIMUM_AVAILABLE_BYTES = 512L * 1024L * 1024L;
    private static final long RESERVE_SECONDS = 30L;
    public record Admission(boolean allowed, String reason) {
        public static Admission allow() {
            return new Admission(true, "");
        }

        public static Admission reject(String reason) {
            return new Admission(false, reason);
        }
    }

    private ScreenOffRecordingGuard() {}

    public static Admission evaluate(long availableBytes, int thermalStatus, long bitrateBps) {
        if (availableBytes < 0 || thermalStatus < 0 || bitrateBps <= 0)
            return Admission.reject("recording resource state is unavailable");
        long requiredBytes;
        try {
            requiredBytes = Math.max(MINIMUM_AVAILABLE_BYTES,
                    Math.multiplyExact(
                            Math.addExact(bitrateBps / 8L, bitrateBps % 8L == 0 ? 0L : 1L),
                            RESERVE_SECONDS));
        } catch (ArithmeticException error) {
            return Admission.reject("recording bitrate is invalid");
        }
        if (availableBytes < requiredBytes)
            return Admission.reject("recording requires " + requiredBytes
                    + " bytes of available storage");
        if (thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE)
            return Admission.reject("recording is blocked by device thermal limits");
        return Admission.allow();
    }

    public static Admission evaluate(Context context, long bitrateBps) {
        if (context == null)
            return Admission.reject("recording context is unavailable");
        try {
            StatFs storage = new StatFs(Environment.getExternalStorageDirectory().getAbsolutePath());
            PowerManager power = context.getSystemService(PowerManager.class);
            if (power == null)
                return Admission.reject("recording thermal state is unavailable");
            int thermal = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? power.getCurrentThermalStatus() : PowerManager.THERMAL_STATUS_NONE;
            return evaluate(storage.getAvailableBytes(), thermal, bitrateBps);
        } catch (RuntimeException error) {
            return Admission.reject("recording resource admission failed");
        }
    }

    public static int thermalStatus(Context context) {
        if (context == null) return -1;
        try {
            PowerManager power = context.getSystemService(PowerManager.class);
            if (power == null) return -1;
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? power.getCurrentThermalStatus() : PowerManager.THERMAL_STATUS_NONE;
        } catch (RuntimeException error) {
            return -1;
        }
    }
}
