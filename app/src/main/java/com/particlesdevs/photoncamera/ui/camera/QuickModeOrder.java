package com.particlesdevs.photoncamera.ui.camera;

import com.particlesdevs.photoncamera.api.CameraMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** Display order uses stable mode names, never backend ordinals or picker indices. */
final class QuickModeOrder {
    private final List<CameraMode> modes;

    private QuickModeOrder(List<CameraMode> modes) {
        if (!modes.contains(CameraMode.PHOTO) || !modes.contains(CameraMode.VIDEO)
                || modes.stream().distinct().count() != modes.size()) {
            throw new IllegalArgumentException("Quick modes must contain unique modes, Photo and Video");
        }
        this.modes = Collections.unmodifiableList(new ArrayList<>(modes));
    }

    static QuickModeOrder load(String saved, CameraMode selected) {
        if (saved == null) {
            List<CameraMode> initial = new ArrayList<>(Arrays.asList(CameraMode.PHOTO, CameraMode.VIDEO));
            if (!initial.contains(selected)) initial.add(selected);
            return new QuickModeOrder(initial);
        }
        if (!saved.startsWith("v1:")) throw new IllegalArgumentException("Unknown quick mode format");
        List<CameraMode> modes = Arrays.stream(saved.substring(3).split(",", -1))
                .map(CameraMode::valueOf).collect(Collectors.toList());
        return new QuickModeOrder(modes);
    }

    List<CameraMode> modes() { return modes; }

    String save() {
        return "v1:" + modes.stream().map(CameraMode::name).collect(Collectors.joining(","));
    }

    int displayIndex(CameraMode selected) {
        int index = modes.indexOf(selected);
        return index < 0 ? modes.size() : index; // More represents a selected hidden mode.
    }

    boolean removable(CameraMode mode) {
        return mode != CameraMode.PHOTO && mode != CameraMode.VIDEO;
    }

    QuickModeOrder remove(CameraMode mode) {
        if (!removable(mode)) throw new IllegalArgumentException("Photo and Video cannot be removed");
        List<CameraMode> next = new ArrayList<>(modes);
        next.remove(mode);
        return new QuickModeOrder(next);
    }

    QuickModeOrder placeBefore(CameraMode mode, CameraMode before) {
        if (mode == before) return this;
        if (before != null && !modes.contains(before)) {
            throw new IllegalArgumentException("Drop target is not a quick mode");
        }
        List<CameraMode> next = new ArrayList<>(modes);
        next.remove(mode);
        next.add(before == null ? next.size() : next.indexOf(before), mode);
        return new QuickModeOrder(next);
    }

    QuickModeOrder move(CameraMode mode, int direction) {
        int from = modes.indexOf(mode);
        int to = from + direction;
        if (from < 0 || Math.abs(direction) != 1 || to < 0 || to >= modes.size()) {
            throw new IllegalArgumentException("Invalid quick mode move");
        }
        List<CameraMode> next = new ArrayList<>(modes);
        Collections.swap(next, from, to);
        return new QuickModeOrder(next);
    }
}
