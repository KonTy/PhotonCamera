package com.particlesdevs.photoncamera.api;

public final class CaptureModeIds {
    public static final String PHOTO = "built-in:photo";
    public static final String VIDEO = "built-in:video";
    public static final String NIGHT = "built-in:night";
    public static final String TIMELAPSE = "camera-timelapse";
    public static final String NIGHT_TIMELAPSE = "camera-night-sky-timelapse";
    public static final String PANORAMA = "built-in:panorama";
    public static final String HYPERLAPSE = "camera-hyperlapse";
    public static final String SUPER_STEADY = "camera-super-steady";
    public static final String SLOW_MOTION = "camera-slow-motion";
    public static final String SCREEN_OFF_RECORDING = "camera-screen-off-recording";
    public static final String MORE = "built-in:more";

    private CaptureModeIds() {}

    public static CameraMode baseMode(String id) {
        if (id == null) throw new IllegalArgumentException("Capture mode id is required");
        return switch (id) {
            case PHOTO, TIMELAPSE -> CameraMode.PHOTO;
            case PANORAMA -> CameraMode.PANORAMA;
            case NIGHT, NIGHT_TIMELAPSE -> CameraMode.NIGHT;
            case VIDEO, HYPERLAPSE, SUPER_STEADY, SLOW_MOTION, SCREEN_OFF_RECORDING -> CameraMode.VIDEO;
            default -> throw new IllegalArgumentException("Unknown built-in capture mode: " + id);
        };
    }

    public static boolean supportsHorizontalBar(String id) {
        return PHOTO.equals(id) || VIDEO.equals(id) || NIGHT.equals(id)
                || TIMELAPSE.equals(id) || NIGHT_TIMELAPSE.equals(id) || PANORAMA.equals(id)
                || HYPERLAPSE.equals(id) || SUPER_STEADY.equals(id) || SLOW_MOTION.equals(id)
                || SCREEN_OFF_RECORDING.equals(id);
    }
}
