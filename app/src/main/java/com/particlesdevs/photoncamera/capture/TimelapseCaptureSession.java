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
    private final String id;
    private int renderAttempts;
    private boolean portrait;
    private final List<Long> capturedAtMillis = new ArrayList<>();
    private int consecutiveFailures;
    private boolean ended;
    private boolean interrupted;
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
        this(spec, privateWorkspace, nightSkyPlan, java.util.UUID.randomUUID().toString());
    }

    TimelapseCaptureSession(
            TimelapseCaptureSpec spec,
            Path privateWorkspace,
            NightSkyTimelapsePlan nightSkyPlan,
            String id) {
        this.id = id;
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
        return accept(frame, nightStack, System.currentTimeMillis());
    }

    synchronized boolean accept(Path frame, NightStackResult nightStack, long capturedAt) {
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
        capturedAtMillis.add(capturedAt);
        consecutiveFailures = 0;
        return complete;
    }

    /** Notes a lost frame; true once so many failed in a row that capture should end. */
    synchronized boolean frameFailed() {
        return ++consecutiveFailures >= TimelapseRules.MAX_CONSECUTIVE_FAILURES;
    }

    /** No more frames will come; what exists can be rendered. */
    synchronized void end() {
        ended = true;
    }

    /** Ended because the app lost the camera, so the render has to survive in the background. */
    synchronized void interrupt() {
        ended = true;
        interrupted = true;
    }

    public synchronized boolean interrupted() {
        return interrupted;
    }

    /** Still taking frames: not ended, cancelled, rendering or finished. */
    synchronized boolean capturing() {
        return !ended && !cancelled && !finished && !rendering && !collector.complete();
    }

    public synchronized boolean beginRendering() {
        if (cancelled || finished || rendering
                || !(collector.complete() || ended && collector.renderable())) return false;
        rendering = true;
        return true;
    }

    public synchronized void finish() {
        finished = true;
        rendering = false;
    }

    public synchronized void cancel() {
        cancelled = true;
        rendering = false;
    }

    /** Capture ended with too little to render and no render is running. */
    synchronized boolean abandoned() {
        return !finished && !rendering && !collector.complete()
                && !(ended && collector.renderable());
    }

    public synchronized boolean cancelled() {
        return cancelled;
    }

    synchronized boolean active() {
        return !finished;
    }

    synchronized State state() {
        return new State(active(), rendering, collector.size(), spec.frameCount());
    }

    public TimelapseCaptureSpec spec() {
        return spec;
    }

    /** The captured frame count and, when frames were skipped or slow, the real interval. */
    public synchronized TimelapseCaptureSpec renderSpec() {
        int frames = collector.size();
        long interval = spec.intervalMillis();
        if (capturedAtMillis.size() > 1) {
            long mean = (capturedAtMillis.get(capturedAtMillis.size() - 1) - capturedAtMillis.get(0))
                    / (capturedAtMillis.size() - 1);
            // Shots never start early; jitter is not a slower interval.
            if (mean - interval > interval / 10)
                interval = Math.min(TimelapseCaptureSpec.MAX_INTERVAL_MS, mean);
        }
        if (frames == spec.frameCount() && interval == spec.intervalMillis() && !portrait)
            return spec;
        return spec.with(frames, interval,
                portrait ? spec.outputHeight() : spec.outputWidth(),
                portrait ? spec.outputWidth() : spec.outputHeight());
    }

    public String id() {
        return id;
    }

    /** Turns the output to match the frames, so an upright phone gets an upright movie. */
    public synchronized void orient(int frameWidth, int frameHeight) {
        portrait = frameWidth > 0 && frameHeight > 0
                && frameWidth < frameHeight != spec.outputWidth() < spec.outputHeight();
    }

    public synchronized int renderAttempts() {
        return renderAttempts;
    }

    public synchronized void setRenderAttempts(int attempts) {
        renderAttempts = attempts;
    }

    synchronized List<Long> capturedAtMillis() {
        return new ArrayList<>(capturedAtMillis);
    }

    NightSkyTimelapsePlan nightSkyPlan() {
        return nightSkyPlan;
    }

    Path nextPrivateFrameBase() {
        if (!spec.nightSky() || privateWorkspace == null)
            throw new IllegalStateException("Session has no private Night-sky workspace");
        return privateWorkspace.resolve(String.format(
                java.util.Locale.ROOT, "frame-%03d-%d", collector.size(), consecutiveFailures));
    }

    public Path privateWorkspace() {
        return privateWorkspace;
    }

    public void cleanupPrivateFrames() throws IOException {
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

    public synchronized List<Path> frames() {
        return collector.frames();
    }

    synchronized List<NightStackResult> nightStacks() {
        if (!spec.nightSky()) return Collections.emptyList();
        return Collections.unmodifiableList(new ArrayList<>(nightStacks));
    }
}
