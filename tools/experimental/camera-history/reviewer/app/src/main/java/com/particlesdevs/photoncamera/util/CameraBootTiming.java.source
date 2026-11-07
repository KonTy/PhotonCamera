package com.particlesdevs.photoncamera.util;

import android.os.SystemClock;

import com.particlesdevs.photoncamera.BuildConfig;

/** Optional process-local boot landmarks; owns no application or native resources. */
public final class CameraBootTiming {
    public static final int APPLICATION_BEGIN = 1;
    public static final int STORAGE_READY = 2;
    public static final int MODELS_STARTED = 3;
    public static final int SENSORS_READY = 4;
    public static final int SETTINGS_READY = 5;
    public static final int GALLERY_VISIBILITY_BEGIN = 6;
    public static final int GALLERY_VISIBILITY_END = 7;
    public static final int APPLICATION_READY = 8;
    public static final int FLOW_LIBRARY_BEGIN = 9;
    public static final int FLOW_LIBRARY_READY = 10;
    public static final int KERNEL_LIBRARY_BEGIN = 11;
    public static final int KERNEL_LIBRARY_READY = 12;
    public static final int MAIN_ACTIVITY_BEGIN = 1;
    public static final int MAIN_ACTIVITY_LAYOUT_READY = 2;
    public static final int MAIN_ACTIVITY_SETTINGS_READY = 3;
    public static final int MAIN_TRY_LOAD_BEGIN = 4;
    public static final int MAIN_STORAGE_READY = 5;
    public static final int MAIN_DEVICE_SETTINGS_READY = 6;
    public static final int MAIN_FRAGMENT_BINDING_BEGIN = 7;
    public static final int MAIN_FRAGMENT_BINDING_READY = 8;
    public static final int MAIN_FRAGMENT_MODELS_READY = 9;
    public static final int MAIN_CONTROLLER_BEGIN = 10;
    public static final int MAIN_CONTROLLER_READY = 11;
    public static final int MAIN_SETTINGS_BAR_BEGIN = 12;
    public static final int MAIN_SETTINGS_BAR_READY = 13;
    public static final int MAIN_FRAGMENT_VIEW_READY = 14;
    public static final int MAIN_RESUME_BEGIN = 15;
    public static final int MAIN_RESUME_SETTINGS_BAR_READY = 16;
    public static final int MAIN_RESUME_UI_READY = 17;
    public static final int MAIN_RESUME_SENSORS_READY = 18;
    public static final int MAIN_RESUME_WORKERS_READY = 19;
    public static final int VIEW_CREATED_BEGIN = 1;
    public static final int VIEW_INSETS_READY = 2;
    public static final int VIEW_UI_CONSTRUCTOR_BEGIN = 3;
    public static final int VIEW_SHUTTER_MORPH_READY = 4;
    public static final int VIEW_RECORD_DRAWABLE_READY = 5;
    public static final int VIEW_LISTENERS_READY = 6;
    public static final int VIEW_MODE_PICKER_READY = 7;
    public static final int VIEW_MODE_STATE_READY = 8;
    public static final int VIEW_CONTROLLERS_READY = 9;

    private static int seen;
    private static int seenMain;
    private static int seenView;

    private CameraBootTiming() {}

    public static synchronized void mark(int phase) {
        if (phase < APPLICATION_BEGIN || phase > KERNEL_LIBRARY_READY) {
            throw new IllegalArgumentException("Unknown camera boot phase");
        }
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return;
        int bit = 1 << phase;
        if ((seen & bit) != 0) return;
        seen |= bit;
        android.util.Log.i("PhotonStartup", "boot_phase=" + phase
                + " ns=" + SystemClock.elapsedRealtimeNanos());
    }

    public static synchronized void markMain(int phase) {
        if (phase < MAIN_ACTIVITY_BEGIN || phase > MAIN_RESUME_WORKERS_READY) {
            throw new IllegalArgumentException("Unknown camera main-thread phase");
        }
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return;
        int bit = 1 << phase;
        if ((seenMain & bit) != 0) return;
        seenMain |= bit;
        android.util.Log.i("PhotonStartup", "main_phase=" + phase
                + " ns=" + SystemClock.elapsedRealtimeNanos());
    }

    public static synchronized void markView(int phase) {
        if (phase < VIEW_CREATED_BEGIN || phase > VIEW_CONTROLLERS_READY) {
            throw new IllegalArgumentException("Unknown camera view phase");
        }
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return;
        int bit = 1 << phase;
        if ((seenView & bit) != 0) return;
        seenView |= bit;
        android.util.Log.i("PhotonStartup", "view_phase=" + phase
                + " ns=" + SystemClock.elapsedRealtimeNanos());
    }
}
