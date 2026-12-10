package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.NightStackResult;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class TimelapseCaptureSession {
    public record State(boolean active, boolean rendering, int frames, int total) {}

    private final TimelapseCaptureSpec spec;
    private final TimelapseFrameCollector collector;
    private final List<NightStackResult> nightStacks = new ArrayList<>();
    private final Path privateWorkspace;
    private final NightSkyTimelapsePlan nightSkyPlan;
    private boolean cancelled;
    private boolean rendering;
    private boolean finished;

    TimelapseCaptureSession(TimelapseCaptureSpec spec) {
        this(spec, null, null);
    }

    TimelapseCaptureSession(TimelapseCaptureSpec spec, Path privateWorkspace) {
        this(spec, privateWorkspace, null);
    }

    TimelapseCaptureSession(
            TimelapseCaptureSpec spec,
            Path privateWorkspace,
            NightSkyTimelapsePlan nightSkyPlan) {
        this.spec = Objects.requireNonNull(spec);
        this.collector = new TimelapseFrameCollector(spec);
        this.privateWorkspace = privateWorkspace == null
                ? null : privateWorkspace.toAbsolutePath().normalize();
        this.nightSkyPlan = nightSkyPlan;
    }

    synchronized boolean accept(Path frame) {
        return accept(frame, null);
    }

    synchronized boolean accept(Path frame, NightStackResult nightStack) {
        if (cancelled || finished || rendering)
            throw new IllegalStateException("Timelapse session cannot accept another frame");
        if (spec.nightSky() && (nightStack == null
                || !nightStack.qualifiesForMovieFrame(2)))
            throw new IllegalStateException(
                    "Night-sky timelapse requires an aligned multi-exposure result");
        if (!spec.nightSky() && nightStack != null)
            throw new IllegalArgumentException("Normal timelapse cannot retain Night stack proof");
        boolean complete = collector.accept(frame);
        if (spec.nightSky()) nightStacks.add(nightStack);
        return complete;
    }

    synchronized boolean beginRendering() {
        if (cancelled || finished || rendering || !collector.complete()) return false;
        rendering = true;
        return true;
    }

    synchronized void finish() {
        finished = true;
        rendering = false;
    }

    synchronized void cancel() {
        cancelled = true;
        rendering = false;
    }

    /** Capture ended (success or failure) but the frames never completed and no render is running. */
    synchronized boolean abandoned() {
        return !finished && !rendering && !collector.complete();
    }

    synchronized boolean cancelled() {
        return cancelled;
    }

    synchronized boolean active() {
        return !finished;
    }

    synchronized State state() {
        return new State(active(), rendering, collector.size(), spec.frameCount());
    }

    TimelapseCaptureSpec spec() {
        return spec;
    }

    NightSkyTimelapsePlan nightSkyPlan() {
        return nightSkyPlan;
    }

    Path nextPrivateFrameBase() {
        if (!spec.nightSky() || privateWorkspace == null)
            throw new IllegalStateException("Session has no private Night-sky workspace");
        return privateWorkspace.resolve(String.format(
                java.util.Locale.ROOT, "frame-%03d", collector.size()));
    }

    Path privateWorkspace() {
        return privateWorkspace;
    }

    void cleanupPrivateFrames() throws IOException {
        if (privateWorkspace == null) return;
        IOException failure = null;
        if (Files.isDirectory(privateWorkspace)) {
            try (DirectoryStream<Path> children = Files.newDirectoryStream(privateWorkspace)) {
                for (Path child : children) {
                    if (Files.isDirectory(child)) {
                        IOException nested = new IOException(
                                "Unexpected Night-sky workspace child: " + child);
                        if (failure == null) failure = nested;
                        else failure.addSuppressed(nested);
                        continue;
                    }
                    try {
                        Files.deleteIfExists(child);
                    } catch (IOException error) {
                        if (failure == null) failure = error;
                        else failure.addSuppressed(error);
                    }
                }
            }
        }
        try {
            Files.deleteIfExists(privateWorkspace);
        } catch (IOException error) {
            if (failure == null) failure = error;
            else failure.addSuppressed(error);
        }
        if (failure != null) throw failure;
    }

    synchronized List<Path> frames() {
        return collector.frames();
    }

    synchronized List<NightStackResult> nightStacks() {
        if (!spec.nightSky()) return Collections.emptyList();
        return Collections.unmodifiableList(new ArrayList<>(nightStacks));
    }
}
