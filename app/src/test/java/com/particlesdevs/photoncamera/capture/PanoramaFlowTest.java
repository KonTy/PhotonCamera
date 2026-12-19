package com.particlesdevs.photoncamera.capture;

import java.io.File;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class PanoramaFlowTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void continuousSweepTracksSensorPixelsAndKeepsBothEnds() throws Exception {
        SweepTracker tracker = new SweepTracker();
        int stride = 400;
        byte[] data = new byte[stride * 288];
        new java.util.Random(7).nextBytes(data);
        tracker.sample(java.nio.ByteBuffer.wrap(data),384,288,stride,1);
        tracker.keep();
        tracker.sample(java.nio.ByteBuffer.wrap(data),384,288,stride,1);
        assertTrue(Double.isNaN(tracker.travel(false)));
        byte[] moved = new byte[data.length];
        System.arraycopy(data, stride*32, moved, 0, data.length-stride*32);
        tracker.sample(java.nio.ByteBuffer.wrap(moved),384,288,stride,1);
        double travel = tracker.travel(true);
        assertEquals(8./72, travel, 1e-6);
        tracker.reset();
        assertTrue(Double.isNaN(tracker.travel(true)));
        PanoramaCaptureSession session = new PanoramaCaptureSession(PanoramaCaptureSpec.continuous(58,73));
        Path frame = temporary.newFile().toPath();
        for (int i=0; i<=120; i++) {
            PanoramaMotion motion = new PanoramaMotion(1L+i*50_000_000L, i, 0, 0, 20);
            session.accept(frame, motion, travel);
        }
        assertTrue(session.frames().size() >= 20);
        assertTrue(session.sweepDegrees() >= 116);
    }

    @Test public void repeatedSweepRejectsCachedImageAndCapturesWithoutStopping() throws Exception {
        PanoramaStreamWatchdog clock = new PanoramaStreamWatchdog();
        long start = 2_000_000_000_000L;
        clock.start(start);
        assertFalse(clock.fresh(start - 1_017_039_000_000L, start));
        assertFalse(clock.fresh(start - 1, start + 40_000_000L));
        for (int direction : new int[]{1, -1}) {
            PanoramaCaptureSession session = new PanoramaCaptureSession(PanoramaCaptureSpec.phoneSweep(58));
            Path frame = temporary.newFile().toPath();
            for (int i = 0; i <= 120; i++) {
                long timestamp = start + i * 50_000_000L;
                assertTrue(clock.fresh(timestamp, timestamp + 160_000_000L));
                // Simulate callback delays that skip the old 18–21 degree window.
                if (i % 23 < 18 || i % 23 > 21)
                    session.accept(frame, new PanoramaMotion(timestamp, 170 + direction * i, 3, 1, 20));
            }
            assertTrue(session.frames().size() >= 6);
            assertTrue(session.sweepDegrees() >= 110);
            assertTrue(session.beginStitching());
        }
    }

    @Test public void handSweepWithLateCapturesStillYieldsStitchableFrames() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        double yaw = 0d;
        long t = 1_000;
        // The user stops at each target dot: small misses within the tolerance are accepted.
        double[] steps = {0d, 22.4d, 23.4d, 21.5d, 23.6d};
        for (int i = 0; i < steps.length; i++) {
            yaw += steps[i];
            Path frame = temporary.newFile("f" + i + ".jpg").toPath();
            PanoramaMotion motion = new PanoramaMotion(t += 1_000, yaw, 2d, -3d, 4d);
            assertTrue("frame " + i, session.accept(frame, motion));
        }
        assertEquals(5, session.frames().size());
        assertTrue(session.beginStitching());
    }

    @Test public void overshootBeyondMinimumOverlapIsRejectedButRecoverable() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        assertTrue(session.accept(temporary.newFile("a.jpg").toPath(),
                new PanoramaMotion(1, 0d, 0d, 0d, 1d)));
        assertFalse(session.accept(temporary.newFile("b.jpg").toPath(),
                new PanoramaMotion(2, 70d, 0d, 0d, 1d)));
        assertEquals("overlap_exceeded", session.consider(
                new PanoramaMotion(3, 70d, 0d, 0d, 1d)).reason());
        assertTrue(session.accept(temporary.newFile("c.jpg").toPath(),
                new PanoramaMotion(4, 22.4d, 0d, 0d, 1d)));
    }

    @Test public void diagnosticsPersistAndRotate() throws Exception {
        File file = temporary.newFile("panorama.log");
        PanoramaDiagnostics log = new PanoramaDiagnostics(file);
        log.log("start");
        log.log("stitch FAILED: " + PanoramaDiagnostics.describe(new IllegalStateException("x")));
        String text = new String(java.nio.file.Files.readAllBytes(file.toPath()));
        assertTrue(text.contains("start"));
        assertTrue(text.contains("stitch FAILED: java.lang.IllegalStateException: x"));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 4000; i++) big.append("0123456789012345678901234567890123456789");
        log.log(big.toString());
        log.log("after");
        assertTrue(new File(file.getPath() + ".1").exists());
        assertTrue(new String(java.nio.file.Files.readAllBytes(file.toPath())).contains("after"));
    }
}
