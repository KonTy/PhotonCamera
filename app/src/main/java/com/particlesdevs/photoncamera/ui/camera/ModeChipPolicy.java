package com.particlesdevs.photoncamera.ui.camera;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.ui.camera.CameraQuickSettings.Field;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
                    Field.METERING, Field.STABILIZATION, Field.BITRATE));
            if (mode == CameraMode.RAWVIDEO) fields.add(Field.BRACKET);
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
                    Field.COLOR, Field.FPS, Field.FOCUS, Field.AF_AREA, Field.METERING));
            fields.add(Field.BRACKET);
            if (mode == CameraMode.PHOTO || mode == CameraMode.NIGHT) {
                fields.add(Field.FRAMES);
                fields.add(Field.STABILIZATION);
            }
            if (mode == CameraMode.PHOTO) {
                fields.add(Field.RANGE);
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

    /** Top-bar overlay chip id -> the quick-settings field that governs it. Unlisted ids are never hidden. */
    private static final Map<String, Field> OVERLAY_FIELD = new HashMap<>();
    static {
        OVERLAY_FIELD.put("fps", Field.FPS);
        OVERLAY_FIELD.put("quad", Field.OUTPUT);
        OVERLAY_FIELD.put("format", Field.OUTPUT);
        OVERLAY_FIELD.put("codec", Field.OUTPUT);
        OVERLAY_FIELD.put("bit_depth", Field.COLOR);
        OVERLAY_FIELD.put("stabilization", Field.STABILIZATION);
        OVERLAY_FIELD.put("frames", Field.FRAMES);
        OVERLAY_FIELD.put("range", Field.COLOR);
    }

    /** Overlay chips that the same table as {@link #visible} hides; only the lapse and slow-mo video sub-modes narrow it. */
    static List<ControlDescriptor> filterOverlay(List<ControlDescriptor> items,
                                                 ControlDescriptor.Mode mode,
                                                 boolean hyperlapse, boolean slowMotion) {
        if (mode != ControlDescriptor.Mode.VIDEO || !(hyperlapse || slowMotion)) return items;
        List<Field> shown = visible(CameraMode.VIDEO, hyperlapse, false, slowMotion);
        List<ControlDescriptor> out = new ArrayList<>();
        for (ControlDescriptor d : items) {
            Field f = OVERLAY_FIELD.get(d.id);
            if (f == null || shown.contains(f)) out.add(d);
        }
        return out;
    }
}
