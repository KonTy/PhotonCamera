package com.particlesdevs.photoncamera.capture;

import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class PanoramaGuideStateTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private PanoramaCaptureSession started() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        Path frame = temporary.newFile("first.jpg").toPath();
        assertTrue(session.accept(frame, new PanoramaMotion(1_000, 10d, 1d, 2d, 1d)));
        return session;
    }

    @Test public void targetDotApproachesCentreAsTheSweepAdvances() throws Exception {
        PanoramaCaptureSession session = started();
        double required = PanoramaCaptureSpec.phoneSweep(70d).requiredAngularStepDegrees();
        PanoramaMotion half = new PanoramaMotion(2_000, 10d + required / 2d, 1d, 2d, 1d);
        PanoramaGuideState state = session.guideState(session.consider(half));
        assertEquals(1, state.direction());
        assertEquals(0.5d, state.targetOffset(), 1e-9);
        assertEquals(-0.5d, state.dotPosition(), 1e-9);
        assertFalse(state.aligned());
    }

    @Test public void leftSweepMirrorsTheDotAndAlignmentIsReported() throws Exception {
        PanoramaCaptureSession session = started();
        double required = PanoramaCaptureSpec.phoneSweep(70d).requiredAngularStepDegrees();
        PanoramaGuideState near = session.guideState(session.consider(
                new PanoramaMotion(2_000, 10d - required * 0.75d, 1d, 2d, 1d)));
        assertEquals(-1, near.direction());
        assertEquals(0.25d, near.dotPosition(), 1e-9);
        PanoramaGuideState aligned = session.guideState(session.consider(
                new PanoramaMotion(3_000, 10d - required, 1d, 2d, 1d)));
        assertTrue(aligned.aligned());
        assertEquals(0d, aligned.targetOffset(), 1e-9);
    }

    @Test public void warningsAndLevelOffsetsComeFromTheSweepOrigin() throws Exception {
        PanoramaCaptureSession session = started();
        PanoramaGuideState fast = session.guideState(session.consider(
                new PanoramaMotion(2_000, 20d, 1d, 2d, 70d)));
        assertEquals(PanoramaGuideState.Warning.TOO_FAST, fast.warning());
        PanoramaGuideState tilted = session.guideState(session.consider(
                new PanoramaMotion(3_000, 20d, 1d, 18d, 1d)));
        assertEquals(PanoramaGuideState.Warning.TILT, tilted.warning());
        assertEquals(16d, tilted.tiltDegrees(), 1e-9);
        PanoramaGuideState high = session.guideState(session.consider(
                new PanoramaMotion(4_000, 60d, 17d, 2d, 1d)));
        assertEquals(PanoramaGuideState.Warning.HEIGHT, high.warning());
        assertEquals(16d, high.heightDegrees(), 1e-9);
    }

    @Test public void progressAndFirstFrameStateAreNeutral() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        PanoramaGuideState first = session.guideState(session.consider(
                new PanoramaMotion(1_000, 0d, 0d, 0d, 0d)));
        assertEquals(0d, first.progress(), 1e-9);
        assertEquals(0d, first.targetOffset(), 1e-9);
        assertFalse(first.aligned());
        PanoramaCaptureSession one = started();
        assertEquals(1d / one.spec().frameLimit(), one.guideState(
                new PanoramaCaptureSession.Guide(false, "x", 0, 0, 0, 0, 0, 0)).progress(), 1e-9);
    }
}
