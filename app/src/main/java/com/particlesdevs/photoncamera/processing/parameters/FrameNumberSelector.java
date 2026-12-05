package com.particlesdevs.photoncamera.processing.parameters;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;


public class FrameNumberSelector {
    public static int frameCount;
    public static int throwCount;
    public static int getFrames() {
        if (PhotonCamera.getSettings().selectedMode == CameraMode.PANORAMA) {
            frameCount = 1;
            throwCount = 0;
            return frameCount;
        }
        double lightcycle = (Math.exp(1.3595 + 1.0020 * PhotonCamera.getCaptureController().mPreviewIso/IsoExpoSelector.getISOAnalog())) / 9;
        double target = (Math.exp(1.3595 + 1.0020 * PhotonCamera.getCaptureController().mPreviewIso/IsoExpoSelector.getISOAnalog())) / 14;
        int frames = PhotonCamera.getSettings().frameCount;
        lightcycle *= frames;
        target *= frames;
        frameCount = Math.min(Math.max((int) lightcycle, Math.min(8,frames)), frames);
        if (PhotonCamera.getSettings().selectedMode == CameraMode.PHOTO) {
            int boosted = boostForShutterCap(frameCount, PhotonCamera.getCaptureController().mPreviewExposureTime, frames);
            if (boosted != frameCount) {
                com.particlesdevs.photoncamera.util.Log.d("FrameNumberSelector", "Frame boost for shutter cap: "
                        + frameCount + " -> " + boosted);
                frameCount = boosted;
            }
        }
        throwCount = Math.min(Math.max((int) target, Math.min(8,frames)), frames);
        if (PhotonCamera.getSettings().selectedMode == CameraMode.NIGHT)
            frameCount = NightHandheldPolicy.frames(frameCount, frames, IsoExpoSelector.useTripod);
        if (PhotonCamera.getSettings().selectedMode == CameraMode.UNLIMITED || PhotonCamera.getSettings().selectedMode == CameraMode.RAWVIDEO) frameCount = -1;
        if(PhotonCamera.getSettings().DebugData) frameCount = frames;
        throwCount = (frameCount-throwCount);
        return frameCount;
    }

    static final long CAP_NS = 20_000_000L; // 1/50 s

    /** Keeps noise steady when the shutter is capped: gain lost to the cap is regained with sqrt more frames. */
    public static int boostForShutterCap(int base, long previewExposureNs, int maxFrames) {
        if (previewExposureNs <= CAP_NS || base <= 0) return base;
        double gain = (double) previewExposureNs / CAP_NS;
        int boosted = (int) Math.ceil(base * Math.sqrt(gain));
        return Math.min(Math.min(boosted, base * 2), Math.max(base, maxFrames));
    }
}
