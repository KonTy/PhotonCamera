package com.particlesdevs.photoncamera.ui.camera;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.CaptureModeIds;
import com.particlesdevs.photoncamera.processing.PanoramaStitcher;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Display order uses stable capture identities, never backend ordinals or picker indices. */
final class QuickModeOrder {
    private final List<String> ids;

    private QuickModeOrder(List<String> ids) {
        for (String id : ids) baseMode(id);
        if (!ids.contains(CaptureModeIds.PHOTO) || !ids.contains(CaptureModeIds.VIDEO)
                || ids.stream().distinct().count() != ids.size()) {
            throw new IllegalArgumentException("Quick modes must contain unique modes, Photo and Video");
        }
        this.ids = Collections.unmodifiableList(new ArrayList<>(ids));
    }

    /** First-use order, Samsung style: still modes left of Photo, Video right, so Photo has both neighbours. */
    static final List<String> DEFAULT_IDS = Collections.unmodifiableList(
            Arrays.asList(CaptureModeIds.NIGHT, CaptureModeIds.PHOTO, CaptureModeIds.VIDEO));

    static QuickModeOrder load(String saved, CameraMode selected) {
        if (saved == null) {
            List<String> initial = new ArrayList<>(DEFAULT_IDS);
            if (!initial.contains(idFor(selected))) initial.add(idFor(selected));
            return new QuickModeOrder(initial);
        }
        if (saved.startsWith("v1:")) {
            return new QuickModeOrder(Arrays.stream(saved.substring(3).split(",", -1))
                    .map(CameraMode::valueOf).map(QuickModeOrder::idFor).collect(Collectors.toList()));
        }
        if (saved.startsWith("v2:")) {
            return new QuickModeOrder(nightBeforePhoto(Arrays.asList(saved.substring(3).split(",", -1))));
        }
        if (!saved.startsWith("v3:")) throw new IllegalArgumentException("Unknown quick mode format");
        return new QuickModeOrder(Arrays.asList(saved.substring(3).split(",", -1)));
    }

    /** v2 to v3: Night sits just left of Photo; the rest of a custom order is kept. */
    static List<String> nightBeforePhoto(List<String> ids) {
        List<String> next = new ArrayList<>(ids);
        next.remove(CaptureModeIds.NIGHT);
        int photo = next.indexOf(CaptureModeIds.PHOTO);
        next.add(photo < 0 ? 0 : photo, CaptureModeIds.NIGHT);
        return next;
    }

    static String idFor(CameraMode mode) {
        return "built-in:" + mode.name().toLowerCase(Locale.ROOT);
    }

    static CameraMode baseMode(String id) {
        for (CameraMode mode : CameraMode.values()) if (idFor(mode).equals(id)) return mode;
        return CaptureModeIds.baseMode(id);
    }

    static List<String> availableIds() {
        List<String> result = Arrays.stream(CameraMode.values())
                .map(QuickModeOrder::idFor).collect(Collectors.toList());
        result.addAll(Arrays.asList(CaptureModeIds.TIMELAPSE, CaptureModeIds.NIGHT_TIMELAPSE,
                CaptureModeIds.SLOW_MOTION, CaptureModeIds.SCREEN_OFF_RECORDING,
                CaptureModeIds.HYPERLAPSE, CaptureModeIds.SUPER_STEADY));
        return Collections.unmodifiableList(result);
    }

    static boolean available(String id) {
        baseMode(id);
        return !CaptureModeIds.PANORAMA.equals(id)
                || PanoramaStitcher.nativeSupported();
    }

    List<String> ids() { return ids; }

    String save() {
        return "v3:" + String.join(",", ids);
    }

    int displayIndex(CameraMode selected) {
        return displayIndex(idFor(selected));
    }

    int displayIndex(String selected) {
        int index = ids.indexOf(selected);
        return index < 0 ? ids.size() : index;
    }

    boolean removable(CameraMode mode) {
        return removable(idFor(mode));
    }

    boolean removable(String id) {
        baseMode(id);
        return !CaptureModeIds.PHOTO.equals(id) && !CaptureModeIds.VIDEO.equals(id);
    }

    QuickModeOrder remove(CameraMode mode) {
        return remove(idFor(mode));
    }

    QuickModeOrder remove(String id) {
        if (!removable(id)) throw new IllegalArgumentException("Photo and Video cannot be removed");
        List<String> next = new ArrayList<>(ids);
        next.remove(id);
        return new QuickModeOrder(next);
    }

    QuickModeOrder placeBefore(CameraMode mode, CameraMode before) {
        return placeBefore(idFor(mode), before == null ? null : idFor(before));
    }

    QuickModeOrder placeBefore(String id, String before) {
        baseMode(id);
        if (id.equals(before)) return this;
        if (!available(id)) throw new IllegalArgumentException("Capture mode is unavailable");
        if (before != null && !ids.contains(before)) {
            throw new IllegalArgumentException("Drop target is not a quick mode");
        }
        List<String> next = new ArrayList<>(ids);
        next.remove(id);
        next.add(before == null ? next.size() : next.indexOf(before), id);
        return new QuickModeOrder(next);
    }

    QuickModeOrder move(CameraMode mode, int direction) {
        return move(idFor(mode), direction);
    }

    QuickModeOrder move(String id, int direction) {
        int from = ids.indexOf(id);
        int to = from + direction;
        if (from < 0 || Math.abs(direction) != 1 || to < 0 || to >= ids.size()) {
            throw new IllegalArgumentException("Invalid quick mode move");
        }
        List<String> next = new ArrayList<>(ids);
        Collections.swap(next, from, to);
        return new QuickModeOrder(next);
    }
}
