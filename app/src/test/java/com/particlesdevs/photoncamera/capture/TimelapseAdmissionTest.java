package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.api.CameraMode;

import org.junit.Test;

import static org.junit.Assert.assertThrows;

public class TimelapseAdmissionTest {
    @Test public void normalTimelapseRequiresPhotoAndRenderedStill() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                2, 1_000, 1920, 1080, 30, 8_000_000, true);
        TimelapseAdmission.require(spec, CameraMode.PHOTO, 1, false);
        assertThrows(IllegalStateException.class,
                () -> TimelapseAdmission.require(spec, CameraMode.VIDEO, 1, false));
        assertThrows(IllegalStateException.class,
                () -> TimelapseAdmission.require(spec, CameraMode.PHOTO, 1, true));
    }

    @Test public void nightSkyTimelapseRequiresARealMultiExposureStack() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.nightSky(
                2, 5_000, 1920, 1080, 24, 8_000_000, true);
        TimelapseAdmission.require(spec, CameraMode.NIGHT, 8, false);
        assertThrows(IllegalStateException.class,
                () -> TimelapseAdmission.require(spec, CameraMode.PHOTO, 8, false));
        assertThrows(IllegalStateException.class,
                () -> TimelapseAdmission.require(spec, CameraMode.NIGHT, 1, false));
        assertThrows(IllegalStateException.class,
                () -> TimelapseAdmission.require(spec, CameraMode.NIGHT, 33, false));
    }
}
