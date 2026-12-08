package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.view.Window;
import android.view.WindowManager;

import com.particlesdevs.photoncamera.settings.PreferenceKeys;

/** Applies {@link ViewfinderBrightnessPolicy} to the camera window while it is resumed. */
public final class ViewfinderBrightnessController implements SensorEventListener {
    private static final int SAMPLING_US = 1_000_000;

    private final Activity activity;
    private ViewfinderBrightnessPolicy policy;
    private SensorManager sensorManager;
    private float applied = Float.NaN;
    private static volatile float lastRequested = Float.NaN;

    ViewfinderBrightnessController(Activity activity) {
        this.activity = activity;
    }

    /**
     * Gives a window opened from the camera (the gallery viewer) the brightness the viewfinder
     * last held, so a just-taken photo is not shown darker than the preview. The override ends
     * with the window; nothing needs restoring.
     */
    public static void matchViewfinder(Activity target) {
        float b = lastRequested;
        if (Float.isNaN(b) || b < 0f) return;
        Window window = target.getWindow();
        WindowManager.LayoutParams lp = window.getAttributes();
        lp.screenBrightness = b;
        window.setAttributes(lp);
    }

    void start() {
        policy = new ViewfinderBrightnessPolicy(PreferenceKeys.getViewfinderBrightnessMode(), currentBrightness());
        if (policy.initial() < 0f) lastRequested = Float.NaN;
        apply(policy.initial());
        sensorManager = activity.getSystemService(SensorManager.class);
        Sensor light = sensorManager == null ? null : sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
        String mode = PreferenceKeys.getViewfinderBrightnessMode();
        if (light != null && !ViewfinderBrightnessPolicy.MODE_SYSTEM.equals(mode)
                && !ViewfinderBrightnessPolicy.MODE_KEEP.equals(mode)
                && !ViewfinderBrightnessPolicy.MODE_MAX.equals(mode)) {
            sensorManager.registerListener(this, light, SAMPLING_US);
        }
    }

    /** Reads (never writes) the user's brightness setting, 0..1, or -1 if unavailable. */
    private float currentBrightness() {
        try {
            return android.provider.Settings.System.getInt(activity.getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f;
        } catch (Exception e) {
            return -1f;
        }
    }

    void stop() {
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        apply(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (policy != null && event.values.length > 0) {
            apply(policy.onLux(event.values[0], SystemClock.elapsedRealtime()));
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    private void apply(float brightness) {
        if (Float.compare(brightness, applied) == 0) {
            return;
        }
        applied = brightness;
        if (brightness >= 0f) lastRequested = brightness;
        Window window = activity.getWindow();
        WindowManager.LayoutParams lp = window.getAttributes();
        lp.screenBrightness = brightness;
        window.setAttributes(lp);
    }
}
