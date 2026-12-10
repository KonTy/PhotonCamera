package com.particlesdevs.photoncamera.ui.camera;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.ui.camera.CameraQuickSettings.Field;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Canonical table of which quick-settings chips a capture mode shows, in bar order.
 * A chip appears only when it changes the output of that mode; hidden chips keep
 * their saved values. Relevant chips are never greyed out (see AGENTS.md).
 */
final class ModeChipPolicy {
    private ModeChipPolicy() {}

    static List<Field> visible(CameraMode mode, boolean hyperlapse, boolean superSteady,
                               boolean slowMotion) {
        boolean video = mode == CameraMode.VIDEO;
        List<Field> fields;
        if (video && superSteady) {
            fields = Arrays.asList(Field.PIPELINE, Field.SUPER_STEADY_PRESET, Field.BITRATE,
                    Field.FOCUS, Field.AF_AREA);
        } else if (video && hyperlapse) {
            fields = Arrays.asList(Field.PIPELINE, Field.HYPERLAPSE_SPEED, Field.BITRATE,
                    Field.FOCUS, Field.AF_AREA);
        } else if (video && slowMotion) {
            // Slow-mo is a fixed AVC SDR8 high-speed session without audio or subject tracking:
            // codec, colour, stabilization and subject chips cannot change its output.
            fields = Arrays.asList(Field.PIPELINE, Field.RESOLUTION, Field.FPS, Field.ASPECT,
                    Field.FOCUS, Field.AF_AREA, Field.BITRATE, Field.SCREEN_OFF);
        } else if (mode == CameraMode.PANORAMA) {
            fields = Arrays.asList(Field.PIPELINE, Field.RESOLUTION, Field.COLOR, Field.ASPECT,
                    Field.FOCUS, Field.AF_AREA, Field.METERING);
        } else if (video || mode == CameraMode.RAWVIDEO) {
            fields = new ArrayList<>(Arrays.asList(Field.PIPELINE, Field.RESOLUTION, Field.OUTPUT,
                    Field.COLOR, Field.FPS, Field.ASPECT, Field.FOCUS, Field.AF_AREA,
                    Field.STABILIZATION, Field.BITRATE));
            if (video) {
                fields.add(Field.SCREEN_OFF);
                fields.add(Field.SUBJECT);
                fields.add(Field.RESPONSE);
            }
        } else if (mode == CameraMode.UNLIMITED) {
            fields = Arrays.asList(Field.PIPELINE, Field.RESOLUTION, Field.OUTPUT, Field.COLOR,
                    Field.FPS, Field.ASPECT, Field.FOCUS, Field.AF_AREA, Field.METERING,
                    Field.BRACKET);
        } else {
            fields = new ArrayList<>(Arrays.asList(Field.PIPELINE, Field.RESOLUTION, Field.OUTPUT,
                    Field.COLOR, Field.FPS, Field.FOCUS, Field.AF_AREA, Field.METERING,
                    Field.BRACKET));
            if (mode == CameraMode.PHOTO) {
                fields.add(Field.SUBJECT);
                fields.add(Field.RESPONSE);
            }
            if (mode == CameraMode.PHOTO || mode == CameraMode.NIGHT) {
                fields.add(Field.SEQUENCE);
                fields.add(Field.INTERVAL);
                fields.add(Field.TIMELAPSE);
            }
            if (mode == CameraMode.NIGHT) fields.add(Field.ASTRO);
        }
        return new ArrayList<>(fields);
    }
}
