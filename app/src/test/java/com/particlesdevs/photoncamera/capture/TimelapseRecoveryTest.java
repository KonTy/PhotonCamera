package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.NightStackResult;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

public class TimelapseRecoveryTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private static TimelapseCaptureSpec normal(int frames) {
        return TimelapseCaptureSpec.normal(frames, 5_000, 1920, 1080, 30, 8_000_000, true);
    }

    @Test public void endingEarlyRendersWhatExists() throws Exception {
        TimelapseCaptureSession session = new TimelapseCaptureSession(normal(10));
        session.accept(temporary.newFile("a.jpg").toPath());
        session.accept(temporary.newFile("b.jpg").toPath());
        assertFalse(session.beginRendering());
        session.end();
        assertFalse(session.capturing());
        assertFalse(session.abandoned());
        assertTrue(session.beginRendering());
        assertEquals(2, session.renderSpec().frameCount());
    }

    @Test public void oneFrameIsAbandonedAndOnlyRepeatedFailuresGiveUp() throws Exception {
        TimelapseCaptureSession session = new TimelapseCaptureSession(normal(10));
        assertFalse(session.frameFailed());
        assertFalse(session.frameFailed());
        session.accept(temporary.newFile("a.jpg").toPath());
        assertFalse(session.frameFailed());
        assertFalse(session.frameFailed());
        assertTrue(session.frameFailed());
        session.end();
        assertTrue(session.abandoned());
    }

    @Test public void renderSpecRecordsTheRealIntervalAndOrientation() throws Exception {
        TimelapseCaptureSession session = new TimelapseCaptureSession(normal(5));
        session.accept(temporary.newFile("a.jpg").toPath(), null, 0);
        session.accept(temporary.newFile("b.jpg").toPath(), null, 20_000);
        session.orient(3000, 4000);
        assertEquals(20_000, session.renderSpec().intervalMillis());
        assertEquals(1080, session.renderSpec().outputWidth());
        session.orient(4000, 3000);
        assertEquals(1920, session.renderSpec().outputWidth());
    }

    @Test public void persistedJobSurvivesAndDropsMissingFrames() throws Exception {
        Path jobs = temporary.newFolder("jobs").toPath();
        Path workspace = temporary.newFolder("frames").toPath();
        TimelapseCaptureSession session = new TimelapseCaptureSession(TimelapseCaptureSpec.nightSky(
                5, 60_000, 1920, 1080, 30, 10_000_000, true), workspace);
        for (String name : new String[]{"a.jpg", "b.jpg", "c.jpg"})
            session.accept(temporary.newFile(name).toPath(),
                    new NightStackResult(true, 2, List.of(1L, 2L), 5L, 100), 1_000);
        session.setRenderAttempts(1);
        TimelapseJobStore.save(jobs, session);
        Files.delete(session.frames().get(1));

        assertEquals(List.of(session.id()), TimelapseJobStore.ids(jobs));
        TimelapseCaptureSession loaded = TimelapseJobStore.load(jobs, session.id());

        assertEquals(2, loaded.frames().size());
        assertEquals(1, loaded.renderAttempts());
        assertEquals(100, loaded.nightStacks().get(1).iso());
        assertEquals(session.privateWorkspace(), loaded.privateWorkspace());
        assertTrue(loaded.beginRendering());
        TimelapseJobStore.delete(jobs, session.id());
        assertTrue(TimelapseJobStore.ids(jobs).isEmpty());
    }

    @Test public void aSkippedShotIsNotCountedAndKeepsTheSequenceRunning() {
        com.particlesdevs.photoncamera.control.IntervalCaptureSequence sequence =
                new com.particlesdevs.photoncamera.control.IntervalCaptureSequence();
        sequence.start(3, 1_000, 0);
        long ticket = sequence.begin(0);
        assertTrue(sequence.skip(ticket, 2_500));
        assertTrue(sequence.active());
        assertEquals(0, sequence.state().completed());
        assertEquals(500, sequence.delay(2_500));
        sequence.stop();
    }
}
