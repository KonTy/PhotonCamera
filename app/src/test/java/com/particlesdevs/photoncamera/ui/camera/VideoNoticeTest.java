package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.particlesdevs.photoncamera.processing.encoder.VideoRules;

import org.junit.Test;

public class VideoNoticeTest {
    @Test public void changedSettingsAreAlwaysConfirmed() {
        for (VideoRules.Verdict verdict : VideoRules.Verdict.values()) {
            assertNull(VideoNotice.hideableTopic(true, true, verdict));
            assertNull(VideoNotice.hideableTopic(true, false, verdict));
        }
    }

    @Test public void informationCanBeHidden() {
        assertEquals("preview_pauses", VideoNotice.hideableTopic(false, true, VideoRules.Verdict.PROVEN));
        assertEquals("unlisted", VideoNotice.hideableTopic(false, false, VideoRules.Verdict.UNLISTED));
    }

    @Test public void combinedNoticesDoNotInheritOneHiddenPart() {
        assertEquals("preview_pauses+failed_before",
                VideoNotice.hideableTopic(false, true, VideoRules.Verdict.FAILED_BEFORE));
    }
}
