package com.particlesdevs.photoncamera.capture;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class TimelapseFrameCollector {
    private final TimelapseCaptureSpec spec;
    private final List<Path> frames = new ArrayList<>();
    private final Set<Path> identities = new HashSet<>();

    TimelapseFrameCollector(TimelapseCaptureSpec spec) {
        if (spec == null) throw new IllegalArgumentException("Timelapse spec is required");
        this.spec = spec;
    }

    synchronized boolean accept(Path frame) {
        if (frame == null || frame.getFileName() == null)
            throw new IllegalArgumentException("Timelapse frame path is required");
        if (frames.size() >= spec.frameCount())
            throw new IllegalStateException("Timelapse frame collector is complete");
        String name = frame.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".jpg") && !name.endsWith(".jpeg") && !name.endsWith(".heic"))
            throw new IllegalArgumentException("Timelapse requires a decoded still format");
        Path normalized = frame.toAbsolutePath().normalize();
        if (!identities.add(normalized))
            throw new IllegalStateException("Duplicate timelapse frame");
        frames.add(normalized);
        return frames.size() == spec.frameCount();
    }

    synchronized boolean renderable() {
        return TimelapseRules.renderable(frames.size());
    }

    synchronized boolean complete() {
        return frames.size() == spec.frameCount();
    }

    synchronized int size() {
        return frames.size();
    }

    synchronized List<Path> frames() {
        return Collections.unmodifiableList(new ArrayList<>(frames));
    }
}
