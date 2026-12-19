package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.api.CameraMode;

public final class TimelapseAdmission {
    private TimelapseAdmission() {}

    public static void require(TimelapseCaptureSpec spec, CameraMode selectedMode,
                               int exposuresPerMovieFrame, boolean rawOnly) {
        if (spec == null) throw new IllegalArgumentException("Timelapse spec is required");
        if (rawOnly) throw new IllegalStateException(
                "Timelapse movie rendering requires a JPEG or HEIC still output");
        if (exposuresPerMovieFrame < 1 || exposuresPerMovieFrame > 32)
            throw new IllegalStateException("Timelapse still stack is outside 1-32 frames");
        if (spec.nightSky()) {
            if (selectedMode != CameraMode.NIGHT)
                throw new IllegalStateException("Night-sky timelapse requires Night mode");
            if (exposuresPerMovieFrame < 2)
                throw new IllegalStateException(
                        "Night-sky timelapse requires at least two aligned exposures per movie frame");
        } else if (selectedMode != CameraMode.PHOTO) {
            throw new IllegalStateException("Normal timelapse requires Photo mode");
        }
    }
}
