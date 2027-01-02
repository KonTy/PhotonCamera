package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.Test;

/** Source regressions for hold-to-record wiring that has no host seam. */
public class HoldVideoWiringTest {
    private static String src(String rel) throws Exception {
        Path p = Paths.get("src/main/java/com/particlesdevs/photoncamera/" + rel);
        return new String(Files.readAllBytes(p));
    }

    @Test public void pauseCancelsPendingHold() throws Exception {
        String s = src("ui/camera/CameraFragment.java");
        int pause = s.indexOf("private void pauseOwnedCamera()");
        assertTrue(pause > 0);
        assertTrue(s.indexOf("cancelHoldVideo()", pause) > pause);
    }

    @Test public void pauseStopsBoundHoldBeforeScreenOffRetention() throws Exception {
        String f = src("ui/camera/CameraFragment.java");
        int pause = f.indexOf("private void pauseOwnedCamera()");
        assertTrue(f.indexOf("cancelHoldVideo()", pause)
                < f.indexOf("pauseForScreenOffRecording()", pause));
        String v = src("ui/camera/CameraUIViewImpl.java");
        int c = v.indexOf("public void cancelHoldVideo()");
        assertTrue(v.substring(c, c + 250).contains("releaseHold()"));
    }

    @Test public void holdNeverSchedulesDeferredConsentRetry() throws Exception {
        String s = src("capture/CaptureController.java");
        assertTrue(s.contains("if (hold || !(activity instanceof CameraActivity cameraActivity)"));
        assertTrue(s.contains("startVideo(true, null, null) ? activeVideoGeneration() : 0"));
    }

    @Test public void holdStartsThroughAdmissionNotShutterClick() throws Exception {
        String s = src("ui/camera/CameraUIViewImpl.java");
        int a = s.indexOf("private boolean startVideoFromHold()");
        int b = s.indexOf("boolean selectMoreMode", a);
        String body = s.substring(a, b);
        assertTrue(body.contains("VideoStartHold()"));
        assertFalse(body.contains("onClick(mShutterButton)"));
    }

    @Test public void destroyRemovesPendingHoldPollAndTeardownWaitIsBounded() throws Exception {
        String v = src("ui/camera/CameraUIViewImpl.java");
        int d = v.indexOf("public void destroy()");
        assertTrue(v.substring(d, d + 300).contains("removeCallbacks(mHoldPoll)"));
        String f = src("ui/camera/CameraFragment.java");
        assertFalse(f.contains("taskResult.get(); //wait"));
        assertTrue(f.contains("java.util.concurrent.TimeoutException"));
    }
}
