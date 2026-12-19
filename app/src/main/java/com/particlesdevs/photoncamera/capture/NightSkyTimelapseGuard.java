package com.particlesdevs.photoncamera.capture;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;
import android.os.StatFs;

/** Host-admitted safety boundary for long-running Night-sky timelapse work. */
public final class NightSkyTimelapseGuard {
    static final long MINIMUM_AVAILABLE_BYTES = 2L * 1024L * 1024L * 1024L;
    static final long PRIVATE_FRAME_RESERVE_BYTES = 32L * 1024L * 1024L;
    static final int MINIMUM_BATTERY_PERCENT = 20;

    public record Admission(boolean allowed, String reason) {
        static Admission allow() {
            return new Admission(true, "");
        }

        static Admission reject(String reason) {
            return new Admission(false, reason);
        }
    }

    private NightSkyTimelapseGuard() {}

    public static Admission evaluate(Context context, int frameCount) {
        if (context == null)
            return Admission.reject("Night-sky resource context is unavailable");
        try {
            StatFs storage = new StatFs(
                    Environment.getExternalStorageDirectory().getAbsolutePath());
            PowerManager power = context.getSystemService(PowerManager.class);
            BatteryManager battery =
                    context.getSystemService(BatteryManager.class);
            if (power == null || battery == null)
                return Admission.reject("Night-sky power state is unavailable");
            int thermal = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? power.getCurrentThermalStatus()
                    : PowerManager.THERMAL_STATUS_NONE;
            int percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            Intent status = context.registerReceiver(
                    null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            boolean charging = status != null && (
                    status.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                            == BatteryManager.BATTERY_STATUS_CHARGING
                            || status.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                            == BatteryManager.BATTERY_STATUS_FULL);
            return evaluate(storage.getAvailableBytes(), thermal, percent, charging, frameCount);
        } catch (RuntimeException error) {
            return Admission.reject("Night-sky resource admission failed");
        }
    }

    public static Admission evaluate(
            long availableBytes,
            int thermalStatus,
            int batteryPercent,
            boolean charging,
            int frameCount) {
        if (availableBytes < 0 || thermalStatus < 0 || batteryPercent < 0
                || batteryPercent > 100 || frameCount < 2) {
            return Admission.reject("Night-sky resource state is unavailable");
        }
        long required;
        try {
            required = Math.max(
                    MINIMUM_AVAILABLE_BYTES,
                    Math.addExact(
                            MINIMUM_AVAILABLE_BYTES,
                            Math.multiplyExact(
                                    (long) frameCount, PRIVATE_FRAME_RESERVE_BYTES)));
        } catch (ArithmeticException error) {
            return Admission.reject("Night-sky storage estimate is invalid");
        }
        if (availableBytes < required)
            return Admission.reject(
                    "Night-sky timelapse requires " + required
                            + " bytes of available storage");
        if (thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE)
            return Admission.reject(
                    "Night-sky timelapse is blocked by device thermal limits");
        if (!charging && batteryPercent < MINIMUM_BATTERY_PERCENT)
            return Admission.reject(
                    "Night-sky timelapse requires at least "
                            + MINIMUM_BATTERY_PERCENT + "% battery");
        return Admission.allow();
    }
}
