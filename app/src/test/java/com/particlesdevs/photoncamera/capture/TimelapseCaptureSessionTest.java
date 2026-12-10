package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.*;

public class TimelapseCaptureSessionTest {
    @Test public void captureRenderingAndCancellationHaveOneTerminalOwner() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                2, 1_000, 1920, 1080, 30, 8_000_000, true);
        TimelapseCaptureSession session = new TimelapseCaptureSession(spec);
        session.accept(Paths.get("one.jpg"));
        assertFalse(session.beginRendering());
        session.accept(Paths.get("two.jpg"));
        assertTrue(session.beginRendering());
        assertFalse(session.beginRendering());
        TimelapseCaptureSession.State rendering = session.state();
        assertTrue(rendering.rendering());
        assertEquals(2, rendering.frames());
        assertThrows(IllegalStateException.class,
                () -> session.accept(Paths.get("three.jpg")));
        session.cancel();
        assertTrue(session.cancelled());
        session.finish();
        assertFalse(session.active());
    }

    @Test public void cancellingBeforeRenderPreventsMovieStartAndFrameAdmission() {
        TimelapseCaptureSession session = new TimelapseCaptureSession(
                TimelapseCaptureSpec.normal(
                        2, 1_000, 1920, 1080, 30, 8_000_000, true));
        session.cancel();
        assertFalse(session.beginRendering());
        assertThrows(IllegalStateException.class,
                () -> session.accept(Paths.get("one.jpg")));
    }

    @Test public void nightSkyPrivateFrameWorkspaceIsOwnedAndFullyCleaned() throws Exception {
        Path workspace = Files.createTempDirectory("night-private-session-");
        TimelapseCaptureSession session = new TimelapseCaptureSession(
                TimelapseCaptureSpec.nightSky(
                        2, 45_000, 1920, 1080, 30, 10_000_000, true),
                workspace);
        Path first = session.nextPrivateFrameBase();
        Files.write(first.resolveSibling(
                first.getFileName().toString() + ".jpg"), new byte[]{1});
        Files.write(first.resolveSibling(
                first.getFileName().toString() + ".dng"), new byte[]{2});

        session.cleanupPrivateFrames();

        assertFalse(Files.exists(workspace));
    }

    @Test public void incompleteIdleSessionIsAbandonedAndOnlyCompleteOnesRender() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                2, 1_000, 1920, 1080, 30, 8_000_000, true);
        TimelapseCaptureSession failed = new TimelapseCaptureSession(spec);
        assertTrue(failed.abandoned());
        failed.cancel();
        failed.finish();
        assertFalse(failed.abandoned());
        TimelapseCaptureSession done = new TimelapseCaptureSession(spec);
        done.accept(Paths.get("a.jpg"));
        done.accept(Paths.get("b.jpg"));
        assertFalse(done.abandoned());
        assertTrue(done.beginRendering());
        assertFalse(done.abandoned());
    }
}
