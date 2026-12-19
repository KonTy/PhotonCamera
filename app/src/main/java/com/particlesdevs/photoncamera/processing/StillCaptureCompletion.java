package com.particlesdevs.photoncamera.processing;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

public final class StillCaptureCompletion implements ProcessingEventsListener {
    private final ProcessingEventsListener delegate;
    private final Consumer<Boolean> completion;
    private final boolean publishSavedOutputs;
    private final Set<String> expectedOutputs = new HashSet<>();
    private final Set<String> savedFormats = new HashSet<>();
    private final Set<Path> saved = new HashSet<>();
    private boolean failed, finished;
    private NightStackResult nightStack;

    public StillCaptureCompletion(ProcessingEventsListener delegate, boolean raw, String stillExtension,
                                  Consumer<Boolean> completion) {
        this(delegate, raw, stillExtension, true, completion);
    }

    public StillCaptureCompletion(ProcessingEventsListener delegate, boolean raw, String stillExtension,
                                  boolean publishSavedOutputs, Consumer<Boolean> completion) {
        if (delegate == null || completion == null || (!raw && stillExtension == null)
                || (stillExtension != null && !stillExtension.equals("jpg") && !stillExtension.equals("heic")))
            throw new IllegalArgumentException("Invalid still completion observer");
        this.delegate = delegate;
        this.publishSavedOutputs = publishSavedOutputs;
        if (raw) expectedOutputs.add("dng");
        if (stillExtension != null) expectedOutputs.add(stillExtension);
        this.completion = completion;
    }

    @Override public synchronized void onProcessingStarted(String name) {
        if (!finished) delegate.onProcessingStarted(name);
    }

    @Override public synchronized void onProcessingChanged(Object value) {
        if (finished) return;
        if (value instanceof NightStackResult) nightStack = (NightStackResult) value;
        delegate.onProcessingChanged(value);
    }

    @Override public synchronized void onProcessingFinished(Object value) {
        if (!finished) delegate.onProcessingFinished(value);
    }

    @Override public synchronized void notifyImageSavedStatus(boolean success, Path path) {
        if (finished) return;
        if (!success || path == null || path.getFileName() == null) failed = true;
        else {
            String name = path.getFileName().toString();
            String format = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            if (!expectedOutputs.contains(format)) failed = true;
            saved.add(path);
            savedFormats.add(format);
        }
        if (publishSavedOutputs) delegate.notifyImageSavedStatus(success, path);
    }

    @Override public synchronized void onProcessingError(Object value) {
        if (finished) return;
        failed = true;
        delegate.onProcessingError(value);
    }

    public void finish(boolean returnedNormally) {
        boolean success;
        synchronized (this) {
            if (finished) return;
            finished = true;
            success = returnedNormally && !failed && saved.size() == expectedOutputs.size()
                    && savedFormats.equals(expectedOutputs);
        }
        completion.accept(success);
    }

    public synchronized Path savedStillOutput() {
        Path selected = null;
        for (Path path : saved) {
            String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
            if (!name.endsWith(".jpg") && !name.endsWith(".jpeg") && !name.endsWith(".heic"))
                continue;
            if (selected != null)
                throw new IllegalStateException("Still capture produced multiple rendered outputs");
            selected = path;
        }
        return selected;
    }

    public synchronized boolean hasAlignedNightStack(int minimumContributors) {
        return nightStack != null && nightStack.qualifiesForMovieFrame(minimumContributors);
    }

    public synchronized NightStackResult nightStackResult() {
        return nightStack;
    }
}
