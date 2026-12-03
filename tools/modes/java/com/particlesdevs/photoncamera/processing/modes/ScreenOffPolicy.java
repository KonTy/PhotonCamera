package com.particlesdevs.photoncamera.processing.modes;

/** Safety policy for screen-off capture (foreground service + wake lock). Pure state machine; the app feeds it readings. */
public final class ScreenOffPolicy {
    public enum Stop { NONE, LOW_BATTERY, THERMAL, STORAGE_FULL, USER }
    private final int minBatteryPct; private final long minFreeBytes, bytesPerShot; private Stop stopped = Stop.NONE;

    public ScreenOffPolicy(int minBatteryPct, long minFreeBytes, long bytesPerShot) {
        this.minBatteryPct = minBatteryPct; this.minFreeBytes = minFreeBytes; this.bytesPerShot = bytesPerShot;
    }

    /** Call before every shot. thermalStatus uses PowerManager levels: >= 4 (SEVERE) stops. */
    public Stop check(int batteryPct, boolean charging, int thermalStatus, long freeBytes) {
        if (stopped != Stop.NONE) return stopped;
        if (thermalStatus >= 4) stopped = Stop.THERMAL;
        else if (!charging && batteryPct <= minBatteryPct) stopped = Stop.LOW_BATTERY;
        else if (freeBytes - bytesPerShot < minFreeBytes) stopped = Stop.STORAGE_FULL;
        return stopped;
    }

    public void userStop() { if (stopped == Stop.NONE) stopped = Stop.USER; }
    public boolean running() { return stopped == Stop.NONE; }
    public Stop reason() { return stopped; }
}
