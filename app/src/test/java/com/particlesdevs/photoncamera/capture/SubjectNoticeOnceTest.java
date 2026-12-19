package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.*;
import org.junit.Test;

public class SubjectNoticeOnceTest {
    @Test public void capabilityNoticeShowsOnce() {
        assertTrue(CaptureController.firstSubjectNotice(987654));
        assertFalse(CaptureController.firstSubjectNotice(987654));
    }
}
