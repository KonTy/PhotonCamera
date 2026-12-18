package com.particlesdevs.photoncamera.capture;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class PanoramaCaptureSessionTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void specUsesVisibleOverlapForTheNextCaptureDistance() {
        PanoramaCaptureSpec spec = new PanoramaCaptureSpec(70d, 35, 16, 4d, 4d, 8d);
        assertEquals(46.863195723165425d, spec.requiredAngularStepDegrees(), 1e-9);
        assertEquals(spec.requiredAngularStepDegrees(), spec.minimumAngularStepDegrees(), 1e-9);
        assertEquals(59.14d, spec.maximumAngularStepDegrees(), 0.1d);
        assertEquals(42.97d,
                PanoramaCaptureSpec.phoneSweep(70d).requiredAngularStepDegrees(), 0.1d);
    }

    @Test public void stableOrderedFramesRequireAngularAdvanceAndAllowPartialFinish()
            throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        Path first = temporary.newFile("one.jpg").toPath();
        Path second = temporary.newFile("two.jpg").toPath();
        PanoramaMotion origin = new PanoramaMotion(1_000, 0d, 0d, 0d, 1d);
        PanoramaMotion tooClose = new PanoramaMotion(2_000, 10d, 0d, 0d, 1d);
        PanoramaMotion ready = new PanoramaMotion(3_000, 45d, 1d, 1d, 2d);

        assertTrue(session.accept(first, origin));
        assertFalse(session.accept(second, tooClose));
        assertEquals("overlap_not_ready", session.consider(tooClose).reason());
        assertTrue(session.accept(second, ready));
        assertEquals(2, session.frames().size());
        assertTrue(session.beginStitching());
        assertTrue(session.finish());
        assertEquals(PanoramaCaptureSession.Status.COMPLETE, session.state().status());
    }

    @Test public void impossibleHeadingJumpIsReanchoredInsteadOfEndingTheSweep() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        assertTrue(session.accept(temporary.newFile("one.jpg").toPath(),
                new PanoramaMotion(1_000_000_000L, 0d, 0d, 0d, 1d)));
        assertTrue(session.accept(temporary.newFile("two.jpg").toPath(),
                new PanoramaMotion(2_000_000_000L, 45d, 0d, 0d, 1d)));
        PanoramaMotion jump = new PanoramaMotion(2_200_000_000L, 205d, 0d, 0d, 1d);
        assertTrue(session.reanchorDiscontinuity(jump));
        assertEquals(205d, session.frames().get(1).yawDegrees(), 1e-9);
        assertEquals("overlap_not_ready", session.consider(
                new PanoramaMotion(2_400_000_000L, 215d, 0d, 0d, 1d)).reason());
        assertFalse(session.reanchorDiscontinuity(
                new PanoramaMotion(3_400_000_000L, 235d, 0d, 0d, 1d)));
    }

    @Test public void speedPitchRollAndCancellationFailClosed() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        Path frame = temporary.newFile("frame.jpg").toPath();
        assertFalse(session.accept(frame,
                new PanoramaMotion(1_000, 0d, 0d, 0d, 61d)));
        assertTrue(session.accept(frame,
                new PanoramaMotion(2_000, 0d, 0d, 0d, 1d)));
        assertFalse(session.accept(temporary.newFile("pitch.jpg").toPath(),
                new PanoramaMotion(3_000, 40d, 16d, 0d, 1d)));
        assertFalse(session.accept(temporary.newFile("roll.jpg").toPath(),
                new PanoramaMotion(4_000, 40d, 0d, 16d, 1d)));
        session.cancel();
        assertFalse(session.consider(
                new PanoramaMotion(5_000, 45d, 0d, 0d, 1d)).ready());
        assertFalse(session.beginStitching());
    }

    @Test public void invalidSpecAndMissingFilesAreRejected() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> new PanoramaCaptureSpec(70d, 10, 4, 4d, 4d, 8d));
        assertThrows(IllegalArgumentException.class,
                () -> new PanoramaCaptureSpec(70d, 35, 1, 4d, 4d, 8d));
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        assertThrows(IllegalArgumentException.class, () ->
                session.accept(Path.of("missing.jpg"),
                        new PanoramaMotion(1_000, 0d, 0d, 0d, 1d)));
        assertThrows(IllegalArgumentException.class, () ->
                new PanoramaMotion(0, 0d, 0d, 0d, 1d));
        assertTrue(Files.isRegularFile(temporary.newFile("retained.jpg").toPath()));
    }

    @Test public void pitchAndRollAreMeasuredAgainstTheSweepOrigin() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        assertTrue(session.accept(temporary.newFile("origin.jpg").toPath(),
                new PanoramaMotion(1_000, 0d, 0d, 0d, 1d)));
        PanoramaMotion drifting = new PanoramaMotion(2_000, 52d, 3d, 3d, 1d);
        assertTrue(session.accept(temporary.newFile("drift.jpg").toPath(), drifting));
        assertFalse(session.accept(temporary.newFile("too-far.jpg").toPath(),
                new PanoramaMotion(3_000, 90d, 16d, 0d, 1d)));
        assertFalse(session.accept(temporary.newFile("too-rolled.jpg").toPath(),
                new PanoramaMotion(4_000, 90d, 0d, 16d, 1d)));
    }

    @Test public void jumpAndReverseCannotCreateAValidFrameOrFalseCoverage() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        assertTrue(session.accept(temporary.newFile("first.jpg").toPath(),
                new PanoramaMotion(1_000, 0d, 0d, 0d, 1d)));
        assertFalse(session.accept(temporary.newFile("jump.jpg").toPath(),
                new PanoramaMotion(2_000, 70d, 0d, 0d, 1d)));
        assertTrue(session.accept(temporary.newFile("right.jpg").toPath(),
                new PanoramaMotion(3_000, 52d, 0d, 0d, 1d)));
        assertFalse(session.accept(temporary.newFile("reverse.jpg").toPath(),
                new PanoramaMotion(4_000, 0d, 0d, 0d, 1d)));
        assertEquals(52d, session.sweepDegrees(), 1e-9);
    }
}
