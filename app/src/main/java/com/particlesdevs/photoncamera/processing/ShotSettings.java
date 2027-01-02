package com.particlesdevs.photoncamera.processing;

import android.hardware.camera2.CaptureResult;

import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.processing.render.SpecificSettingSensor;
import com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import java.util.ArrayList;
import java.util.List;

/**
 * What a still was taken with. Stills are processed after later shots and after mode, lens or
 * setting changes, so the thread that processes one reads this copy instead of the live values.
 */
public final class ShotSettings {
    private static final ThreadLocal<ShotSettings> PROCESSING = new ThreadLocal<>();

    private final Settings settings;
    private final SpecificSettingSensor sensor;
    private final boolean zoomed, hdr, tripod;
    private final float previewMatchGain, sharpness;
    private final double isoMultiplier;
    private final List<IsoExpoSelector.ExpoPair> pairs;
    private CaptureResult result;

    private ShotSettings(Settings settings, SpecificSettingSensor sensor, boolean zoomed, boolean hdr,
                         boolean tripod, float previewMatchGain, float sharpness, double isoMultiplier,
                         List<IsoExpoSelector.ExpoPair> pairs) {
        this.sharpness = sharpness;
        this.isoMultiplier = isoMultiplier;
        this.settings = settings;
        this.sensor = sensor;
        this.zoomed = zoomed;
        this.hdr = hdr;
        this.tripod = tripod;
        this.previewMatchGain = previewMatchGain;
        this.pairs = pairs;
    }

    /** Copies the live values; call once the exposures of the shot are planned. */
    public static ShotSettings capture() {
        Settings live = PhotonCamera.getSettings();
        return new ShotSettings(live == null ? null : live.copy(), liveSensor(), liveZoomed(),
                IsoExpoSelector.HDR, IsoExpoSelector.useTripod, IsoExpoSelector.previewMatchGain,
                liveSharpness(), IsoExpoSelector.getMPY(),
                new ArrayList<>(IsoExpoSelector.fullpairs));
    }

    /** The same shot with the exposures its frames really had, taken at the preview's brightness. */
    public ShotSettings withFrames(List<IsoExpoSelector.ExpoPair> frames) {
        return new ShotSettings(settings, sensor, zoomed, hdr, tripod, 1.f, sharpness, isoMultiplier,
                new ArrayList<>(frames));
    }

    void begin(CaptureResult captureResult) {
        result = captureResult;
        PROCESSING.set(this);
    }

    static void end() {
        PROCESSING.remove();
    }

    /** Settings of the still this thread is processing, or null. */
    public static Settings processingSettings() {
        ShotSettings shot = PROCESSING.get();
        return shot == null ? null : shot.settings;
    }

    public static SpecificSettingSensor sensor() {
        ShotSettings shot = PROCESSING.get();
        return shot == null ? liveSensor() : shot.sensor;
    }

    public static boolean zoomed() {
        ShotSettings shot = PROCESSING.get();
        return shot == null ? liveZoomed() : shot.zoomed;
    }

    public static boolean hdr() {
        ShotSettings shot = PROCESSING.get();
        return shot == null ? IsoExpoSelector.HDR : shot.hdr;
    }

    public static boolean tripod() {
        ShotSettings shot = PROCESSING.get();
        return shot == null ? IsoExpoSelector.useTripod : shot.tripod;
    }

    public static float previewMatchGain() {
        ShotSettings shot = PROCESSING.get();
        return shot == null ? IsoExpoSelector.previewMatchGain : shot.previewMatchGain;
    }

    public static float sharpness() {
        ShotSettings shot = PROCESSING.get();
        return shot == null ? liveSharpness() : shot.sharpness;
    }

    /** ISO-100 basis of the sensor that took the shot. */
    public static double isoMultiplier() {
        ShotSettings shot = PROCESSING.get();
        return shot == null ? IsoExpoSelector.getMPY() : shot.isoMultiplier;
    }

    private static float liveSharpness() {
        try {
            return PreferenceKeys.getSharpnessValue();
        } catch (RuntimeException unavailable) {
            return 0;
        }
    }

    public static List<IsoExpoSelector.ExpoPair> pairs() {
        ShotSettings shot = PROCESSING.get();
        return shot == null ? IsoExpoSelector.fullpairs : shot.pairs;
    }

    public static CaptureResult captureResult() {
        ShotSettings shot = PROCESSING.get();
        return shot == null || shot.result == null ? CaptureController.mCaptureResult : shot.result;
    }

    private static SpecificSettingSensor liveSensor() {
        var specific = PhotonCamera.getSpecificSensor();
        return specific == null ? null : specific.selectedSensorSpecifics;
    }

    private static boolean liveZoomed() {
        CaptureController controller = PhotonCamera.getCaptureController();
        return controller != null && controller.zoomController != null && controller.zoomController.isZoomed();
    }
}
