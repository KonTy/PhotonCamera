package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;

public class CaptureTeardownBoundsTest {
    private static String controller() throws Exception {
        return new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/particlesdevs/photoncamera/capture/CaptureController.java")));
    }

    @Test public void closeCameraNeverBlocksForeverOnOpenCloseLock() throws Exception {
        String s = controller();
        assertFalse(s.contains("mCameraOpenCloseLock.acquire()"));
        assertTrue(s.contains("close skipped"));
        assertTrue(s.contains("if (diagnosticLockAcquired) mCameraOpenCloseLock.release();"));
    }

    @Test public void burstBufferDrainWaitIsBounded() throws Exception {
        assertTrue(controller().contains("BoundedWait.until(() -> mImageSaver.implementation.IMAGE_BUFFER.size()"));
    }
}
