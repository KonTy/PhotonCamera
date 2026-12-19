package com.particlesdevs.photoncamera.processing;

import org.junit.Test;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class StillCaptureCompletionTest {
    @Test public void uiFinishedAndEvenAllSavedCallbacksDoNotReleaseTheShotEarly() {
        ProcessingEventsListener listener = mock(ProcessingEventsListener.class);
        List<Boolean> results = new ArrayList<>();
        StillCaptureCompletion completion = new StillCaptureCompletion(listener, true, "jpg", results::add);
        completion.onProcessingFinished("before encode");
        completion.notifyImageSavedStatus(true, Paths.get("image.dng"));
        completion.notifyImageSavedStatus(true, Paths.get("image.jpg"));
        assertTrue(results.isEmpty());
        completion.finish(true);
        assertEquals(java.util.Collections.singletonList(true), results);
        completion.finish(false);
        assertEquals(1, results.size());
        verify(listener).onProcessingFinished("before encode");
    }

    @Test public void duplicateMissingOrFailedOutputsCannotBeSuccessful() {
        for (int scenario = 0; scenario < 4; scenario++) {
            List<Boolean> results = new ArrayList<>();
            StillCaptureCompletion completion = new StillCaptureCompletion(
                    mock(ProcessingEventsListener.class), true, "jpg", results::add);
            completion.notifyImageSavedStatus(true, Paths.get("image.dng"));
            if (scenario == 0) completion.notifyImageSavedStatus(true, Paths.get("image.dng"));
            if (scenario == 1) completion.notifyImageSavedStatus(false, Paths.get("image.jpg"));
            if (scenario == 2) completion.notifyImageSavedStatus(true, null);
            if (scenario == 3) completion.onProcessingError("encoder failed");
            completion.finish(true);
            assertEquals(java.util.Collections.singletonList(false), results);
        }
    }

    @Test public void exceptionalReturnWinsOverAnEarlierSuccessfulSave() {
        List<Boolean> results = new ArrayList<>();
        ProcessingEventsListener listener = mock(ProcessingEventsListener.class);
        StillCaptureCompletion completion = new StillCaptureCompletion(listener, false, "jpg", results::add);
        completion.notifyImageSavedStatus(true, Paths.get("image.jpg"));
        completion.finish(false);
        completion.onProcessingError("stale");
        completion.onProcessingStarted("stale");
        completion.onProcessingChanged("stale");
        completion.onProcessingFinished("stale");
        completion.notifyImageSavedStatus(true, Paths.get("late.jpg"));
        assertEquals(java.util.Collections.singletonList(false), results);
        verify(listener, never()).onProcessingError("stale");
        verify(listener, never()).onProcessingStarted("stale");
        verify(listener, never()).onProcessingChanged("stale");
        verify(listener, never()).onProcessingFinished("stale");
        verify(listener, never()).notifyImageSavedStatus(true, Paths.get("late.jpg"));
    }

    @Test public void oneOutputIsEnoughOnlyWhenThatIsTheRequestedOutputCount() {
        List<Boolean> results = new ArrayList<>();
        StillCaptureCompletion completion = new StillCaptureCompletion(
                mock(ProcessingEventsListener.class), true, null, results::add);
        completion.notifyImageSavedStatus(true, Paths.get("image.dng"));
        completion.finish(true);
        assertEquals(java.util.Collections.singletonList(true), results);
    }

    @Test public void privateIntermediateStillIsRetainedWithoutPublishingIt() {
        ProcessingEventsListener listener = mock(ProcessingEventsListener.class);
        List<Boolean> results = new ArrayList<>();
        StillCaptureCompletion completion = new StillCaptureCompletion(
                listener, false, "jpg", false, results::add);
        completion.notifyImageSavedStatus(true, Paths.get("panorama-frame.jpg"));

        assertEquals(Paths.get("panorama-frame.jpg"), completion.savedStillOutput());
        completion.finish(true);

        assertEquals(java.util.Collections.singletonList(true), results);
        verify(listener, never()).notifyImageSavedStatus(anyBoolean(), any());
    }

    @Test public void jpegFallbackCannotSatisfyARequestedHeicOutput() {
        List<Boolean> results = new ArrayList<>();
        StillCaptureCompletion completion = new StillCaptureCompletion(
                mock(ProcessingEventsListener.class), true, "heic", results::add);
        completion.notifyImageSavedStatus(true, Paths.get("image.dng"));
        completion.notifyImageSavedStatus(true, Paths.get("image.jpg"));
        completion.finish(true);
        assertEquals(java.util.Collections.singletonList(false), results);
    }

    @Test public void invalidObserversAndOutputRequestsAreRejected() {
        ProcessingEventsListener listener = mock(ProcessingEventsListener.class);
        assertThrows(IllegalArgumentException.class, () -> new StillCaptureCompletion(null, false, "jpg", value -> {}));
        assertThrows(IllegalArgumentException.class, () -> new StillCaptureCompletion(listener, false, "jpg", null));
        assertThrows(IllegalArgumentException.class, () -> new StillCaptureCompletion(listener, false, null, value -> {}));
        assertThrows(IllegalArgumentException.class, () -> new StillCaptureCompletion(listener, true, "png", value -> {}));
    }

    @Test public void renderedStillOutputExcludesRawAndRejectsMultipleRenderedOutputs() {
        StillCaptureCompletion completion = new StillCaptureCompletion(
                mock(ProcessingEventsListener.class), true, "jpg", saved -> {});
        completion.notifyImageSavedStatus(true, Paths.get("image.dng"));
        completion.notifyImageSavedStatus(true, Paths.get("image.jpg"));
        assertEquals(Paths.get("image.jpg"), completion.savedStillOutput());

        StillCaptureCompletion ambiguous = new StillCaptureCompletion(
                mock(ProcessingEventsListener.class), true, "jpg", saved -> {});
        ambiguous.notifyImageSavedStatus(true, Paths.get("image.dng"));
        ambiguous.notifyImageSavedStatus(true, Paths.get("one.jpg"));
        ambiguous.notifyImageSavedStatus(true, Paths.get("two.heic"));
        assertThrows(IllegalStateException.class, ambiguous::savedStillOutput);
    }
}
