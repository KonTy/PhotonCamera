package com.particlesdevs.photoncamera.processing.supersteady;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;

public final class SuperSteadyRuntimeState {
    private SuperSteadyRuntimeState() {}

    public static SuperSteadyGuardrails.RuntimeState sample(Context context) {
        if (context == null)
            throw new IllegalArgumentException("Super Steady runtime context is required");
        PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        BatteryManager battery =
                (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
        if (power == null || battery == null) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.GUARDRAIL,
                    "Super Steady runtime power state is unavailable");
        }
        int thermal = SuperSteadyGuardrails.RuntimeState.THERMAL_UNKNOWN;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            switch (power.getCurrentThermalStatus()) {
                case PowerManager.THERMAL_STATUS_NONE:
                    thermal = SuperSteadyGuardrails.RuntimeState.THERMAL_NONE;
                    break;
                case PowerManager.THERMAL_STATUS_LIGHT:
                    thermal = SuperSteadyGuardrails.RuntimeState.THERMAL_LIGHT;
                    break;
                case PowerManager.THERMAL_STATUS_MODERATE:
                    thermal = SuperSteadyGuardrails.RuntimeState.THERMAL_MODERATE;
                    break;
                case PowerManager.THERMAL_STATUS_SEVERE:
                    thermal = SuperSteadyGuardrails.RuntimeState.THERMAL_SEVERE;
                    break;
                case PowerManager.THERMAL_STATUS_CRITICAL:
                case PowerManager.THERMAL_STATUS_EMERGENCY:
                case PowerManager.THERMAL_STATUS_SHUTDOWN:
                    thermal = SuperSteadyGuardrails.RuntimeState.THERMAL_CRITICAL;
                    break;
                default:
                    thermal = SuperSteadyGuardrails.RuntimeState.THERMAL_UNKNOWN;
            }
        }
        int capacity = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        Intent sticky = context.registerReceiver(
                null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int status = sticky == null ? -1
                : sticky.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        return new SuperSteadyGuardrails.RuntimeState(
                thermal,
                Math.max(0, Math.min(100, capacity)),
                charging,
                power.isPowerSaveMode(),
                1);
    }
}
