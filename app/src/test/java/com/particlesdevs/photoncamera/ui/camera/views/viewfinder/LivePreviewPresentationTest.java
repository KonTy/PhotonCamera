package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.app.Application;
import android.graphics.Rect;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class LivePreviewPresentationTest {
    private final Rect photo = new Rect(0, 0, 1440, 1920);
    private final Rect video = new Rect(180, 0, 1260, 1920);

    private static void admit(LivePreviewPresentation state, long generation, long timestamp) {
        state.admit(generation, timestamp, 7, 9, 1000);
    }

    private static LivePreviewPresentation.Selection draw(LivePreviewPresentation state, Rect rect) {
        LivePreviewPresentation.Selection selection = state.select(rect);
        state.presented(selection);
        return selection;
    }

    private LivePreviewPresentation photoFeed() {
        LivePreviewPresentation state = new LivePreviewPresentation();
        state.latch(0, 10);
        assertEquals(photo, draw(state, photo).rect);
        return state;
    }

    @Test public void newFitKeepsOldFeedLiveUntilCurrentTargetBufferArrives() {
        LivePreviewPresentation state = photoFeed();
        long generation = state.begin(1, 1080, 1920);
        state.latch(0, 11);
        state.latch(1, 20);
        admit(state, generation - 1, 20);
        LivePreviewPresentation.Selection old = draw(state, video);
        assertEquals(0, old.feed);
        assertEquals(photo, old.rect);
        assertEquals(11, old.timestamp);
        assertTrue(old.fresh);
        assertTrue(state.pending());
        admit(state, generation, 21);
        assertFalse(state.select(video).committed);
        state.latch(1, 21);
        LivePreviewPresentation.Selection current = draw(state, video);
        assertTrue(current.committed);
        assertEquals(1, current.feed);
        assertEquals(video, current.rect);
        assertEquals(21, current.timestamp);
        assertTrue(current.fresh);
        assertFalse(state.pending());
    }

    @Test public void currentResultAndBufferCannotCommitBeforeExpectedFit() {
        LivePreviewPresentation state = photoFeed();
        long generation = state.begin(1, 1080, 1920);
        admit(state, generation, 20);
        state.latch(1, 20);
        assertFalse(state.select(photo).committed);
        assertEquals(0, state.active());
        assertTrue(state.select(video).committed);
    }

    @Test public void rapidSupersedingRequestsCannotBorrowOldAdmission() {
        LivePreviewPresentation state = photoFeed();
        long abandoned = state.begin(1, 1080, 1920);
        admit(state, abandoned, 20);
        state.latch(1, 20);
        long current = state.begin(0, 1440, 1920);
        admit(state, abandoned, 21);
        state.latch(0, 21);
        assertTrue(state.select(video).fresh);
        assertEquals(photo, state.select(video).rect);
        assertFalse(state.select(photo).committed);
        admit(state, current, 22);
        state.latch(0, 22);
        assertTrue(state.select(photo).committed);
    }

    @Test public void reverseSwitchKeepsVideoInItsOwnFitThenCommitsPhoto() {
        LivePreviewPresentation state = photoFeed();
        long videoGeneration = state.begin(1, 1080, 1920);
        admit(state, videoGeneration, 20);
        state.latch(1, 20);
        assertTrue(draw(state, video).committed);
        long photoGeneration = state.begin(0, 1440, 1920);
        state.latch(1, 21);
        LivePreviewPresentation.Selection pending = draw(state, photo);
        assertEquals(1, pending.feed);
        assertEquals(video, pending.rect);
        assertEquals(21, pending.timestamp);
        assertTrue(pending.fresh);
        admit(state, photoGeneration, 22);
        state.latch(0, 22);
        assertTrue(state.select(photo).committed);
    }

    @Test public void identicalAspectsStillRequireCurrentTargetResultAndBuffer() {
        LivePreviewPresentation state = new LivePreviewPresentation();
        draw(state, video);
        long generation = state.begin(1, 1080, 1920);
        state.latch(1, 100);
        assertFalse(state.select(video).committed);
        admit(state, generation, 100);
        assertTrue(draw(state, video).committed);
        assertFalse(state.select(video).fresh);
    }

    @Test public void requestReplacementClearsAdmissionButNotOldLiveFeed() {
        LivePreviewPresentation state = photoFeed();
        long generation = state.begin(1, 1080, 1920);
        admit(state, generation, 20);
        state.latch(1, 20);
        state.clearAdmission();
        state.latch(0, 12);
        assertEquals(12, state.select(video).timestamp);
        assertTrue(state.pending());
        admit(state, generation, 21);
        state.latch(1, 21);
        assertTrue(state.select(video).committed);
    }

    @Test public void pauseAndReplacedConsumersCannotRetainTimestampsOrFit() {
        LivePreviewPresentation state = photoFeed();
        long old = state.begin(1, 1080, 1920);
        admit(state, old, 20);
        state.latch(1, 20);
        state.resetConsumers();
        assertFalse(state.pending());
        assertEquals(0, state.select(video).timestamp);
        assertEquals(video, state.select(video).rect);
        long current = state.begin(1, 1080, 1920);
        assertTrue(current > old);
        admit(state, old, 20);
        state.latch(1, 20);
        assertFalse(state.select(video).committed);
        admit(state, current, 21);
        state.latch(1, 21);
        assertTrue(state.select(video).committed);
    }

    @Test public void delayedInactiveFeedCannotRewindAndDrainedOldRequestCannotStarveTarget() {
        LivePreviewPresentation state = photoFeed();
        state.latch(0, 200);
        draw(state, photo);
        long generation = state.begin(1, 1080, 1920);
        admit(state, generation, 100);
        state.latch(1, 100);
        assertFalse(state.select(video).committed);
        state.latch(0, 201);
        assertEquals(201, draw(state, video).timestamp);
        admit(state, generation, 200);
        state.latch(1, 200);
        assertFalse(state.select(video).committed);
        // The new request targets only VIDEO. PHOTO's last old-request buffer
        // drains at 201 rather than chasing every subsequent VIDEO frame.
        admit(state, generation, 202);
        state.latch(1, 202);
        assertTrue(state.select(video).committed);
        assertEquals(202, state.select(video).timestamp);
    }

    @Test public void equalCaptureTimestampMayChangeConsumersWithoutRewinding() {
        LivePreviewPresentation state = photoFeed();
        long generation = state.begin(1, 1080, 1920);
        admit(state, generation, 10);
        state.latch(1, 10);
        assertTrue(state.select(video).committed);
    }

    @Test public void delayedFitCarriesExactResultWitnessBeyondSampleBudgetAndRingEviction() {
        LivePreviewPresentation state = photoFeed();
        long generation = state.begin(1, 1080, 1920);
        for (int timestamp = 20; timestamp <= 40; timestamp++) {
            state.admit(generation, timestamp, 81, 92, 1000 + timestamp);
            state.latch(1, timestamp);
            assertFalse(draw(state, photo).committed);
        }
        LivePreviewPresentation.Selection selected = state.select(video);
        assertTrue(selected.committed);
        assertTrue(state.pending());
        for (int timestamp = 41; timestamp <= 60; timestamp++)
            state.admit(generation, timestamp, 82, 93, 1000 + timestamp);
        assertEquals(40, selected.timestamp);
        assertEquals(81, selected.revision);
        assertEquals(92, selected.sequence);
        assertEquals(1040, selected.resultNs);
        state.presented(selected);
        assertFalse(state.pending());
    }

    @Test public void selectionWithoutSharpSubmissionDoesNotCommitOrAdvanceChronology() {
        LivePreviewPresentation state = photoFeed();
        state.latch(0, 200);
        state.select(photo);
        long generation = state.begin(1, 1080, 1920);
        admit(state, generation, 100);
        state.latch(1, 100);
        LivePreviewPresentation.Selection selected = state.select(video);
        assertTrue(selected.committed);
        assertTrue(state.pending());
        state.presented(selected);
        assertFalse(state.pending());
    }

    @Test public void requestReplacementBetweenSelectionAndDrawCannotRetireNewAdmissionFence() {
        LivePreviewPresentation state = photoFeed();
        long generation = state.begin(1, 1080, 1920);
        admit(state, generation, 20);
        state.latch(1, 20);
        LivePreviewPresentation.Selection obsolete = state.select(video);
        state.invalidateAdmission(generation);
        state.presented(obsolete);
        assertTrue(state.pending());
        assertFalse(state.select(video).committed);
        state.admit(generation, 21, 8, 10, 1001);
        state.latch(1, 21);
        assertTrue(draw(state, video).committed);
        assertFalse(state.pending());
    }

    @Test public void retiredConsumerInFlightDrawCannotPoisonNewCameraChronology() {
        LivePreviewPresentation state = photoFeed();
        state.latch(0, 10000);
        LivePreviewPresentation.Selection obsolete = state.select(photo);
        state.resetConsumers();
        state.presented(obsolete);
        long generation = state.begin(1, 1080, 1920);
        admit(state, generation, 100);
        state.latch(1, 100);
        assertTrue(draw(state, video).committed);
    }

    @Test public void rotationDuringPendingHandoffRefitsLiveOldFeedWithoutBorrowingTargetAdmission() {
        LivePreviewPresentation state = photoFeed();
        long generation = state.begin(1, 1080, 1920);
        Rect viewport = new Rect(0, 0, 1920, 1440);
        Rect landscapeVideo = new Rect(0, 180, 1920, 1260);
        state.latch(0, 11);
        state.latch(1, 20);
        admit(state, generation - 1, 20);
        LivePreviewPresentation.Selection old = state.select(landscapeVideo, viewport, true);
        assertEquals(0, old.feed);
        assertEquals(viewport, old.rect);
        assertFalse(old.committed);
        state.presented(old);
        assertTrue(state.pending());
        admit(state, generation, 20);
        assertFalse(state.select(viewport, viewport, true).committed);
        LivePreviewPresentation.Selection current = state.select(landscapeVideo, viewport, true);
        assertTrue(current.committed);
        state.presented(current);
        assertFalse(state.pending());
        long returning = state.begin(0, 1440, 1920);
        state.latch(1, 21);
        LivePreviewPresentation.Selection back = state.select(photo, photo, false);
        assertEquals(video, back.rect);
        assertEquals(1, back.feed);
        assertFalse(back.committed);
        state.presented(back);
        admit(state, returning, 22);
        state.latch(0, 22);
        assertTrue(state.select(photo, photo, false).committed);
    }
}
