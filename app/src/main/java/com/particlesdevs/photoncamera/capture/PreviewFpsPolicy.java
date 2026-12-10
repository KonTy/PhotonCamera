package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.api.CameraMode;

/** Still-photo previews never need the video fps setting; a fixed 60 fps preview doubles provider load. */
final class PreviewFpsPolicy {
    private PreviewFpsPolicy() {}

    static boolean useAutoRange(CameraMode mode, boolean recording) {
        if (recording) return false;
        return mode == CameraMode.PHOTO || mode == CameraMode.NIGHT || mode == CameraMode.PANORAMA;
    }
}
